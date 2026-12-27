package com.hope.trading.trading_core.brokeraccount.application;

import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.RiskProfileValidator;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.tradeplanning.application.TradePlanningProfileRepository;
import com.hope.trading.trading_core.tradeplanning.application.TradePlanningProfileService;
import com.hope.trading.trading_core.tradeplanning.domain.TradePlanningProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConnectedAccountPlanningProfileProvisionerTest {
    private static final Instant NOW = Instant.parse("2026-12-27T16:00:00Z");
    private static final UUID KRAKEN_PROVIDER = UUID.fromString("7f6f5f8e-3d42-4a0d-9e11-4d8f2a7c6b01");

    private final UUID ownerId = UUID.randomUUID();
    private final InMemoryProfiles profiles = new InMemoryProfiles();
    private final RiskPersistence risk = mock(RiskPersistence.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final BrokerAccountRepository brokerAccounts = mock(BrokerAccountRepository.class);
    private final TradePlanningProfileService service = new TradePlanningProfileService(
            accounts, profiles, brokerAccounts, Clock.fixed(NOW, ZoneOffset.UTC));
    private final ConnectedAccountPlanningProfileProvisioner provisioner =
            new ConnectedAccountPlanningProfileProvisioner(profiles, service, risk, new RiskProfileValidator());
    private Account account;

    @BeforeEach
    void setUp() {
        User user = new User();
        user.setUserId(ownerId);
        account = Account.builder().accountId(UUID.randomUUID()).baseCurrency("USD").user(user)
                .equity(new BigDecimal("99000")).build();
        account.setStartingBalance(new BigDecimal("100000"));
        when(accounts.findById(account.getAccountId())).thenReturn(Optional.of(account));
        when(risk.assignedProfile(account.getAccountId())).thenReturn(Optional.of(riskProfile()));
    }

    @Test
    void givesAConnectedCTraderAccountAnEffectiveProfile() {
        provisioner.ensureProfile(ownerId, brokerAccount(BrokerAccountService.CTRADER_PROVIDER, ExecutionMode.LIVE),
                account);

        TradePlanningProfile effective = service.effective(ownerId, account.getAccountId());
        // min(1% position risk, 3% exposure with a 1% stop) of 100,000
        assertThat(effective.riskBudget().amount()).isEqualByComparingTo("30");
        assertThat(effective.riskBudget().currency()).isEqualTo("USD");
        assertThat(effective.preferences().entryType()).isEqualTo(TradePlanningProfile.EntryType.MARKET);
    }

    @Test
    void keepsTheAssignedProfileOnTheNextSynchronization() {
        BrokerAccount brokerAccount = brokerAccount(BrokerAccountService.CTRADER_PROVIDER, ExecutionMode.LIVE);
        provisioner.ensureProfile(ownerId, brokerAccount, account);
        TradePlanningProfile first = service.effective(ownerId, account.getAccountId());

        provisioner.ensureProfile(ownerId, brokerAccount, account);

        assertThat(service.effective(ownerId, account.getAccountId())).isEqualTo(first);
        assertThat(profiles.appended).hasSize(1);
    }

    @Test
    void leavesOtherAccountsUnchanged() {
        provisioner.ensureProfile(ownerId, brokerAccount(KRAKEN_PROVIDER, ExecutionMode.LIVE), account);
        provisioner.ensureProfile(ownerId, brokerAccount(BrokerAccountService.CTRADER_PROVIDER, ExecutionMode.PAPER),
                account);

        assertThat(profiles.appended).isEmpty();
    }

    @Test
    void createsNothingWithoutARiskPolicyOrCapital() {
        BrokerAccount brokerAccount = brokerAccount(BrokerAccountService.CTRADER_PROVIDER, ExecutionMode.LIVE);
        when(risk.assignedProfile(account.getAccountId())).thenReturn(Optional.empty());
        provisioner.ensureProfile(ownerId, brokerAccount, account);

        when(risk.assignedProfile(account.getAccountId())).thenReturn(Optional.of(riskProfile()));
        account.setStartingBalance(null);
        account.setEquity(null);
        provisioner.ensureProfile(ownerId, brokerAccount, account);

        assertThat(profiles.appended).isEmpty();
    }

    private BrokerAccount brokerAccount(UUID provider, ExecutionMode mode) {
        return BrokerAccount.create(ownerId, provider, mode, "FTMO", NOW, UUID.randomUUID(), "1.0.0");
    }

    private static RiskPersistence.Profile riskProfile() {
        return new RiskPersistence.Profile(UUID.randomUUID(), "1.0.0", "TRADING_OS_STANDARD_RISK", "1.0.0",
                "PLATFORM", NOW, "test", NOW, "test", List.of(
                rule("MAX_POSITION_RISK", "POSITION", 10, "0.01"),
                rule("MAX_EXPOSURE", "PORTFOLIO", 20, "0.03"),
                rule("DAILY_DRAWDOWN", "ACCOUNT", 30, "0.03")));
    }

    private static RiskPersistence.ProfileRule rule(String id, String category, int priority, String ratio) {
        return new RiskPersistence.ProfileRule(id, "1.0.0", category, "BLOCKING", priority,
                new BigDecimal(ratio), "test");
    }

    private static final class InMemoryProfiles implements TradePlanningProfileRepository {
        final List<TradePlanningProfile> appended = new ArrayList<>();
        private final Map<UUID, TradePlanningProfile> assigned = new HashMap<>();

        @Override
        public Optional<TradePlanningProfile> find(UUID id, long version) {
            return appended.stream().filter(value -> value.id().equals(id) && value.version() == version).findFirst();
        }

        @Override
        public Optional<TradePlanningProfile> findLatest(UUID id) {
            return appended.stream().filter(value -> value.id().equals(id)).reduce((first, last) -> last);
        }

        @Override
        public Optional<TradePlanningProfile> findAssigned(UUID accountId) {
            return Optional.ofNullable(assigned.get(accountId));
        }

        @Override
        public TradePlanningProfile append(TradePlanningProfile profile) {
            appended.add(profile);
            return profile;
        }

        @Override
        public void assign(UUID accountId, UUID profileId, long version, UUID actorId, Instant assignedAt) {
            assigned.put(accountId, find(profileId, version).orElseThrow());
        }
    }
}
