package com.hope.trading.trading_core.brokeraccount.application;

import com.hope.trading.trading_core.broker.apiClient.BrokerAccountSnapshotV2Client;
import com.hope.trading.trading_core.broker.apiClient.BrokerApiClient;
import com.hope.trading.trading_core.broker.dto.BrokerAccountFactsV2Dto;
import com.hope.trading.trading_core.broker.dto.BrokerAccountSnapshotV2Dto;
import com.hope.trading.trading_core.broker.service.BrokerSynchronizationService;
import com.hope.trading.trading_core.broker.service.BrokerSynchronizationServiceImpl;
import com.hope.trading.trading_core.broker.service.LiveCfdReconciliationService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.CredentialReference;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.dto.AccountDto;
import com.hope.trading.trading_core.helper.AccountMapper;
import com.hope.trading.trading_core.market_data.service.InstrumentFinancialContractResolver;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.repository.TradeRepository;
import com.hope.trading.trading_core.repository.UserRepository;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.service.TradingCalculatorServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BrokerAccountProvisioningServiceTest {
    @Test
    void importsConnectedCTraderDemoAccountAsTradingOsLive() {
        record CTraderProviderFixture(String externalAccountId, String environment, boolean isLive) {
            BrokerAccountSnapshotV2Dto snapshot(UUID brokerAccountId, UUID providerReference, Instant observedAt) {
                // Provider environment facts stay outside the provider-neutral Trading Core DTO.
                return new BrokerAccountSnapshotV2Dto(
                        brokerAccountId, providerReference, externalAccountId,
                        Map.of("USD", new BigDecimal("10000")), java.util.List.of(), observedAt);
            }
        }

        BrokerAccountRepository brokerAccounts = mock(BrokerAccountRepository.class);
        AccountRepository accounts = mock(AccountRepository.class);
        BrokerAccountSnapshotV2Client snapshots = mock(BrokerAccountSnapshotV2Client.class);
        BrokerSynchronizationService synchronization = mock(BrokerSynchronizationService.class);
        UUID ownerId = UUID.randomUUID();
        UUID brokerAccountId = UUID.randomUUID();
        UUID providerReference = UUID.randomUUID();
        Instant observedAt = Instant.parse("2026-10-27T04:00:00Z");
        CTraderProviderFixture providerFixture = new CTraderProviderFixture(
                "FTMO-CTRADER-DEMO-49289512", "DEMO", false);
        BrokerAccountSnapshotV2Dto snapshot = providerFixture.snapshot(
                brokerAccountId, providerReference, observedAt);

        when(brokerAccounts.findByIdAndOwnerIdForUpdate(brokerAccountId, ownerId)).thenReturn(Optional.empty());
        when(snapshots.getAccountSnapshot(brokerAccountId)).thenReturn(snapshot);
        when(brokerAccounts.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        Account account = mock(Account.class);
        User user = mock(User.class);
        when(user.getUserId()).thenReturn(ownerId);
        when(account.getUser()).thenReturn(user);
        when(accounts.findByBrokerAccountId(brokerAccountId)).thenReturn(Optional.of(account));

        BrokerAccountProvisioningService service = new BrokerAccountProvisioningService(
                brokerAccounts, accounts, mock(UserRepository.class), snapshots, synchronization,
                mock(AccountMapper.class), Clock.fixed(observedAt, ZoneOffset.UTC));

        AccountDto result = service.provision(ownerId, brokerAccountId);

        assertThat(result).isNull();
        assertThat(providerFixture.environment()).isEqualTo("DEMO");
        assertThat(providerFixture.isLive()).isFalse();
        verify(brokerAccounts).save(argThat(value ->
                value.executionMode() == com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode.LIVE
                        && value.externalAccountId().equals(providerFixture.externalAccountId())));
    }

    @Test
    void provisionsCTraderAccountWithoutAccountMarginsFromASingleSnapshot() {
        var fixture = new ProvisioningFixture(PROFILE_ID);
        when(fixture.snapshots.getAccountSnapshot(fixture.brokerAccount.id()))
                .thenReturn(fixture.snapshot(fixture.equity(), "FRESH"));

        fixture.service.provision(fixture.ownerId, fixture.brokerAccount.id());

        Account created = fixture.saved.get();
        assertThat(created.getStartingBalance()).isEqualByComparingTo("50000");
        assertThat(created.getEquity()).isEqualByComparingTo("50000");
        assertThat(created.getBrokerSnapshotCompleteness()).isEqualTo("INCOMPLETE");
        assertThat(fixture.brokerAccount.lastSynchronizedAt()).isEqualTo(NOW);
        verify(fixture.risk).assignProfile(any(), eq(PROFILE_ID), eq("1.0.0"), eq(NOW), any());
        verify(fixture.planningProfiles).ensureProfile(fixture.ownerId, fixture.brokerAccount, created);
        // The cTrader cooldown refuses a second snapshot.
        verify(fixture.snapshots, times(1)).getAccountSnapshot(fixture.brokerAccount.id());
    }

    @Test
    void refusesToProvisionWithoutReliableEquity() {
        var fixture = new ProvisioningFixture(PROFILE_ID);
        when(fixture.snapshots.getAccountSnapshot(fixture.brokerAccount.id())).thenReturn(fixture.snapshot(
                BrokerAccountFactsV2Dto.EquityFactDto.unavailable("EQUITY_UNAVAILABLE"), "FRESH"));

        assertThatThrownBy(() -> fixture.service.provision(fixture.ownerId, fixture.brokerAccount.id()))
                .isInstanceOf(BrokerAccountSnapshotIncompleteException.class);
        assertThat(fixture.saved.get()).isNull();
    }

    @Test
    void refusesToProvisionFromAStaleSnapshot() {
        var fixture = new ProvisioningFixture(PROFILE_ID);
        when(fixture.snapshots.getAccountSnapshot(fixture.brokerAccount.id()))
                .thenReturn(fixture.snapshot(fixture.equity(), "STALE"));

        assertThatThrownBy(() -> fixture.service.provision(fixture.ownerId, fixture.brokerAccount.id()))
                .isInstanceOf(BrokerAccountSnapshotIncompleteException.class);
        assertThat(fixture.saved.get()).isNull();
    }

    @Test
    void refusesToProvisionWithoutARiskPolicy() {
        var fixture = new ProvisioningFixture(null);
        when(fixture.snapshots.getAccountSnapshot(fixture.brokerAccount.id()))
                .thenReturn(fixture.snapshot(fixture.equity(), "FRESH"));

        assertThatThrownBy(() -> fixture.service.provision(fixture.ownerId, fixture.brokerAccount.id()))
                .hasMessageContaining("no risk profile reference");
        verify(fixture.risk, never()).assignProfile(any(), any(), any(), any(), any());
    }

    private static final Instant NOW = Instant.parse("2026-12-27T14:00:00Z");
    private static final UUID PROFILE_ID = UUID.randomUUID();

    /** Provisioning with the real synchronization service; only storage and the broker are replaced. */
    private static final class ProvisioningFixture {
        final UUID ownerId = UUID.randomUUID();
        final BrokerAccountSnapshotV2Client snapshots = mock(BrokerAccountSnapshotV2Client.class);
        final RiskPersistence risk = mock(RiskPersistence.class);
        final ConnectedAccountPlanningProfileProvisioner planningProfiles =
                mock(ConnectedAccountPlanningProfileProvisioner.class);
        final AtomicReference<Account> saved = new AtomicReference<>();
        final BrokerAccount brokerAccount;
        final BrokerAccountProvisioningService service;

        ProvisioningFixture(UUID profileId) {
            brokerAccount = BrokerAccount.create(ownerId, UUID.randomUUID(), ExecutionMode.LIVE, "FTMO", NOW,
                    profileId, profileId == null ? null : "1.0.0");
            brokerAccount.markPendingValidation(NOW);
            brokerAccount.markConnected(new CredentialReference(UUID.randomUUID()), "123", NOW);

            BrokerAccountRepository brokerAccounts = mock(BrokerAccountRepository.class);
            when(brokerAccounts.findByIdAndOwnerIdForUpdate(brokerAccount.id(), ownerId))
                    .thenReturn(Optional.of(brokerAccount));
            when(brokerAccounts.findByIdAndOwnerId(brokerAccount.id(), ownerId))
                    .thenReturn(Optional.of(brokerAccount));
            AccountRepository accounts = mock(AccountRepository.class);
            when(accounts.findByBrokerAccountId(brokerAccount.id()))
                    .thenAnswer(call -> Optional.ofNullable(saved.get()));
            when(accounts.save(any(Account.class))).thenAnswer(call -> {
                saved.set(call.getArgument(0));
                return call.getArgument(0);
            });
            UserRepository users = mock(UserRepository.class);
            User user = new User();
            user.setUserId(ownerId);
            when(users.getReferenceById(ownerId)).thenReturn(user);
            when(risk.profile(PROFILE_ID, "1.0.0")).thenReturn(Optional.of(mock(RiskPersistence.Profile.class)));
            PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
            when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

            var synchronization = new BrokerSynchronizationServiceImpl(users, accounts, mock(TradeRepository.class),
                    new TradingCalculatorServiceImpl(), mock(BrokerApiClient.class), snapshots, new AccountMapper(),
                    brokerAccounts, mock(InstrumentFinancialContractResolver.class),
                    mock(LiveCfdReconciliationService.class), transactions, planningProfiles,
                    mock(com.hope.trading.trading_core.execution.application.service.LiveOrderFillService.class),
                    mock(com.hope.trading.trading_core.positionclose.application.service.PositionCloseService.class),
                    mock(com.hope.trading.trading_core.tradereview.BrokerDealService.class));
            service = new BrokerAccountProvisioningService(brokerAccounts, accounts, users, snapshots,
                    synchronization, mock(AccountMapper.class), Clock.fixed(NOW, ZoneOffset.UTC), risk);
        }

        BrokerAccountFactsV2Dto.EquityFactDto equity() {
            return new BrokerAccountFactsV2Dto.EquityFactDto(new BigDecimal("50000"), "USD", "BROKER_DERIVED",
                    "AVAILABLE", NOW, NOW, true, true, true, "CTRADER", "BALANCE_WHEN_NO_OPEN_POSITIONS", List.of());
        }

        BrokerAccountSnapshotV2Dto snapshot(BrokerAccountFactsV2Dto.EquityFactDto equity, String freshness) {
            BigDecimal value = equity.value();
            var facts = new BrokerAccountFactsV2Dto("USD", new BigDecimal("50000"), value, null, null,
                    null, null, 2, null, equity, null);
            return new BrokerAccountSnapshotV2Dto(brokerAccount.id(), brokerAccount.providerRegistrationReference(),
                    "123", Map.of("USD", new BigDecimal("50000")), List.of(), NOW, facts, List.of(), List.of(),
                    "INCOMPLETE", freshness, NOW, NOW,
                    List.of("USED_MARGIN_UNAVAILABLE", "FREE_MARGIN_UNAVAILABLE"));
        }
    }
}
