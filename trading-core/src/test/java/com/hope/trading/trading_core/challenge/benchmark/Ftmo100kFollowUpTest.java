package com.hope.trading.trading_core.challenge.benchmark;

import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerProvider;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.challenge.application.ChallengeDefinitionRepository;
import com.hope.trading.trading_core.challenge.application.ChallengeInstanceRepository;
import com.hope.trading.trading_core.challenge.application.ChallengeProgress;
import com.hope.trading.trading_core.challenge.application.ChallengeProgressService;
import com.hope.trading.trading_core.challenge.application.ChallengeReadinessService;
import com.hope.trading.trading_core.challenge.application.ChallengeValidationException;
import com.hope.trading.trading_core.challenge.application.EndChallengeService;
import com.hope.trading.trading_core.challenge.application.ExecutedTradingEvidenceReader;
import com.hope.trading.trading_core.challenge.application.StartChallengeCommand;
import com.hope.trading.trading_core.challenge.application.StartChallengeService;
import com.hope.trading.trading_core.challenge.domain.ChallengeDefinition;
import com.hope.trading.trading_core.challenge.domain.ChallengeDefinitionKey;
import com.hope.trading.trading_core.challenge.domain.ChallengeInstance;
import com.hope.trading.trading_core.challenge.domain.ChallengePhaseDefinition;
import com.hope.trading.trading_core.challenge.domain.ChallengeStatus;
import com.hope.trading.trading_core.challenge.domain.DailyLossBasis;
import com.hope.trading.trading_core.model.AccountBalance;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.AccountRiskMonitoringService;
import com.hope.trading.trading_core.risk.application.RiskProfileValidator;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The FTMO definitions of 100,000 USD, from the start of the follow-up to its end. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class Ftmo100kFollowUpTest {
    private static final UUID FREE_TRIAL = UUID.fromString("02880000-0000-4000-8000-000000000001");
    private static final UUID TWO_STEP = UUID.fromString("02880000-0000-4000-8000-000000000002");
    private static final UUID POLICY = UUID.fromString("0a10c7e2-9d1e-4f5a-b6c8-123456789288");
    private static final UUID POLICY_50K = UUID.fromString("0a10c7e2-9d1e-4f5a-b6c8-123456789090");
    private static final Instant NOW = Instant.parse("2026-12-30T13:00:00Z");

    @Autowired private RiskPersistence risk;
    @Autowired private AccountRepository accounts;
    @Autowired private BrokerAccountRepository brokers;
    @Autowired private ChallengeDefinitionRepository definitions;
    @Autowired private ChallengeInstanceRepository instances;
    @Autowired private ExecutedTradingEvidenceReader evidence;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbc;

    private final UUID ownerId = UUID.randomUUID();
    private final UUID accountId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                ownerId, "ftmo-" + ownerId, "x", ownerId + "@test.local", "ROLE_USER");
        BrokerAccount broker = BrokerAccount.create(ownerId, BrokerProvider.KRAKEN, ExecutionMode.LIVE, "live", NOW);
        broker.markSynchronized(NOW.minusSeconds(36 * 60));
        brokers.saveAndFlush(broker);
        jdbc.update("insert into accounts(account_id,name,base_currency,peak_equity,equity,starting_balance,user_id,"
                        + "broker_account_id) values(?,?,?,?,?,?,?,?)", accountId, "ftmo", "USD", 100000, 100000,
                100000, ownerId, broker.id());
        jdbc.update("insert into account_risk_configuration(account_id,broker_account_id,risk_time_zone,"
                        + "reporting_currency,portfolio_id,risk_day_reset_time) values(?,?,?,?,?,?)",
                accountId, broker.id(), "Europe/Paris", "USD", accountId, "00:00");
    }

    @Test
    void theCatalogueHoldsTheRulesReadOnTheOfficialPages() {
        ChallengeDefinition trial = definition(FREE_TRIAL);
        assertThat(trial.durationDays()).isEqualTo(14);
        assertThat(trial.dailyLossBasis()).isEqualTo(DailyLossBasis.INITIAL_CAPITAL);
        assertThat(trial.startingCapital()).isEqualByComparingTo("100000");
        assertThat(trial.effectivePhases()).singleElement().satisfies(phase -> {
            assertThat(phase.profitTargetRatio()).isEqualByComparingTo("0.05");
            assertThat(phase.minimumTradingDays()).isEqualTo(2);
        });
        ChallengeDefinition paid = definition(TWO_STEP);
        assertThat(paid.durationDays()).isNull();
        assertThat(paid.effectivePhases()).extracting(ChallengePhaseDefinition::minimumTradingDays)
                .containsExactly(4, 4);
        assertThat(risk.profile(POLICY, "1.0.0").orElseThrow().rules())
                .extracting(rule -> rule.ruleId() + " " + rule.maximumRatio().stripTrailingZeros().toPlainString()
                        + " " + rule.breachBoundary())
                .containsExactlyInAnyOrder("MAX_POSITION_RISK 0.01 INCLUSIVE", "MAX_EXPOSURE 2 INCLUSIVE",
                        "DAILY_DRAWDOWN 0.05 STRICT", "MAX_TOTAL_DRAWDOWN 0.1 STRICT");
    }

    @Test
    void startsWithTheProviderDateThenEndsAfterFourteenDaysAndLetsAnotherOneStart() {
        assign(POLICY_50K);
        ChallengeInstance started = start(NOW, LocalDate.of(2026, 12, 29));
        entityManager.flush();
        entityManager.clear();

        ChallengeInstance saved = instances.findById(started.id()).orElseThrow();
        assertThat(saved.evaluationStartsAt()).isEqualTo(Instant.parse("2026-12-28T23:00:00Z"));
        assertThat(saved.endsOn()).isEqualTo(LocalDate.of(2027, 1, 12));
        assertThat(ends(Instant.parse("2027-01-12T22:59:59Z")).endWhenPeriodIsOver(saved.id())).isFalse();
        assertThat(ends(Instant.parse("2027-01-12T23:00:00Z")).endWhenPeriodIsOver(saved.id())).isTrue();
        entityManager.flush();
        assertThat(saved.status()).isEqualTo(ChallengeStatus.ENDED);
        assertThat(start(Instant.parse("2027-01-13T10:00:00Z"), LocalDate.of(2027, 1, 13)).status())
                .isEqualTo(ChallengeStatus.ACTIVE);
        entityManager.flush();
    }

    @Test
    void theTraderEndsTheFollowUpWithAReason() {
        ChallengeInstance started = start(NOW, LocalDate.of(2026, 12, 29));

        ends(NOW.plusSeconds(60)).end(ownerId, accountId, "Mauvaise date");
        entityManager.flush();
        entityManager.clear();

        ChallengeInstance ended = instances.findById(started.id()).orElseThrow();
        assertThat(ended.status()).isEqualTo(ChallengeStatus.ENDED);
        assertThat(ended.terminalReason()).isEqualTo("Mauvaise date");
        assertThat(ended.endedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(instances.countByAccountIdAndStatus(accountId, ChallengeStatus.ACTIVE)).isZero();
    }

    @Test
    void aStricterAccountPolicyStaysReadyDuringTheChallenge() {
        assign(POLICY_50K);
        start(NOW, LocalDate.of(2026, 12, 29));
        entityManager.flush();
        ChallengeReadinessService readiness = new ChallengeReadinessService(accounts, instances, definitions,
                brokers, risk);

        // The policy is accepted: only the connection of this test account is missing.
        assertThat(readiness.resolve(ownerId, accountId).status()).isEqualTo("BROKER_NOT_READY");

        jdbc.update("update risk_profile_rule set maximum_ratio = 0.06 where profile_id = ? "
                + "and rule_id = 'DAILY_DRAWDOWN'", POLICY_50K);
        entityManager.clear();
        assertThat(readiness.resolve(ownerId, accountId).status()).isEqualTo("RISK_POLICY_MISMATCH");
    }

    @Test
    void refusesAMissingAFutureAndAFinishedPeriod() {
        assertRefused("CHALLENGE_START_DATE_REQUIRED", null);
        // 00:30 on the 31st in Paris, still the 30th in UTC.
        Instant afterMidnight = Instant.parse("2026-12-30T23:30:00Z");
        assertThatThrownBy(() -> start(afterMidnight, LocalDate.of(2027, 1, 1)))
                .isInstanceOfSatisfying(ChallengeValidationException.class,
                        refusal -> assertThat(refusal.code()).isEqualTo("CHALLENGE_START_DATE_INVALID"));
        assertRefused("CHALLENGE_START_DATE_INVALID", LocalDate.of(2026, 12, 31));
        assertRefused("CHALLENGE_PERIOD_OVER", LocalDate.of(2026, 12, 15));
        assertThat(start(afterMidnight, LocalDate.of(2026, 12, 31)).status()).isEqualTo(ChallengeStatus.ACTIVE);
    }

    @Test
    void refusesAPolicyLessStrictThanTheChallenge() {
        UUID loose = UUID.randomUUID();
        jdbc.update("insert into risk_profile select ?, semantic_version, 'LOOSE', policy_version, authority, "
                + "created_at, provenance from risk_profile where id = ?", loose, POLICY);
        jdbc.update("insert into risk_profile_rule(profile_id, profile_semantic_version, rule_id, rule_version, "
                + "category, severity, priority, maximum_ratio, provenance, breach_boundary) "
                + "select ?, profile_semantic_version, rule_id, rule_version, category, severity, priority, "
                + "case when rule_id = 'DAILY_DRAWDOWN' then 0.06 else maximum_ratio end, provenance, breach_boundary "
                + "from risk_profile_rule where profile_id = ?", loose, POLICY);
        assign(loose);

        assertRefused("CHALLENGE_POLICY_LESS_STRICT", LocalDate.of(2026, 12, 29));
    }

    @Test
    void showsTheFactsToCompareWithTheProviderAndNoInventedMargin() {
        start(NOW, LocalDate.of(2026, 12, 29));
        entityManager.flush();
        jdbc.update("insert into trades(trade_id,symbol,type,entry_price,quantity,trade_status,opened_at,"
                        + "broker_position_reference,account_id) values(?,?,?,?,?,?,?,?,?)", UUID.randomUUID(), "EURUSD",
                "BUY", 1, 1, "OPEN", java.sql.Timestamp.from(NOW.minusSeconds(3600)), "p1", accountId);

        var progress = progress(NOW);

        assertThat(progress.targetValue()).isEqualByComparingTo("105000");
        assertThat(progress.dailyLossRemaining()).isNull();
        var followUp = progress.followUp();
        assertThat(followUp.dailyEquityFloor()).isNull();
        assertThat(followUp.tradingDays()).isEqualTo(1);
        assertThat(followUp.minimumTradingDays()).isEqualTo(2);
        assertThat(followUp.daysRemaining()).isEqualTo(13);
        assertThat(followUp.brokerAccount()).isTrue();
        assertThat(followUp.accountReadAt()).isEqualTo(NOW.minusSeconds(36 * 60));
        assertThat(followUp.accountReadingOld()).isTrue();
    }

    @Test
    void showsTheMarginsAndTheEquityLevelsAfterAnAccountReading() {
        ChallengeInstance challenge = start(NOW, LocalDate.of(2026, 12, 29));
        var account = accounts.findById(accountId).orElseThrow();
        account.addBalance(AccountBalance.builder().asset("USD").amount(new BigDecimal("102000")).build());
        RiskFactsProvider facts = mock(RiskFactsProvider.class);
        when(facts.load(any(), any(), any(), any(), any(), any())).thenReturn(new RiskFactsProvider.Snapshot(
                account.getBrokerAccountId(), 1, NOW, true, List.of(), Map.of("USD", new BigDecimal("102000")),
                new RiskFactsProvider.Account("USD", new BigDecimal("102000"), new BigDecimal("98000"), null, null),
                List.of(), List.of(), List.of(), "facts", RiskFactsProvider.DealAvailability.AVAILABLE_EMPTY));
        new AccountRiskMonitoringService(accounts, brokers, facts, risk, new RiskProfileValidator(),
                Clock.fixed(NOW, ZoneOffset.UTC)).evaluate(challenge, account, NOW);
        entityManager.flush();

        var progress = progress(NOW.plusSeconds(60));
        assertThat(progress.currentValue()).isEqualByComparingTo("102000");
        assertThat(progress.dailyLossRemaining()).isEqualByComparingTo("1000");
        assertThat(progress.totalDrawdownRemaining()).isEqualByComparingTo("8000");
        assertThat(progress.evaluatedAt()).isEqualTo(NOW);
        assertThat(progress.followUp().dailyEquityFloor()).isEqualByComparingTo("97000");
        assertThat(progress.followUp().totalEquityFloor()).isEqualByComparingTo("90000");
        Instant midnight = Instant.parse("2026-12-29T23:00:00Z");
        assertThat(risk.monitoredDayStartBalance(accountId, challenge.id(), midnight)).hasValueSatisfying(
                balance -> assertThat(balance).isEqualByComparingTo("102000"));
        assertThat(risk.monitoredDayStartBalance(accountId, challenge.id(), NOW.plusSeconds(1))).isEmpty();

        // The day changes in Paris: the daily limit of the day before is not shown any more.
        var nextDay = progress(Instant.parse("2026-12-30T23:05:00Z"));
        assertThat(nextDay.dailyLossRemaining()).isNull();
        assertThat(nextDay.dailyLossHeadroom().reason()).isEqualTo("RISK_DAY_NOT_EVALUATED");
        assertThat(nextDay.followUp().dailyEquityFloor()).isNull();
        assertThat(nextDay.followUp().totalEquityFloor()).isEqualByComparingTo("90000");
    }

    @Test
    void showsTheMarginsWithAnOpenPositionAndSaysThatTheEquityIsEstimated() {
        ChallengeInstance challenge = start(NOW.minusSeconds(37 * 60), LocalDate.of(2026, 12, 29));
        var account = accounts.findById(accountId).orElseThrow();
        // The reading of 36 minutes ago, evaluated just after it.
        Instant evaluatedAt = NOW.minusSeconds(36 * 60 - 5);
        BigDecimal estimate = new BigDecimal("99550.25");
        RiskFactsProvider facts = mock(RiskFactsProvider.class);
        when(facts.load(any(), any(), any(), any(), any(), any())).thenReturn(new RiskFactsProvider.Snapshot(
                account.getBrokerAccountId(), 1, evaluatedAt, true, List.of(), Map.of("USD", new BigDecimal("100000")),
                new RiskFactsProvider.Account("USD", new BigDecimal("100000"), estimate, null, null,
                        new RiskFactsProvider.EquityFact(estimate, "USD", com.hope.trading.trading_core.risk.application
                                .port.RiskFactRequirements.EquityProvenance.BROKER_ESTIMATED, "AVAILABLE", evaluatedAt,
                                evaluatedAt, true, true, true, "test", "test", List.of())),
                List.of(), List.of(), List.of(), "facts", RiskFactsProvider.DealAvailability.AVAILABLE_EMPTY));
        var evaluation = new AccountRiskMonitoringService(accounts, brokers, facts, risk, new RiskProfileValidator(),
                Clock.fixed(evaluatedAt, ZoneOffset.UTC)).evaluate(challenge, account, evaluatedAt);
        entityManager.flush();
        entityManager.clear();

        assertThat(evaluation.equityEstimated()).isTrue();
        var progress = progress(NOW);
        assertThat(progress.dailyLossRemaining()).isEqualByComparingTo("4550.25");
        assertThat(progress.followUp().estimatedEquity()).isEqualByComparingTo("99550.25");
        assertThat(progress.followUp().marginsOutdated()).isFalse();

        // The account is read again, but no new evaluation follows.
        BrokerAccount broker = brokers.findById(account.getBrokerAccountId()).orElseThrow();
        broker.markSynchronized(NOW);
        brokers.saveAndFlush(broker);
        assertThat(progress(NOW.plusSeconds(60)).followUp().marginsOutdated()).isFalse();
        assertThat(progress(NOW.plusSeconds(180)).followUp().marginsOutdated()).isTrue();
    }

    private ChallengeProgress progress(Instant now) {
        return new ChallengeProgressService(accounts, instances, definitions, risk,
                Clock.fixed(now, ZoneOffset.UTC), brokers, evidence).get(accountId, ownerId);
    }

    private void assertRefused(String code, LocalDate day) {
        assertThatThrownBy(() -> start(NOW, day)).isInstanceOfSatisfying(ChallengeValidationException.class,
                refusal -> assertThat(refusal.code()).isEqualTo(code));
    }

    private ChallengeDefinition definition(UUID id) {
        return definitions.findById(new ChallengeDefinitionKey(id, "1.0.0")).orElseThrow();
    }

    private void assign(UUID policyId) {
        jdbc.update("insert into account_risk_profile_assignment(account_id,profile_id,profile_semantic_version,"
                + "assigned_at,provenance) values(?,?,?,?,?)", accountId, policyId, "1.0.0",
                java.sql.Timestamp.from(NOW), "test");
        entityManager.clear();
    }

    private ChallengeInstance start(Instant now, LocalDate day) {
        return new StartChallengeService(accounts, definitions, instances, risk, Clock.fixed(now, ZoneOffset.UTC))
                .start(new StartChallengeCommand(ownerId, accountId, FREE_TRIAL, "1.0.0", day));
    }

    private EndChallengeService ends(Instant now) {
        return new EndChallengeService(accounts, instances, Clock.fixed(now, ZoneOffset.UTC));
    }
}
