package com.hope.trading.trading_core.controller;

import com.hope.trading.trading_core.broker.apiClient.BrokerAccountSnapshotV2Client;
import com.hope.trading.trading_core.broker.apiClient.BrokerApiClient;
import com.hope.trading.trading_core.broker.dto.AccountBalanceDto;
import com.hope.trading.trading_core.broker.dto.BrokerAccountDto;
import com.hope.trading.trading_core.broker.dto.BrokerAccountSnapshotV2Dto;
import com.hope.trading.trading_core.broker.dto.BrokerPositionPnlSnapshotV2Dto;
import com.hope.trading.trading_core.broker.dto.BrokerPositionSnapshotV2Dto;
import com.hope.trading.trading_core.broker.dto.SnapshotCollectionAvailability;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.dashboard.integration.BrokerDashboardMapper;
import com.hope.trading.trading_core.dashboard.integration.PositionFact;
import com.hope.trading.trading_core.dashboard.model.OpenPositionDashboardView;
import com.hope.trading.trading_core.dashboard.service.PositionQueryService;
import com.hope.trading.trading_core.dashboard.service.PositionIntelligenceQueryService;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.helper.TradeType;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.positionfollowup.PositionFollowUp;
import com.hope.trading.trading_core.positionfollowup.PositionFollowUpService;
import com.hope.trading.trading_core.service.AccountService;
import com.hope.trading.trading_core.exception.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PositionControllerTest {

    private final AccountService accountService = mock(AccountService.class);
    private final BrokerApiClient brokerApiClient = mock(BrokerApiClient.class);
    private final BrokerAccountRepository brokerAccountRepository = mock(BrokerAccountRepository.class);
    private final BrokerAccountSnapshotV2Client brokerAccountSnapshots = mock(BrokerAccountSnapshotV2Client.class);
    private final BrokerDashboardMapper brokerMapper = new BrokerDashboardMapper();
    private final PositionQueryService positionQueryService = mock(PositionQueryService.class);
    private final PositionIntelligenceQueryService positionIntelligenceQueryService = mock(PositionIntelligenceQueryService.class);
    private final PositionFollowUpService positionFollowUpService = mock(PositionFollowUpService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(
             new PositionController(accountService, brokerApiClient, brokerMapper, positionQueryService,
                     positionIntelligenceQueryService, brokerAccountRepository, brokerAccountSnapshots, positionFollowUpService)
    ).build();

    private UUID accountId;
    private UUID brokerAccountId;
    private UUID userId;
    private String username;
    private Account account;

    @BeforeEach
    void setUp() {
        accountId = UUID.randomUUID();
        brokerAccountId = UUID.randomUUID();
        userId = UUID.randomUUID();
        username = "trader@test.com";
        account = new Account();
        account.setAccountId(accountId);
        account.setName("Test Account");
        account.setBaseCurrency("USD");
        account.setBrokerAccountId(brokerAccountId);
        User owner = new User();
        owner.setUserId(userId);
        account.setUser(owner);
        account.setBalances(List.of());
        BrokerAccount brokerAccount = mock(BrokerAccount.class);
        when(brokerAccount.ownerId()).thenReturn(userId);
        when(brokerAccount.executionMode()).thenReturn(ExecutionMode.LIVE);
        when(brokerAccountRepository.findById(brokerAccountId)).thenReturn(java.util.Optional.of(brokerAccount));
    }

    @Test
    void findPositionsReportsUnavailableBrokerDataInsteadOfAnEmptyList() throws Exception {
        when(accountService.getAccountById(accountId, username)).thenReturn(account);
        when(brokerApiClient.getAccount()).thenThrow(new RuntimeException("Broker unavailable"));

        mvc.perform(get("/api/v1/accounts/{accountId}/positions", accountId)
                        .principal(authentication()))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void cTraderPositionsComeFromTheStoredSnapshotOfTheSelectedAccount() throws Exception {
        useCTraderAccount();
        Instant observedAt = Instant.parse("2026-12-27T22:20:00Z");
        when(brokerAccountSnapshots.getLatestAccountSnapshot(brokerAccountId)).thenReturn(cTraderSnapshot(
                brokerAccountId, observedAt, List.of(cTraderPosition()), List.of("EQUITY_UNAVAILABLE")));
        when(positionQueryService.findCTraderPositions(any(), any(), any(), any(), any())).thenReturn(List.of());

        mvc.perform(get("/api/v1/accounts/{accountId}/positions", accountId).principal(authentication()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Observed-At", observedAt.toString()));

        org.mockito.ArgumentCaptor<List<PositionFact>> facts = org.mockito.ArgumentCaptor.captor();
        verify(positionQueryService).findCTraderPositions(eq(accountId), facts.capture(), any(), any(), eq("USD"));
        PositionFact fact = facts.getValue().getFirst();
        assertThat(fact.positionId()).isEqualTo("900");
        assertThat(fact.side()).isEqualTo(TradeType.SELL);
        assertThat(fact.quantity()).isEqualByComparingTo("1000");
        assertThat(fact.stopLoss()).isEqualByComparingTo("1.18");
        assertThat(fact.brokerUnrealizedPnl()).isEqualByComparingTo("-0.42");
        assertThat(fact.openedAt()).isNull();
        assertThat(fact.dataAt()).isEqualTo(observedAt);
        verifyNoInteractions(brokerApiClient);
        verify(brokerAccountSnapshots, org.mockito.Mockito.never()).getAccountSnapshot(any());
    }

    @Test
    void cTraderPositionsAreUnavailableWhenTheSnapshotCannotProveThem() throws Exception {
        useCTraderAccount();
        Instant now = Instant.now();
        when(brokerAccountSnapshots.getLatestAccountSnapshot(brokerAccountId))
                .thenThrow(new RuntimeException("no snapshot"))
                .thenReturn(null)
                .thenReturn(cTraderSnapshot(UUID.randomUUID(), now, List.of(), List.of()))
                .thenReturn(cTraderSnapshot(brokerAccountId, now, null, List.of()))
                .thenReturn(cTraderSnapshot(brokerAccountId, now, List.of(cTraderPosition()),
                        List.of("SYMBOL_MAPPING_UNAVAILABLE:42")));

        for (int attempt = 0; attempt < 5; attempt++) {
            mvc.perform(get("/api/v1/accounts/{accountId}/positions", accountId).principal(authentication()))
                    .andExpect(status().isServiceUnavailable());
        }
        verifyNoInteractions(positionQueryService);
    }

    @Test
    void anOldEmptySnapshotDoesNotProveThatNoPositionIsOpen() throws Exception {
        useCTraderAccount();
        Instant observedAt = Instant.now().minusSeconds(1740);
        when(brokerAccountSnapshots.getLatestAccountSnapshot(brokerAccountId))
                .thenReturn(cTraderSnapshot(brokerAccountId, Instant.now(), List.of(), List.of()))
                .thenReturn(cTraderSnapshot(brokerAccountId, observedAt, List.of(), List.of()))
                .thenReturn(cTraderSnapshot(brokerAccountId, Instant.now().minusSeconds(2160), List.of(), List.of()));

        mvc.perform(get("/api/v1/accounts/{accountId}/positions", accountId).principal(authentication()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/v1/accounts/{accountId}/positions", accountId).principal(authentication()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("POSITION_SNAPSHOT_TOO_OLD"))
                .andExpect(jsonPath("$.observedAt").value(observedAt.toString()))
                .andExpect(jsonPath("$.late").value(false))
                .andExpect(jsonPath("$.nextStep").value("RETRY_LATER"));
        mvc.perform(get("/api/v1/accounts/{accountId}/positions", accountId).principal(authentication()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.late").value(true))
                .andExpect(jsonPath("$.nextStep").value("ACT_FIRST"));
    }

    @Test
    void anAccountLinkedToNoBrokerAccountSaysThatWaitingChangesNothing() throws Exception {
        account.setBrokerAccountId(null);
        when(accountService.getAccountById(accountId, username)).thenReturn(account);

        for (String path : List.of("/positions", "/positions/900/intelligence", "/positions/900/follow-up")) {
            mvc.perform(get("/api/v1/accounts/" + accountId + path).principal(authentication()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_LINKED"))
                    .andExpect(jsonPath("$.nextStep").value("ACT_FIRST"));
        }
    }

    @Test
    void aCTraderPositionShowsWhyItsContractIsUnresolved() throws Exception {
        useCTraderAccount();
        when(brokerAccountSnapshots.getLatestAccountSnapshot(brokerAccountId)).thenReturn(cTraderSnapshot(
                brokerAccountId, Instant.now(), List.of(cTraderPosition()), List.of()));
        OpenPositionDashboardView view = new OpenPositionDashboardView("900", accountId, null, "EUR/USD", null,
                null, null, null, null, null, null, null, null, null, null, null, null, false, null, null, null,
                null, null, null);
        when(positionQueryService.findCTraderPositions(any(), any(), any(), any(), any())).thenReturn(List.of(view));
        account.getTrades().add(com.hope.trading.trading_core.model.Trade.builder().brokerPositionReference("900")
                .contractIssue(com.hope.trading.trading_core.shared.domain.model
                        .ContractResolutionIssue.MARKET_UNKNOWN).build());

        mvc.perform(get("/api/v1/accounts/{accountId}/positions", accountId).principal(authentication()))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$[0].contractIssue").value("MARKET_UNKNOWN"));
    }

    @Test
    void cTraderIntelligenceUsesTheStoredSnapshot() throws Exception {
        useCTraderAccount();
        when(brokerAccountSnapshots.getLatestAccountSnapshot(brokerAccountId)).thenReturn(cTraderSnapshot(
                brokerAccountId, Instant.now(), List.of(cTraderPosition()), List.of()));
        OpenPositionDashboardView position = mock(OpenPositionDashboardView.class);
        when(position.positionId()).thenReturn("900");
        when(positionQueryService.findCTraderPositions(any(), any(), any(), any(), any()))
                .thenReturn(List.of(position));

        mvc.perform(get("/api/v1/accounts/{accountId}/positions/{positionId}/intelligence", accountId, "900")
                        .principal(authentication()))
                .andExpect(status().isOk());

        verify(positionIntelligenceQueryService).query(eq(userId), eq(account), eq(position),
                eq(new BigDecimal("100000")), any());
        verifyNoInteractions(brokerApiClient);
    }

    @Test
    void theFollowUpComparesOnlyTheSelectedPositionWithTheTimeOfItsSnapshot() throws Exception {
        useCTraderAccount();
        Instant observedAt = Instant.now().minusSeconds(600);
        when(brokerAccountSnapshots.getLatestAccountSnapshot(brokerAccountId)).thenReturn(cTraderSnapshot(
                brokerAccountId, observedAt, List.of(cTraderPosition()), List.of()));
        OpenPositionDashboardView selected = mock(OpenPositionDashboardView.class);
        when(selected.positionId()).thenReturn("900");
        OpenPositionDashboardView other = mock(OpenPositionDashboardView.class);
        when(other.positionId()).thenReturn("901");
        when(positionQueryService.findCTraderPositions(any(), any(), any(), any(), any()))
                .thenReturn(List.of(other, selected));
        when(positionFollowUpService.follow(List.of(selected), observedAt))
                .thenReturn(new PositionFollowUp(observedAt, List.of(), null, List.of()));

        mvc.perform(get("/api/v1/accounts/{accountId}/positions/{positionId}/follow-up", accountId, "900")
                        .principal(authentication()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.positionsObservedAt").exists());

        verify(positionFollowUpService).follow(List.of(selected), observedAt);
        verifyNoInteractions(brokerApiClient);
        verify(brokerAccountSnapshots, org.mockito.Mockito.never()).getAccountSnapshot(any());
    }

    @Test
    void theFollowUpIsRefusedForAnUnknownPositionAndForTheAccountOfSomeoneElse() {
        useCTraderAccount();
        when(brokerAccountSnapshots.getLatestAccountSnapshot(brokerAccountId)).thenReturn(cTraderSnapshot(
                brokerAccountId, Instant.now(), List.of(cTraderPosition()), List.of()));
        when(positionQueryService.findCTraderPositions(any(), any(), any(), any(), any())).thenReturn(List.of());
        UUID foreignAccountId = UUID.randomUUID();
        when(accountService.getAccountById(foreignAccountId, username))
                .thenThrow(new EntityNotFoundException("account not found"));

        for (UUID account : List.of(accountId, foreignAccountId)) {
            Exception exception = assertThrows(Exception.class, () ->
                    mvc.perform(get("/api/v1/accounts/{accountId}/positions/{positionId}/follow-up", account, "900")
                            .principal(authentication())));
            assertThat(exception).hasCauseInstanceOf(EntityNotFoundException.class);
        }
        verifyNoInteractions(positionFollowUpService);
    }

    private void useCTraderAccount() {
        when(accountService.getAccountById(accountId, username)).thenReturn(account);
        BrokerAccount cTrader = mock(BrokerAccount.class);
        when(cTrader.id()).thenReturn(brokerAccountId);
        when(cTrader.ownerId()).thenReturn(userId);
        when(cTrader.executionMode()).thenReturn(ExecutionMode.LIVE);
        when(cTrader.providerRegistrationReference()).thenReturn(BrokerAccountService.CTRADER_PROVIDER);
        when(brokerAccountRepository.findById(brokerAccountId)).thenReturn(java.util.Optional.of(cTrader));
    }

    private BrokerPositionSnapshotV2Dto cTraderPosition() {
        return new BrokerPositionSnapshotV2Dto("EUR/USD", new BigDecimal("-1000"), new BigDecimal("1.17432"),
                Instant.now(), "900", null, new BigDecimal("1.18"));
    }

    private BrokerAccountSnapshotV2Dto cTraderSnapshot(UUID id, Instant observedAt,
                                                       List<BrokerPositionSnapshotV2Dto> positions,
                                                       List<String> reasons) {
        return new BrokerAccountSnapshotV2Dto(id, BrokerAccountService.CTRADER_PROVIDER, "50056451",
                Map.of("USD", new BigDecimal("100000")), positions, observedAt, null, List.of(), List.of(),
                List.of(new BrokerPositionPnlSnapshotV2Dto("900", new BigDecimal("-0.40"), new BigDecimal("-0.42"), 2)),
                null, null, SnapshotCollectionAvailability.AVAILABLE_NON_EMPTY, null, true,
                "INCOMPLETE", "FRESH", observedAt, observedAt, reasons);
    }

    @Test
    void findPositionsReturnsInternalServerErrorWhenAccountBrokerRelationIsInvalid() throws Exception {
        when(accountService.getAccountById(accountId, username)).thenReturn(account);
        when(brokerAccountRepository.findById(brokerAccountId)).thenReturn(java.util.Optional.empty());

        mvc.perform(get("/api/v1/accounts/{accountId}/positions", accountId)
                        .principal(authentication()))
                .andExpect(status().isInternalServerError());
    }

    @Test
    void paperPositionsUseLocalStateWithoutCallingBroker() throws Exception {
        when(accountService.getAccountById(accountId, username)).thenReturn(account);
        BrokerAccount paper = mock(BrokerAccount.class);
        when(paper.ownerId()).thenReturn(userId);
        when(paper.executionMode()).thenReturn(ExecutionMode.PAPER);
        when(brokerAccountRepository.findById(brokerAccountId)).thenReturn(java.util.Optional.of(paper));
        when(positionQueryService.findPaperPositions(eq(account), any())).thenReturn(List.of());

        mvc.perform(get("/api/v1/accounts/{accountId}/positions", accountId)
                        .principal(authentication()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        org.mockito.Mockito.verifyNoInteractions(brokerApiClient);
        org.mockito.Mockito.verify(positionQueryService).findPaperPositions(eq(account), any());
    }

    @Test
    void positionIntelligenceUsesTheSelectedPaperPositionAndPreservesAccountContext() throws Exception {
        when(accountService.getAccountById(accountId, username)).thenReturn(account);
        BrokerAccount paper = mock(BrokerAccount.class);
        when(paper.ownerId()).thenReturn(userId);
        when(paper.executionMode()).thenReturn(ExecutionMode.PAPER);
        when(brokerAccountRepository.findById(brokerAccountId)).thenReturn(java.util.Optional.of(paper));
        OpenPositionDashboardView position = new OpenPositionDashboardView(
                "paper-position", accountId, UUID.randomUUID(), "BTC/USD", TradeType.BUY,
                new BigDecimal("1"), new BigDecimal("100"), new BigDecimal("101"), null, null,
                new BigDecimal("1"), new BigDecimal("1"), null, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("101"), com.hope.trading.trading_core.dashboard.model.PositionProtectionStatus.UNKNOWN,
                true, Instant.now(), Instant.now(), Instant.now(),
                com.hope.trading.trading_core.dashboard.model.PositionSource.TRADING_CORE,
                com.hope.trading.trading_core.dashboard.model.PositionValuationStatus.FRESH, "USD");
        when(positionQueryService.findPaperPositions(eq(account), any(), any())).thenReturn(List.of(position));
        var intelligence = mock(com.hope.trading.trading_core.dashboard.model.PositionIntelligenceView.class);
        when(positionIntelligenceQueryService.query(eq(userId), eq(account), eq(position), any(), any()))
                .thenReturn(intelligence);

        mvc.perform(get("/api/v1/accounts/{accountId}/positions/{positionId}/intelligence", accountId,
                        "paper-position").principal(authentication()))
                .andExpect(status().isOk());

        verify(positionIntelligenceQueryService).query(eq(userId), eq(account), eq(position), any(), any());
        verifyNoInteractions(brokerApiClient);
    }

    @Test
    void findPositionsReturnsEmptyListWhenNoOpenPositions() throws Exception {
        when(accountService.getAccountById(accountId, username)).thenReturn(account);
        when(brokerApiClient.getAccount()).thenReturn(emptyBrokerDto());
        when(positionQueryService.findPositions(eq(accountId), any(), any(), any()))
                .thenReturn(List.of());

        mvc.perform(get("/api/v1/accounts/{accountId}/positions", accountId)
                        .principal(authentication()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void findPositionsReturnsPositionList() throws Exception {
        when(accountService.getAccountById(accountId, username)).thenReturn(account);
        when(brokerApiClient.getAccount()).thenReturn(emptyBrokerDto());

        OpenPositionDashboardView position = new OpenPositionDashboardView(
                "pos-1", accountId, UUID.randomUUID(), "BTC/USD",
                TradeType.BUY, new BigDecimal("0.1"), new BigDecimal("50000"),
                new BigDecimal("51000"), null, null,
                new BigDecimal("100"), new BigDecimal("2"),
                new BigDecimal("100"), new BigDecimal("0"), new BigDecimal("0"),
                new BigDecimal("5100"), com.hope.trading.trading_core.dashboard.model.PositionProtectionStatus.MISSING_STOP_LOSS,
                  true, Instant.now(), Instant.now(), Instant.now(),
                  com.hope.trading.trading_core.dashboard.model.PositionSource.BROKER,
                  com.hope.trading.trading_core.dashboard.model.PositionValuationStatus.FRESH,
                  "USD"
         );
        when(positionQueryService.findPositions(eq(accountId), any(), any(), any()))
                .thenReturn(List.of(position));

        mvc.perform(get("/api/v1/accounts/{accountId}/positions", accountId)
                        .principal(authentication()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[0].positionId").value("pos-1"))
                .andExpect(jsonPath("$[0].symbol").value("BTC/USD"))
                .andExpect(jsonPath("$[0].side").value("BUY"));
    }

    @Test
    void nonOwnerCannotRetrievePositions() {
        UUID foreignAccountId = UUID.randomUUID();
        when(accountService.getAccountById(foreignAccountId, username))
                .thenThrow(new EntityNotFoundException("account not found"));

        Exception exception = assertThrows(Exception.class, () ->
                mvc.perform(get("/api/v1/accounts/{accountId}/positions", foreignAccountId)
                                .principal(authentication()))
        );

        assertThat(exception).hasCauseInstanceOf(EntityNotFoundException.class);
    }

    private BrokerAccountDto emptyBrokerDto() {
        BrokerAccountDto dto = new BrokerAccountDto();
        dto.setBrokerAccountId("broker-1");
        dto.setBroker("KRAKEN");
        dto.setBaseCurrency("USD");
        dto.setBalances(new AccountBalanceDto());
        dto.setOpenTrades(List.of());
        dto.setDataAt(Instant.now());
        return dto;
    }

    private UsernamePasswordAuthenticationToken authentication() {
        UserDto user = new UserDto();
        user.setUsername(username);
        user.setUserId(userId);
        return new UsernamePasswordAuthenticationToken(user, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }
}
