package com.hope.trading.trading_core.broker.service;

import com.hope.trading.trading_core.execution.application.service.LiveOrderFillService;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.market_data.service.FinancialContractUnresolvedException;
import com.hope.trading.trading_core.shared.domain.model.FinancialContractProvenance;
import com.hope.trading.trading_core.shared.domain.model.QuantityUnit;
import com.hope.trading.trading_core.shared.domain.model.CurrencyCode;
import com.hope.trading.trading_core.shared.domain.model.InstrumentFinancialContract;
import com.hope.trading.trading_core.shared.domain.model.ContractResolutionIssue;
import com.hope.trading.trading_core.broker.apiClient.BrokerApiClient;
import com.hope.trading.trading_core.broker.apiClient.BrokerAccountSnapshotV2Client;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.ConnectedAccountPlanningProfileProvisioner;
import com.hope.trading.trading_core.broker.dto.AccountBalanceDto;
import com.hope.trading.trading_core.broker.dto.BrokerAccountDto;
import com.hope.trading.trading_core.broker.dto.BrokerAccountFactsV2Dto;
import com.hope.trading.trading_core.broker.dto.BrokerAccountSnapshotV2Dto;
import com.hope.trading.trading_core.broker.dto.BrokerDealSnapshotV2Dto;
import com.hope.trading.trading_core.broker.dto.BrokerPositionSnapshotV2Dto;
import com.hope.trading.trading_core.broker.dto.SnapshotCollectionAvailability;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountSnapshotIncompleteException;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerProvider;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.dto.Position;
import com.hope.trading.trading_core.helper.AccountMapper;
import com.hope.trading.trading_core.helper.TradeType;
import com.hope.trading.trading_core.helper.TradeStatus;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.Trade;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.market_data.service.InstrumentFinancialContractResolver;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.repository.TradeRepository;
import com.hope.trading.trading_core.repository.UserRepository;
import com.hope.trading.trading_core.service.TradingCalculatorServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * STORY-0020A-3C: protects the broker→local account synchronization —
 * balances are replaced from the broker snapshot, open positions mirror the
 * broker state, equity derives from base-currency balance plus unrealized
 * PnL, and unknown users fail explicitly.
 */
class BrokerSynchronizationServiceImplTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final AccountRepository accountRepository = mock(AccountRepository.class);
    private final BrokerAccountRepository brokerAccountRepository = mock(BrokerAccountRepository.class);
    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final BrokerApiClient brokerApiClient = mock(BrokerApiClient.class);
    private final BrokerAccountSnapshotV2Client brokerAccountSnapshotV2Client = mock(BrokerAccountSnapshotV2Client.class);
    private final AccountMapper accountMapper = new AccountMapper();
    private final InstrumentFinancialContractResolver financialContracts = mock(InstrumentFinancialContractResolver.class);
    private final LiveCfdReconciliationService liveCfdReconciliation = mock(LiveCfdReconciliationService.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);

    private final ConnectedAccountPlanningProfileProvisioner planningProfiles =
            mock(ConnectedAccountPlanningProfileProvisioner.class);

    private final LiveOrderFillService orderFills = mock(LiveOrderFillService.class);
    private final com.hope.trading.trading_core.tradereview.BrokerDealService brokerDeals =
            mock(com.hope.trading.trading_core.tradereview.BrokerDealService.class);

    private BrokerSynchronizationServiceImpl service;

    private final com.hope.trading.trading_core.positionclose.application.service.PositionCloseService positionCloses =
            mock(com.hope.trading.trading_core.positionclose.application.service.PositionCloseService.class);
    private final UUID userId = UUID.randomUUID();
    private final String username = "trader";
    private User user;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        service = new BrokerSynchronizationServiceImpl(
                userRepository, accountRepository, tradeRepository,
                new TradingCalculatorServiceImpl(), brokerApiClient, brokerAccountSnapshotV2Client,
                accountMapper, brokerAccountRepository, financialContracts, liveCfdReconciliation,
                transactionManager, planningProfiles, orderFills, positionCloses, brokerDeals);

        user = new User();
        user.setUserId(userId);
        user.setUsername(username);
        when(userRepository.findByUsername(username)).thenReturn(Optional.of(user));
        when(accountRepository.save(any(Account.class)))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    private BrokerAccountDto snapshot(Map<String, BigDecimal> balances,
                                      Position... positions) {
        AccountBalanceDto balanceDto = AccountBalanceDto.builder()
                .balances(balances)
                .build();
        return BrokerAccountDto.builder()
                .broker(BrokerProvider.KRAKEN.toString())
                .accountName("main")
                .baseCurrency("USD")
                .balances(balanceDto)
                .openTrades(List.of(positions))
                .build();
    }

    @Test
    void unknownUserFailsExplicitly() {
        assertThatThrownBy(() -> service.synchronize("ghost"))
                .isInstanceOf(com.hope.trading.trading_core.exception
                        .EntityNotFoundException.class)
                .hasMessageContaining("User not found");
    }

    @Test
    void synchronizationMirrorsBrokerSnapshotIntoLocalState() {
        Position longPosition = Position.builder()
                .brokerPositionId("pos-1").symbol("XBT/USD").side("buy")
                .quantity(new BigDecimal("2")).entryPrice(new BigDecimal("100"))
                .build();
        BrokerAccountDto snapshot = snapshot(
                Map.of("USD", new BigDecimal("5000")), longPosition);

        when(brokerApiClient.getAccount()).thenReturn(snapshot);
        service.synchronize(username);

        Account account = user.getAccounts().getFirst();
        assertThat(account.getBroker()).isEqualTo(BrokerProvider.KRAKEN.toString());
        // Base-currency balance + unrealized PnL of the open position.
        // Open positions without realized PnL contribute zero to equity.
        assertThat(account.getEquity()).isEqualByComparingTo("5000");
        assertThat(account.getPeakEquity()).isEqualByComparingTo("5000");
        assertThat(account.getBalances()).anySatisfy(balance ->
                assertThat(balance.getAsset()).isEqualTo("USD"));
        assertThat(account.getTrades()).hasSize(1);
        Trade synced = account.getTrades().getFirst();
        assertThat(synced.getTradeStatus()).isEqualTo(TradeStatus.OPEN);
        assertThat(synced.getType()).isEqualTo(TradeType.BUY);
        assertThat(synced.getEntryPrice()).isEqualByComparingTo("100");
    }

    @Test
    void repeatedSynchronizationReplacesOpenPositionsInsteadOfDuplicating() {
        Position positionV1 = Position.builder()
                .brokerPositionId("pos-1").symbol("XBT/USD").side("buy")
                .quantity(new BigDecimal("2")).entryPrice(new BigDecimal("100"))
                .build();
        BrokerAccountDto first = snapshot(Map.of("USD", new BigDecimal("5000")),
                positionV1);
        Mockito.when(brokerApiClient.getAccount()).thenReturn(first);
        service.synchronize(username);

        Account synchronizedAccount = user.getAccounts().getFirst();
        Mockito.when(accountRepository.findByUser_UserIdAndBroker(
                        userId, BrokerProvider.KRAKEN.toString()))
                .thenReturn(Optional.of(synchronizedAccount));

        Position positionV2 = Position.builder()
                .brokerPositionId("pos-2").symbol("ETH/USD").side("sell")
                .quantity(new BigDecimal("5")).entryPrice(new BigDecimal("3000"))
                .build();
        BrokerAccountDto second = snapshot(Map.of("USD", new BigDecimal("6000")),
                positionV2);
        Mockito.when(brokerApiClient.getAccount()).thenReturn(second);
        service.synchronize(username);

        Account account = user.getAccounts().getFirst();
        assertThat(account.getTrades()).hasSize(1);
        assertThat(account.getTrades().getFirst().getSymbol()).isEqualTo("ETH/USD");
        // Open positions without realized PnL contribute zero to equity.
        assertThat(account.getEquity()).isEqualByComparingTo("6000");
    }

    @Test
    void v2SynchronizationUsesExplicitBrokerAccountRelation() {
        UUID ownerId = UUID.randomUUID();
        BrokerAccount brokerAccount = BrokerAccount.create(ownerId, BrokerProvider.KRAKEN,
                ExecutionMode.LIVE, "Kraken live", java.time.Instant.now());
        User owner = new User();
        owner.setUserId(ownerId);
        Account account = Account.builder()
                .brokerAccountId(brokerAccount.id())
                .broker(BrokerProvider.KRAKEN.toString())
                .name("Kraken live")
                .baseCurrency("USD")
                .user(owner)
                .build();
        when(accountRepository.findByBrokerAccountId(brokerAccount.id())).thenReturn(Optional.of(account));
        when(brokerAccountRepository.findByIdAndOwnerId(brokerAccount.id(), ownerId))
                .thenReturn(Optional.of(brokerAccount));
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(brokerAccount.id())).thenReturn(
                v2Snapshot(brokerAccount,
                        List.of(new BrokerPositionSnapshotV2Dto(
                                "XBT/USD", new BigDecimal("2"), new BigDecimal("100"),
                                java.time.Instant.now(), "position-1")), List.of()));

        service.synchronize(ownerId, brokerAccount.id());

        assertThat(account.getBrokerAccountId()).isEqualTo(brokerAccount.id());
        assertThat(account.getTrades()).hasSize(1);
        assertThat(account.getTrades().getFirst().getQuantity()).isEqualByComparingTo("2");
        verify(accountRepository, never()).findByUser_UserIdAndBroker(ownerId, "KRAKEN");
    }

    @Test
    void v2SynchronizationRejectsCrossOwnerMapping() {
        UUID requestedOwnerId = UUID.randomUUID();
        User otherOwner = new User();
        otherOwner.setUserId(UUID.randomUUID());
        Account account = Account.builder()
                .brokerAccountId(UUID.randomUUID())
                .broker(BrokerProvider.KRAKEN.toString())
                .name("Kraken live")
                .baseCurrency("USD")
                .user(otherOwner)
                .build();
        when(accountRepository.findByBrokerAccountId(account.getBrokerAccountId()))
                .thenReturn(Optional.of(account));

        assertThatThrownBy(() -> service.synchronize(requestedOwnerId, account.getBrokerAccountId()))
                .isInstanceOf(com.hope.trading.trading_core.exception.EntityNotFoundException.class)
                .hasMessage("Account mapping not found");
        verify(brokerAccountRepository, never()).findByIdAndOwnerId(
                account.getBrokerAccountId(), requestedOwnerId);
    }

    @Test
    void v2SynchronizationDoesNotCallBrokerForPaperAccountOrMutateLocalState() {
        UUID ownerId = UUID.randomUUID();
        BrokerAccount brokerAccount = BrokerAccount.create(ownerId, BrokerProvider.KRAKEN,
                ExecutionMode.PAPER, "Kraken paper", java.time.Instant.now());
        User owner = new User();
        owner.setUserId(ownerId);
        Account account = Account.builder()
                .brokerAccountId(brokerAccount.id())
                .broker(BrokerProvider.KRAKEN.toString())
                .name("Kraken paper")
                .baseCurrency("USD")
                .equity(new BigDecimal("1234"))
                .user(owner)
                .build();
        Trade existing = Trade.builder()
                .symbol("EUR/USD")
                .type(TradeType.BUY)
                .quantity(new BigDecimal("2"))
                .entryPrice(new BigDecimal("1.1"))
                .tradeStatus(TradeStatus.OPEN)
                .build();
        account.addTrade(existing);
        when(accountRepository.findByBrokerAccountId(brokerAccount.id())).thenReturn(Optional.of(account));
        when(brokerAccountRepository.findByIdAndOwnerId(brokerAccount.id(), ownerId))
                .thenReturn(Optional.of(brokerAccount));

        assertThatThrownBy(() -> service.synchronize(ownerId, brokerAccount.id()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Broker synchronization requires a LIVE account");

        verify(brokerAccountSnapshotV2Client, never()).getAccountSnapshot(brokerAccount.id());
        verify(accountRepository, never()).save(any(Account.class));
        assertThat(account.getEquity()).isEqualByComparingTo("1234");
        assertThat(account.getTrades()).containsExactly(existing);
    }

    @Test
    void v2SynchronizationRejectsProviderMismatch() {
        UUID ownerId = UUID.randomUUID();
        BrokerAccount brokerAccount = BrokerAccount.create(ownerId, BrokerProvider.KRAKEN,
                ExecutionMode.LIVE, "Kraken live", java.time.Instant.now());
        User owner = new User();
        owner.setUserId(ownerId);
        Account account = Account.builder()
                .brokerAccountId(brokerAccount.id())
                .broker(BrokerProvider.KRAKEN.toString())
                .name("Kraken live")
                .baseCurrency("USD")
                .user(owner)
                .build();
        when(accountRepository.findByBrokerAccountId(brokerAccount.id())).thenReturn(Optional.of(account));
        when(brokerAccountRepository.findByIdAndOwnerId(brokerAccount.id(), ownerId))
                .thenReturn(Optional.of(brokerAccount));
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(brokerAccount.id())).thenReturn(
                new BrokerAccountSnapshotV2Dto(
                        brokerAccount.id(), UUID.randomUUID(), "external-1", null, null,
                        java.time.Instant.now(), null, null, null, "COMPLETE", "FRESH",
                        java.time.Instant.now(), java.time.Instant.now(), List.of()));

        assertThatThrownBy(() -> service.synchronize(ownerId, brokerAccount.id()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Broker account snapshot provider mismatch");
    }

    @Test
    void v2SynchronizationRejectsPositionWithoutStableIdentity() {
        V2Context context = v2Context();
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount,
                        List.of(new BrokerPositionSnapshotV2Dto("XBT/USD", new BigDecimal("2"),
                                new BigDecimal("100"), java.time.Instant.now(), null)), List.of()));

        assertThatThrownBy(() -> service.synchronize(context.ownerId, context.brokerAccount.id()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Broker position reference is required for reconciliation");
    }

    @Test
    void v2SynchronizationRejectsDuplicateProviderPositionReferencesBeforeMutation() {
        V2Context context = v2Context();
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(
                        position("position-1", "XBT/USD", "2"),
                        position("position-1", "XBT/USD", "1")), List.of()));

        assertThatThrownBy(() -> service.synchronize(context.ownerId, context.brokerAccount.id()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Duplicate broker position reference: position-1");
        assertThat(context.account.getTrades()).isEmpty();
    }

    @Test
    void liveCfdReconciliationIsExposedThroughTheSynchronizationBoundary() {
        V2Context context = v2Context();
        BrokerAccountSnapshotV2Dto snapshot = v2Snapshot(context.brokerAccount, List.of(), List.of());
        LiveCfdReconciliationService.Result expected = new LiveCfdReconciliationService.Result(
                LiveCfdReconciliationService.Status.UNAVAILABLE, List.of(), List.of("test"));
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(snapshot);
        when(liveCfdReconciliation.reconcile(snapshot, context.account.getTrades())).thenReturn(expected);

        var result = service.reconcileLiveCfd(context.ownerId, context.brokerAccount.id());

        assertThat(result).isSameAs(expected);
        verify(liveCfdReconciliation).reconcile(snapshot, context.account.getTrades());
    }

    @Test
    void v2SynchronizationRejectsExternalAccountMismatch() {
        UUID ownerId = UUID.randomUUID();
        BrokerAccount brokerAccount = BrokerAccount.create(ownerId, BrokerProvider.KRAKEN,
                ExecutionMode.LIVE, "Kraken live", java.time.Instant.now());
        brokerAccount.markPendingValidation(java.time.Instant.now());
        brokerAccount.markConnected(
                new com.hope.trading.trading_core.brokeraccount.domain.CredentialReference(UUID.randomUUID()),
                "external-1", java.time.Instant.now());
        User owner = new User();
        owner.setUserId(ownerId);
        Account account = Account.builder()
                .brokerAccountId(brokerAccount.id())
                .broker(BrokerProvider.KRAKEN.toString())
                .name("Kraken live")
                .baseCurrency("USD")
                .user(owner)
                .build();
        when(accountRepository.findByBrokerAccountId(brokerAccount.id())).thenReturn(Optional.of(account));
        when(brokerAccountRepository.findByIdAndOwnerId(brokerAccount.id(), ownerId))
                .thenReturn(Optional.of(brokerAccount));
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(brokerAccount.id())).thenReturn(
                new BrokerAccountSnapshotV2Dto(
                        brokerAccount.id(), BrokerProvider.KRAKEN, "external-2", Map.of(), List.of(),
                        java.time.Instant.now(), new BrokerAccountFactsV2Dto("USD", BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO), List.of(), List.of(),
                        "COMPLETE", "FRESH", java.time.Instant.now(), java.time.Instant.now(), List.of()));

        assertThatThrownBy(() -> service.synchronize(ownerId, brokerAccount.id()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("External broker account identity mismatch");
    }

    @Test
    void v2SynchronizationRejectsIncompleteOrStaleObservation() {
        UUID ownerId = UUID.randomUUID();
        BrokerAccount brokerAccount = BrokerAccount.create(ownerId, BrokerProvider.KRAKEN,
                ExecutionMode.LIVE, "Kraken live", java.time.Instant.now());
        User owner = new User();
        owner.setUserId(ownerId);
        Account account = Account.builder().brokerAccountId(brokerAccount.id())
                .broker(BrokerProvider.KRAKEN.toString()).name("Kraken live")
                .baseCurrency("USD").user(owner).build();
        when(accountRepository.findByBrokerAccountId(brokerAccount.id())).thenReturn(Optional.of(account));
        when(brokerAccountRepository.findByIdAndOwnerId(brokerAccount.id(), ownerId))
                .thenReturn(Optional.of(brokerAccount));
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(brokerAccount.id())).thenReturn(
                v2Snapshot(brokerAccount, List.of(position("position-1", "XBT/USD", "2")), List.of()));
        service.synchronize(ownerId, brokerAccount.id());

        when(brokerAccountSnapshotV2Client.getAccountSnapshot(brokerAccount.id())).thenReturn(
                new BrokerAccountSnapshotV2Dto(brokerAccount.id(), BrokerProvider.KRAKEN, "external-1",
                        Map.of(), List.of(), java.time.Instant.now(), null, List.of(), List.of(),
                        "INCOMPLETE", "STALE", java.time.Instant.now(), java.time.Instant.now(),
                        List.of("OBSERVATION_STALE")));

        assertThatThrownBy(() -> service.synchronize(ownerId, brokerAccount.id()))
                .isInstanceOf(BrokerAccountSnapshotIncompleteException.class)
                .hasMessage("Broker account snapshot is not complete and fresh");
        assertThat(account.getTrades()).hasSize(1);
        assertThat(account.getTrades().getFirst().getTradeStatus()).isEqualTo(TradeStatus.OPEN);
        assertThat(account.getTrades().getFirst().getQuantity()).isEqualByComparingTo("2");
    }

    @Test
    void v2SynchronizationRejectsNullSnapshotCollectionsBeforeMutation() {
        V2Context context = v2Context();
        java.time.Instant now = java.time.Instant.now();
        BrokerAccountSnapshotV2Dto malformed = new BrokerAccountSnapshotV2Dto(
                context.brokerAccount.id(), BrokerProvider.KRAKEN, "external-1", null, null,
                now, null, List.of(), null, "COMPLETE", "FRESH", now, now, List.of());
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id()))
                .thenReturn(malformed);

        assertThatThrownBy(() -> service.synchronize(context.ownerId, context.brokerAccount.id()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Broker account snapshot collections are incomplete");

        verify(accountRepository, never()).save(any(Account.class));
        assertThat(context.account.getTrades()).isEmpty();
    }

    @Test
    void v2SynchronizationPersistsAvailableFactsWhenPositionCollectionIsUnavailable() {
        V2Context context = v2Context();
        java.time.Instant now = java.time.Instant.now();
        BrokerAccountSnapshotV2Dto snapshot = new BrokerAccountSnapshotV2Dto(
                context.brokerAccount.id(), BrokerProvider.KRAKEN, "external-1", Map.of(), List.of(), now,
                new BrokerAccountFactsV2Dto("USD", BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO), List.of(), List.of(), List.of(),
                SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT,
                SnapshotCollectionAvailability.AVAILABLE_EMPTY,
                SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT,
                SnapshotCollectionAvailability.AVAILABLE_EMPTY,
                false, "INCOMPLETE", "FRESH", now, now, List.of("EQUITY_UNAVAILABLE"));
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id()))
                .thenReturn(snapshot);

        var result = service.synchronize(context.ownerId, context.brokerAccount.id());

        assertThat(result.status()).isEqualTo("SYNCED_PARTIAL");
        assertThat(result.positionAvailability()).isEqualTo(SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT);
        verify(accountRepository).save(any(Account.class));
        assertThat(context.account.getTrades()).isEmpty();
        assertThat(context.account.getBrokerSnapshotPositionAvailability())
                .isEqualTo(SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT.name());
    }

    @Test
    void v2SynchronizationPersistsCurrentFactsWhenDealCollectionIsTruncated() {
        V2Context context = v2Context();
        java.time.Instant now = java.time.Instant.now();
        BrokerAccountSnapshotV2Dto snapshot = new BrokerAccountSnapshotV2Dto(
                context.brokerAccount.id(), BrokerProvider.KRAKEN, "external-1", Map.of(), List.of(), now,
                new BrokerAccountFactsV2Dto("USD", BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO), List.of(), List.of(), List.of(),
                SnapshotCollectionAvailability.AVAILABLE_EMPTY,
                SnapshotCollectionAvailability.AVAILABLE_EMPTY,
                SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT,
                SnapshotCollectionAvailability.TRUNCATED,
                false, "INCOMPLETE", "FRESH", now, now, List.of("DEAL_HISTORY_TRUNCATED"));
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id()))
                .thenReturn(snapshot);

        var result = service.synchronize(context.ownerId, context.brokerAccount.id());

        assertThat(result.status()).isEqualTo("SYNCED_PARTIAL");
        assertThat(result.dealAvailability()).isEqualTo(SnapshotCollectionAvailability.TRUNCATED);
        verify(accountRepository).save(any(Account.class));
    }

    @Test
    void v2SynchronizationRejectsMissingAccountFactsBeforeMutation() {
        V2Context context = v2Context();
        java.time.Instant now = java.time.Instant.now();
        BrokerAccountSnapshotV2Dto malformed = new BrokerAccountSnapshotV2Dto(
                context.brokerAccount.id(), BrokerProvider.KRAKEN, "external-1", Map.of(), List.of(),
                now, null, List.of(), List.of(), "COMPLETE", "FRESH", now, now, List.of());
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id()))
                .thenReturn(malformed);

        assertThatThrownBy(() -> service.synchronize(context.ownerId, context.brokerAccount.id()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Broker account snapshot account facts are incomplete");

        verify(accountRepository, never()).save(any(Account.class));
        assertThat(context.account.getTrades()).isEmpty();
    }

    @Test
    void v2SynchronizationUpdatesExistingPositionWithoutReplacingTradeIdentity() {
        V2Context context = v2Context();
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "2")), List.of()));

        service.synchronize(context.ownerId, context.brokerAccount.id());
        Trade original = context.account.getTrades().getFirst();

        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "1")), List.of()));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        assertThat(context.account.getTrades()).hasSize(1);
        assertThat(context.account.getTrades().getFirst().getTradeId()).isEqualTo(original.getTradeId());
        assertThat(context.account.getTrades().getFirst().getBrokerPositionReference()).isEqualTo("position-1");
        assertThat(context.account.getTrades().getFirst().getQuantity()).isEqualByComparingTo("1");
    }

    @Test
    void v2SynchronizationDoesNotResolveMarketDataForKnownNonCfdTrade() {
        V2Context context = v2Context();
        Trade existing = Trade.builder()
                .symbol("XBT/USD")
                .type(TradeType.BUY)
                .quantity(new BigDecimal("2"))
                .entryPrice(new BigDecimal("100"))
                .tradeStatus(TradeStatus.OPEN)
                .brokerPositionReference("position-1")
                .productType(InstrumentProductType.LINEAR_PERPETUAL)
                .build();
        context.account.addTrade(existing);
        when(financialContracts.resolveIfCfd("XBT/USD"))
                .thenThrow(new AssertionError("known non-CFD trade must not resolve Market Data"));
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "1")), List.of()));

        service.synchronize(context.ownerId, context.brokerAccount.id());

        assertThat(existing.getQuantity()).isEqualByComparingTo("1");
    }

    @Test
    void v2SynchronizationAppliesPartialExternalCloseWithoutClosingTrade() {
        V2Context context = v2Context();
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "2")), List.of()));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        BrokerDealSnapshotV2Dto deal = closeDeal("deal-1", "position-1", "1", "110", "5");
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "1")), List.of(deal)));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        Trade trade = context.account.getTrades().getFirst();
        assertThat(trade.getTradeStatus()).isEqualTo(TradeStatus.OPEN);
        assertThat(trade.getQuantity()).isEqualByComparingTo("1");
        assertThat(trade.getRealizedPnl()).isEqualByComparingTo("5");
        assertThat(trade.getClosedAt()).isNull();
        verify(brokerDeals).record(eq(context.brokerAccount.id()), eq(context.account.getAccountId()), eq(List.of(deal)),
                any());
    }

    @Test
    void v2SynchronizationTreatsHistoricalDealsAsImportedBaseline() {
        V2Context context = v2Context();
        BrokerDealSnapshotV2Dto historicalDeal = closeDeal("deal-1", "position-1", "1", "110", "5");
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "1")),
                        List.of(historicalDeal)));

        service.synchronize(context.ownerId, context.brokerAccount.id());

        Trade trade = context.account.getTrades().getFirst();
        assertThat(trade.getTradeStatus()).isEqualTo(TradeStatus.OPEN);
        assertThat(trade.getQuantity()).isEqualByComparingTo("1");
        assertThat(trade.getBrokerClosedQuantity()).isNull();
        assertThat(trade.getRealizedPnl()).isNull();
        assertThat(trade.getBrokerCloseDealReferences()).isNull();
        assertThat(trade.getBrokerBaselineCloseDealReferences()).isEqualTo("deal-1");
    }

    @Test
    void v2SynchronizationUsesBaselinedDealToProveCloseAfterPositionDisappears() {
        V2Context context = v2Context();
        BrokerDealSnapshotV2Dto historicalDeal = closeDeal("deal-1", "position-1", "1", "110", "5");
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "1")),
                        List.of(historicalDeal)));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(), List.of(historicalDeal)));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        Trade trade = context.account.getTrades().getFirst();
        assertThat(trade.getTradeStatus()).isEqualTo(TradeStatus.CLOSED);
        assertThat(trade.getBrokerCloseDealReferences()).isEqualTo("deal-1");
        assertThat(trade.getRealizedPnl()).isEqualByComparingTo("5");
    }

    @Test
    void v2SynchronizationDoesNotClosePositionPresentDespiteCumulativeDeals() {
        V2Context context = v2Context();
        BrokerDealSnapshotV2Dto historicalDeal = closeDeal("deal-1", "position-1", "1", "110", "5");
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                        v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "1")),
                        List.of(historicalDeal)));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        BrokerDealSnapshotV2Dto contradictoryDeal = closeDeal("deal-2", "position-1", "1", "120", "7");
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "1")),
                        List.of(historicalDeal, contradictoryDeal)));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        Trade trade = context.account.getTrades().getFirst();
        assertThat(trade.getTradeStatus()).isEqualTo(TradeStatus.OPEN);
        assertThat(trade.getQuantity()).isEqualByComparingTo("1");
        assertThat(trade.getBrokerCloseDealReferences()).isNull();
        assertThat(trade.getBrokerBaselineCloseDealReferences()).isEqualTo("deal-1");
        assertThat(trade.getRealizedPnl()).isNull();
    }

    @Test
    void v2SynchronizationAppliesPartialThenFinalCloseAcrossSnapshots() {
        V2Context context = v2Context();
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "2")), List.of()));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        BrokerDealSnapshotV2Dto partial = closeDeal("deal-1", "position-1", "1", "110", "5");
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "1")), List.of(partial)));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        BrokerDealSnapshotV2Dto finalClose = closeDeal("deal-2", "position-1", "1", "120", "7");
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(), List.of(partial, finalClose)));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        Trade trade = context.account.getTrades().getFirst();
        assertThat(trade.getTradeStatus()).isEqualTo(TradeStatus.CLOSED);
        assertThat(trade.getBrokerClosedQuantity()).isEqualByComparingTo("2");
        assertThat(trade.getRealizedPnl()).isEqualByComparingTo("12");
        assertThat(trade.getBrokerCloseDealReferences()).contains("deal-1", "deal-2");
    }

    @Test
    void v2SynchronizationIgnoresUncorrelatedCloseDeal() {
        V2Context context = v2Context();
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "2")), List.of()));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        BrokerDealSnapshotV2Dto unrelated = closeDeal("deal-other", "position-other", "2", "110", "5");
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(), List.of(unrelated)));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        Trade trade = context.account.getTrades().getFirst();
        assertThat(trade.getTradeStatus()).isEqualTo(TradeStatus.OPEN);
        assertThat(trade.getQuantity()).isEqualByComparingTo("2");
        assertThat(trade.getBrokerClosedQuantity()).isNull();
    }

    @Test
    void v2SynchronizationClosesTradeOnlyFromCorrelatedAuthoritativeDeal() {
        V2Context context = v2Context();
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "2")), List.of()));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        BrokerDealSnapshotV2Dto deal = closeDeal("deal-1", "position-1", "2", "110", "5");
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(), List.of(deal)));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        Trade trade = context.account.getTrades().getFirst();
        assertThat(trade.getTradeStatus()).isEqualTo(TradeStatus.CLOSED);
        assertThat(trade.getBrokerPositionReference()).isEqualTo("position-1");
        assertThat(trade.getBrokerCloseDealReference()).isEqualTo("deal-1");
        assertThat(trade.getExitPrice()).isEqualByComparingTo("110");
        assertThat(trade.getPnl()).isEqualByComparingTo("5");
        assertThat(trade.getClosedAt()).isNotNull();
    }

    @Test
    void repeatedCloseSnapshotIsIdempotentAndDoesNotResurrectClosedTrade() {
        V2Context context = v2Context();
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "2")), List.of()));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        BrokerDealSnapshotV2Dto deal = closeDeal("deal-1", "position-1", "2", "110", "5");
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(), List.of(deal)));
        service.synchronize(context.ownerId, context.brokerAccount.id());
        service.synchronize(context.ownerId, context.brokerAccount.id());

        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("position-1", "XBT/USD", "2")), List.of(deal)));
        service.synchronize(context.ownerId, context.brokerAccount.id());

        Trade trade = context.account.getTrades().getFirst();
        assertThat(context.account.getTrades()).hasSize(1);
        assertThat(trade.getTradeStatus()).isEqualTo(TradeStatus.CLOSED);
        assertThat(trade.getPnl()).isEqualByComparingTo("5");
    }

    private V2Context v2Context() {
        return v2Context(BrokerProvider.KRAKEN);
    }

    private V2Context v2Context(UUID provider) {
        UUID ownerId = UUID.randomUUID();
        BrokerAccount brokerAccount = BrokerAccount.create(ownerId, provider,
                ExecutionMode.LIVE, "Kraken live", java.time.Instant.now());
        User owner = new User();
        owner.setUserId(ownerId);
        Account account = Account.builder()
                .brokerAccountId(brokerAccount.id())
                .broker(provider.toString())
                .name("Kraken live")
                .baseCurrency("USD")
                .user(owner)
                .build();
        when(accountRepository.findByBrokerAccountId(brokerAccount.id())).thenReturn(Optional.of(account));
        when(brokerAccountRepository.findByIdAndOwnerId(brokerAccount.id(), ownerId))
                .thenReturn(Optional.of(brokerAccount));
        return new V2Context(ownerId, brokerAccount, account);
    }

    private BrokerAccountSnapshotV2Dto v2Snapshot(BrokerAccount brokerAccount,
                                                   List<BrokerPositionSnapshotV2Dto> positions,
                                                   List<BrokerDealSnapshotV2Dto> deals) {
        return new BrokerAccountSnapshotV2Dto(brokerAccount.id(), brokerAccount.providerRegistrationReference(),
                "external-1", Map.of("USD", new BigDecimal("6000")), positions,
                java.time.Instant.now(), new BrokerAccountFactsV2Dto("USD", new BigDecimal("6000"),
                        new BigDecimal("6000"), new BigDecimal("100"), new BigDecimal("5900")),
                List.of(), deals, "COMPLETE", "FRESH",
                java.time.Instant.now(), java.time.Instant.now(), List.of());
    }

    private BrokerPositionSnapshotV2Dto position(String reference, String instrument, String quantity) {
        return new BrokerPositionSnapshotV2Dto(instrument, new BigDecimal(quantity),
                new BigDecimal("100"), java.time.Instant.now(), reference);
    }

    private BrokerDealSnapshotV2Dto closeDeal(String dealReference, String positionReference,
                                              String quantity, String price, String pnl) {
        return new BrokerDealSnapshotV2Dto(dealReference, positionReference, "XBT/USD", "USD", "SELL",
                new BigDecimal(quantity), new BigDecimal(price), null, null, new BigDecimal(pnl),
                java.time.Instant.now(), true);
    }

    private record V2Context(UUID ownerId, BrokerAccount brokerAccount, Account account) { }

    @Test
    void anUnknownMarketDoesNotCancelTheSynchronizationAndIsRetried() {
        V2Context context = v2Context();
        when(financialContracts.resolveIfCfd("EUR/USD")).thenReturn(eurUsdContract());
        when(financialContracts.resolveIfCfd("US500")).thenThrow(new FinancialContractUnresolvedException(
                ContractResolutionIssue.MARKET_UNKNOWN, "financial contract market is unavailable"));
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(position("known", "EUR/USD", "1000"),
                        position("unknown", "US500", "1")), List.of()));

        service.synchronize(context.ownerId, context.brokerAccount.id());

        assertThat(context.account.getBalances()).hasSize(1);
        assertThat(context.account.getTrades()).hasSize(2);
        Trade known = tradeOf(context, "known");
        assertThat(known.getContractIssue()).isNull();
        assertThat(known.getProductType()).isEqualTo(InstrumentProductType.CFD);
        Trade unknown = tradeOf(context, "unknown");
        assertThat(unknown.getContractIssue()).isEqualTo(ContractResolutionIssue.MARKET_UNKNOWN);
        assertThat(unknown.getProductType()).isNull();
        assertThat(unknown.getContractMultiplier()).isNull();

        org.mockito.Mockito.doReturn(eurUsdContract()).when(financialContracts).resolveIfCfd("US500");
        service.synchronize(context.ownerId, context.brokerAccount.id());

        assertThat(tradeOf(context, "unknown").getContractIssue()).isNull();
        assertThat(tradeOf(context, "unknown").getProductType()).isEqualTo(InstrumentProductType.CFD);
    }

    @Test
    void aCTraderPositionNeverUsesAnotherProductSharingItsSymbol() {
        V2Context context = v2Context(BrokerAccountService.CTRADER_PROVIDER);
        when(financialContracts.resolveIfCfd("ETH/USD")).thenReturn(null);
        BrokerAccountSnapshotV2Dto snapshot = v2Snapshot(context.brokerAccount,
                List.of(position("position-1", "ETH/USD", "1")), List.of());
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(snapshot);

        service.synchronize(context.ownerId, context.brokerAccount.id());

        assertThat(tradeOf(context, "position-1").getContractIssue())
                .isEqualTo(ContractResolutionIssue.MARKET_UNKNOWN);
    }

    private static Trade tradeOf(V2Context context, String reference) {
        return context.account.getTrades().stream()
                .filter(trade -> reference.equals(trade.getBrokerPositionReference())).findFirst().orElseThrow();
    }

    private static InstrumentFinancialContract eurUsdContract() {
        return new InstrumentFinancialContract("EUR/USD", InstrumentProductType.CFD, new CurrencyCode("EUR"),
                new CurrencyCode("USD"), QuantityUnit.UNDERLYING_UNITS, BigDecimal.ONE, 5, 2,
                new BigDecimal("1000"), new BigDecimal("1000"),
                new FinancialContractProvenance("market-data", 1, java.time.Instant.now()));
    }

    @Test
    void onlyDealsThatProveAFillAreRecordedOnOrders() {
        V2Context context = v2Context();
        var executedAt = java.time.Instant.parse("2026-12-27T23:28:13Z");
        var filled = new BrokerDealSnapshotV2Dto("16528785", "17787677", "EUR/USD", "USD", "SELL",
                new BigDecimal("1000"), new BigDecimal("1.06971"), new BigDecimal("0.03"), null, null,
                executedAt, false, "20848440");
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id())).thenReturn(
                v2Snapshot(context.brokerAccount, List.of(),
                        List.of(filled, closeDeal("deal-2", "position-2", "1", "110", "5"))));

        service.synchronize(context.ownerId, context.brokerAccount.id());

        org.mockito.Mockito.verify(orderFills).record(org.mockito.ArgumentMatchers.eq(context.brokerAccount.id()),
                org.mockito.ArgumentMatchers.eq(List.of(new LiveOrderFillService.ReportedFill("20848440", "16528785",
                        new BigDecimal("1000"), new BigDecimal("1.06971"), new BigDecimal("0.03"), executedAt))),
                any());
    }

    @Test
    void aPositionOpenedAndClosedBetweenTwoSynchronizationsIsRecordedOnce() {
        V2Context context = v2Context(BrokerAccountService.CTRADER_PROVIDER);
        java.time.Instant opened = java.time.Instant.parse("2026-12-27T23:28:13Z");
        List<BrokerDealSnapshotV2Dto> deals = List.of(
                deal("close", "BUY", "1000", "1.06991", "-0.20", opened.plusSeconds(1571), true),
                deal("open-1", "SELL", "400", "1.06970", null, opened, false),
                deal("open-2", "SELL", "600", "1.06980", null, opened.plusSeconds(1), false));
        when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id()))
                .thenReturn(v2Snapshot(context.brokerAccount, List.of(), deals));

        service.synchronize(context.ownerId, context.brokerAccount.id());
        service.synchronize(context.ownerId, context.brokerAccount.id());

        assertThat(context.account.getTrades()).singleElement().satisfies(trade -> {
            assertThat(trade.getTradeStatus()).isEqualTo(TradeStatus.CLOSED);
            assertThat(trade.getType()).isEqualTo(TradeType.SELL);
            assertThat(trade.getQuantity()).isEqualByComparingTo("1000");
            assertThat(trade.getEntryPrice()).isEqualByComparingTo("1.06976");
            assertThat(trade.getExitPrice()).isEqualByComparingTo("1.06991");
            assertThat(trade.getPnl()).isEqualByComparingTo("-0.20");
            assertThat(trade.getOpenedAt()).isEqualTo(opened);
            assertThat(trade.getClosedAt()).isEqualTo(opened.plusSeconds(1571));
        });
    }

    @Test
    void aClosedPositionWithoutCompleteEvidenceIsNotRecorded() {
        V2Context context = v2Context(BrokerAccountService.CTRADER_PROVIDER);
        java.time.Instant opened = java.time.Instant.parse("2026-12-27T23:28:13Z");
        BrokerDealSnapshotV2Dto opening = deal("open", "SELL", "1000", "1.06971", null, opened, false);
        List<List<BrokerDealSnapshotV2Dto>> incomplete = List.of(
                List.of(deal("close", "BUY", "1000", "1.06991", "-0.20", opened.plusSeconds(9), true)),
                List.of(opening),
                List.of(opening, deal("close", "BUY", "400", "1.06991", "-0.08", opened.plusSeconds(9), true)),
                List.of(opening, deal("close", "BUY", "1000", "1.06991", null, opened.plusSeconds(9), true)),
                List.of(opening, deal("close", "SELL", "1000", "1.06991", "-0.20", opened.plusSeconds(9), true)));

        for (List<BrokerDealSnapshotV2Dto> deals : incomplete) {
            when(brokerAccountSnapshotV2Client.getAccountSnapshot(context.brokerAccount.id()))
                    .thenReturn(v2Snapshot(context.brokerAccount, List.of(), deals));
            service.synchronize(context.ownerId, context.brokerAccount.id());
        }

        assertThat(context.account.getTrades()).isEmpty();
    }

    private BrokerDealSnapshotV2Dto deal(String reference, String side, String quantity, String price, String pnl,
                                         java.time.Instant executedAt, boolean closing) {
        return new BrokerDealSnapshotV2Dto(reference, "17787677", "EUR/USD", "USD", side,
                new BigDecimal(quantity), new BigDecimal(price), new BigDecimal("0.03"), null,
                pnl == null ? null : new BigDecimal(pnl), executedAt, closing);
    }
}
