package com.hope.trading.trading_core.challenge.application;

import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerProvider;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.challenge.domain.ChallengeDefinition;
import com.hope.trading.trading_core.challenge.domain.ChallengeInstance;
import com.hope.trading.trading_core.challenge.domain.ChallengeStatus;
import com.hope.trading.trading_core.challenge.domain.ProgressionValueSource;
import com.hope.trading.trading_core.model.AccountBalance;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.AccountRiskMonitoringService;
import com.hope.trading.trading_core.risk.application.RiskProfileValidator;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.shared.domain.model.SettlementModel;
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
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** What the checks of a PAPER challenge, one every five seconds, leave in the database (ADR-112). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class PaperChallengeRecordingTest {
    private static final Instant START = Instant.parse("2026-10-14T10:00:00Z");
    private static final UUID POLICY = UUID.fromString("0a10c7e2-9d1e-4f5a-b6c8-123456789043");

    @Autowired private RiskPersistence risk;
    @Autowired private AccountRepository accounts;
    @Autowired private BrokerAccountRepository brokers;
    @Autowired private ChallengeDefinitionRepository definitions;
    @Autowired private ChallengeInstanceRepository instances;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbc;

    private final UUID ownerId = UUID.randomUUID();
    private final UUID accountId = UUID.randomUUID();
    private final RiskFactsProvider facts = mock(RiskFactsProvider.class);
    private Instant now = START;
    private String balance = "10000";
    private String equity = "10000";
    private UUID challengeId;

    @BeforeEach
    void setUp() {
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                ownerId, "paper-" + ownerId, "x", ownerId + "@test.local", "ROLE_USER");
        BrokerAccount broker = brokers.saveAndFlush(BrokerAccount.create(ownerId, BrokerProvider.KRAKEN,
                ExecutionMode.PAPER, "paper", START));
        jdbc.update("insert into accounts(account_id,name,base_currency,peak_equity,equity,starting_balance,user_id,"
                        + "broker_account_id) values(?,?,?,?,?,?,?,?)", accountId, "paper", "USD", 10000, 10000,
                10000, ownerId, broker.id());
        jdbc.update("insert into account_risk_configuration(account_id,broker_account_id,risk_time_zone,"
                        + "reporting_currency,portfolio_id,risk_day_reset_time) values(?,?,?,?,?,?)",
                accountId, broker.id(), "UTC", "USD", accountId, "00:00");
        ChallengeDefinition definition = definitions.saveAndFlush(ChallengeDefinition.create(UUID.randomUUID(),
                "1.0.0", "TEST", "PAPER", "PLAN", "USD", new BigDecimal("10000"), new BigDecimal("0.10"),
                ProgressionValueSource.BALANCE, SettlementModel.INVENTORY, POLICY, "1.0.0", "https://example.test",
                START, START, "test", START));
        challengeId = instances.saveAndFlush(ChallengeInstance.start(UUID.randomUUID(), accountId, definition,
                definition.startingCapital(), START)).id();
        when(facts.load(any(), any(), any(), any(), any())).thenAnswer(call -> new RiskFactsProvider.Snapshot(
                broker.id(), 1, now, true, List.of(), Map.of("USD", new BigDecimal(balance)),
                new RiskFactsProvider.Account("USD", new BigDecimal(balance), new BigDecimal(equity),
                        BigDecimal.ZERO, new BigDecimal("10000")),
                List.of(), List.of(), List.of(), "facts"));
    }

    @Test
    void anIdleHourOfChecksKeepsTwoEvaluationsAndTheirContext() {
        for (int check = 0; check <= 720; check++) {
            now = START.plusSeconds(5L * check);
            assertThat(check()).isEqualTo(ChallengeStatus.ACTIVE);
        }

        assertRecorded(2);
        assertThat(jdbc.queryForObject("select count(*) from challenge_monitoring_state where challenge_id=?",
                Integer.class, challengeId)).isEqualTo(1);
        assertThat(progress().evaluatedAt()).isEqualTo(now);
    }

    @Test
    void aChallengeNotCheckedSinceTheInstallationShowsItsLastRecordedEvaluation() {
        check();
        jdbc.update("delete from challenge_monitoring_state where challenge_id=?", challengeId);
        entityManager.clear();

        assertThat(progress().evaluatedAt()).isEqualTo(START);
        assertThat(progress().dailyLossRemaining()).isNotNull();
    }

    @Test
    void theEquityMovesOnThePageWithoutAddingAnEvaluation() {
        check();
        BigDecimal before = progress().totalDrawdownRemaining() == null
                ? progress().dailyLossRemaining() : progress().totalDrawdownRemaining();
        assertThat(before).isNotNull();

        later(5);
        equity = "9990";
        check();

        assertRecorded(1);
        assertThat(progress().dailyLossRemaining()).isLessThan(before);
        assertThat(progress().evaluatedAt()).isEqualTo(now);
    }

    @Test
    void aClosedTradeAndANewRiskDayAreRecordedAtOnce() {
        check();
        later(5);
        balance = equity = "10050";
        check();
        assertRecorded(2);
        later(5);
        check();
        assertRecorded(2);

        now = Instant.parse("2026-10-14T10:59:59Z");
        check();
        assertRecorded(2);
        now = Instant.parse("2026-10-15T00:00:01Z");
        check();
        assertRecorded(3);
        later(5);
        check();
        assertRecorded(3);
    }

    @Test
    void aBreachKeepsTheEvaluationThatDecidedIt() {
        check();
        later(5);
        equity = "5000";

        assertThat(check()).isEqualTo(ChallengeStatus.BREACHED);

        assertRecorded(2);
        assertTerminalEvaluationIsComplete();
    }

    @Test
    void aTargetReachedWithoutAnyOtherChangeKeepsTheEvaluationThatDecidedIt() {
        balance = equity = "11000";
        check();
        assertRecorded(1);
        later(5);
        var account = accounts.findById(accountId).orElseThrow();
        account.addBalance(AccountBalance.builder().asset("USD").amount(new BigDecimal("11000")).build());

        assertThat(check()).isEqualTo(ChallengeStatus.PASSED);

        assertRecorded(2);
        assertTerminalEvaluationIsComplete();
    }

    private ChallengeStatus check() {
        // Each check reads the database again, as after a restart.
        entityManager.flush();
        entityManager.clear();
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        var monitoring = new AccountRiskMonitoringService(accounts, brokers, facts, risk,
                new RiskProfileValidator(), clock);
        ChallengeStatus status = new ChallengeReevaluationService(accounts, brokers, definitions, instances,
                monitoring, new ChallengeEvaluator(), clock).reevaluate(challengeId);
        entityManager.flush();
        return status;
    }

    private void later(int seconds) {
        now = now.plusSeconds(seconds);
    }

    private ChallengeProgress progress() {
        return new ChallengeProgressService(accounts, instances, definitions, risk,
                Clock.fixed(now, ZoneId.of("UTC"))).get(accountId, ownerId);
    }

    private void assertRecorded(int evaluations) {
        assertThat(count("risk_evaluation where account_id=?", accountId)).isEqualTo(evaluations);
        String recorded = " where evaluation_id in (select id from risk_evaluation where account_id=?)";
        assertThat(count("risk_context_snapshot" + recorded, accountId)).isEqualTo(evaluations);
        assertThat(count("risk_component_snapshot" + recorded, accountId)).isEqualTo(4 * evaluations);
    }

    private void assertTerminalEvaluationIsComplete() {
        UUID terminal = instances.findById(challengeId).orElseThrow().terminalRiskEvaluationId();
        assertThat(risk.evaluationById(terminal).orElseThrow().evaluationMode()).isEqualTo("ACCOUNT_MONITORING");
        assertThat(count("risk_component_snapshot where evaluation_id=?", terminal)).isEqualTo(4);
        assertThat(count("risk_context_snapshot where evaluation_id=?", terminal)).isEqualTo(1);
        // The stored result refers to the stored account component, not to the placeholder of a check.
        Long account = jdbc.queryForObject("select version from risk_component_snapshot where evaluation_id=? "
                + "and component_type='ACCOUNT'", Long.class, terminal);
        assertThat(jdbc.queryForObject("select result_payload from risk_evaluation where id=?", String.class, terminal))
                .contains("ersion\":" + account);
    }

    private int count(String from, UUID id) {
        return jdbc.queryForObject("select count(*) from " + from, Integer.class, id);
    }
}
