package com.hope.trading.trading_core.risk.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.hope.trading.trading_core.brokeraccount.api.CreateBrokerAccountRequest;
import com.hope.trading.trading_core.brokeraccount.api.RiskProfileReference;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerProvider;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.helper.Role;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.repository.UserRepository;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels.Response;
import com.hope.trading.trading_core.risk.application.RiskProfileCatalogService;
import com.hope.trading.trading_core.risk.application.RiskProfileValidator;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@Transactional
class RiskPersistenceTest {
    private static final UUID PAPER_STANDARD_ID =
            UUID.fromString("0a10c7e2-9d1e-4f5a-b6c8-123456789043");

    @Autowired RiskPersistence persistence;
    @Autowired JdbcTemplate jdbc;
    @Autowired BrokerAccountService brokerAccountService;
    @Autowired UserRepository users;
    @Autowired RiskProfileCatalogService catalog;
    @Autowired RiskProfileValidator validator;

    @Test
    void databaseIssuesIncreasingComponentVersions() {
        UUID evaluation = UUID.randomUUID();

        long account = persistence.component(evaluation, "ACCOUNT", "broker:7", Instant.now(), "{}");
        long portfolio = persistence.component(evaluation, "PORTFOLIO", "broker:7", Instant.now(), "{}");
        long market = persistence.component(evaluation, "MARKET", "market:9", Instant.now(), "{}");
        long rules = persistence.component(evaluation, "RULE_SET", "profile:1.0.0", Instant.now(), "{}");

        assertThat(account).isPositive();
        assertThat(portfolio).isGreaterThan(account);
        assertThat(market).isGreaterThan(portfolio);
        assertThat(rules).isGreaterThan(market);
    }

    @Test
    void accountMonitoringEvaluationCanBeReadWithoutTradePlanResponse() {
        UUID user = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID evaluation = UUID.randomUUID();
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                user, "monitoring-user", "x", "monitoring@test.local", "ROLE_USER");
        jdbc.update("insert into accounts(account_id,name,base_currency,peak_equity,equity,user_id) values(?,?,?,?,?,?)",
                account, "monitoring", "USD", 10000, 10000, user);

        persistence.accountMonitoringEvaluation(evaluation, user, "monitoring-key", account,
                Instant.now(), "COMPLETED", "APPROVED", null, java.util.Map.of("result", "official"));
        persistence.accountMonitoringEvaluation(UUID.randomUUID(), user, "monitoring-key", account,
                Instant.now(), "COMPLETED", "BREACHED", null, java.util.Map.of("result", "replay"));
        persistence.accountMonitoringEvaluation(UUID.randomUUID(), user, "challenge:challenge-1:account:0:evaluation:2",
                account, Instant.now(), "COMPLETED", "APPROVED", null, java.util.Map.of("result", "fresh"));

        RiskPersistence.StoredEvaluation stored = persistence.evaluationById(evaluation).orElseThrow();

        assertThat(stored.evaluationMode()).isEqualTo("ACCOUNT_MONITORING");
        assertThat(stored.tradePlanId()).isNull();
        assertThat(stored.tradePlanVersion()).isNull();
        assertThat(stored.response()).isNull();
        assertThat(persistence.evaluation(user, "monitoring-key")).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from risk_evaluation where actor_id=? and idempotency_key=?",
                Integer.class, user, "monitoring-key")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from risk_evaluation where actor_id=? and idempotency_key like ?",
                Integer.class, user, "challenge:challenge-1:account:%:evaluation:%")).isEqualTo(1);
    }

    @Test
    void latestEvaluationIsTheLastOfficialOneOfThatOwnerAndPlanVersion() {
        UUID user = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID plan = UUID.randomUUID();
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                user, "latest-risk", "x", "latest-risk@test.local", "ROLE_USER");
        jdbc.update("insert into accounts(account_id,name,base_currency,peak_equity,equity,user_id) values(?,?,?,?,?,?)",
                account, "latest", "USD", 0, 0, user);
        Instant first = Instant.parse("2026-12-28T12:00:00Z");
        evaluated(user, account, plan, 2, first, "PRE_TRADE");
        UUID last = evaluated(user, account, plan, 2, first.plusSeconds(60), "PRE_TRADE");
        evaluated(user, account, plan, 2, first.plusSeconds(120), "PREFLIGHT");
        evaluated(user, account, plan, 3, first.plusSeconds(180), "PRE_TRADE");

        assertThat(persistence.latestEvaluation(user, plan, 2)).get()
                .extracting(stored -> stored.response().evaluationId()).isEqualTo(last);
        assertThat(persistence.latestEvaluation(user, plan, 1)).isEmpty();
        assertThat(persistence.latestEvaluation(UUID.randomUUID(), plan, 2)).isEmpty();
    }

    @Test
    void linkedApprovalIsTheDeliveredOneEvenWhenANewerApprovalIsWaiting() {
        UUID user = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID plan = UUID.randomUUID();
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                user, "linked-risk", "x", "linked-risk@test.local", "ROLE_USER");
        jdbc.update("insert into accounts(account_id,name,base_currency,peak_equity,equity,user_id) values(?,?,?,?,?,?)",
                account, "linked", "USD", 0, 0, user);
        Instant first = Instant.parse("2026-12-29T20:00:00Z");
        evaluated(user, account, plan, 2, first, "PRE_TRADE");
        assertThat(persistence.linkedApproval(user, plan, 2)).isEmpty();

        UUID waiting = evaluated(user, account, plan, 2, first.plusSeconds(60), "PRE_TRADE");
        persistence.acknowledgment(waiting, plan, 2, "APPROVED", first, first);
        UUID linked = evaluated(user, account, plan, 2, first.plusSeconds(120), "PRE_TRADE");
        persistence.acknowledgment(linked, plan, 2, "APPROVED", first, first);
        assertThat(persistence.linkedApproval(user, plan, 2)).get()
                .extracting(RiskPersistence.StoredEvaluation::id).isEqualTo(waiting);

        jdbc.update("update risk_acknowledgment_outbox set status='DELIVERED' where evaluation_id=?", linked);
        assertThat(persistence.linkedApproval(user, plan, 2)).get()
                .extracting(RiskPersistence.StoredEvaluation::id).isEqualTo(linked);
        assertThat(persistence.linkedApproval(UUID.randomUUID(), plan, 2)).isEmpty();
        assertThat(persistence.linkedApproval(user, plan, 3)).isEmpty();
    }

    private UUID evaluated(UUID user, UUID account, UUID plan, long version, Instant at, String mode) {
        UUID id = UUID.randomUUID();
        persistence.evaluation(id, user, id.toString(), plan, version, account, at, "COMPLETED", "APPROVED", null,
                java.util.Map.of(), new Response(id, plan, version, account, "COMPLETED", "APPROVED", true,
                        List.of(), List.of(), java.util.Map.of(), at, null), mode);
        return id;
    }

    @Test
    void flywayProvisionsPaperStandardProfileWithoutAssignmentOrAccount() {
        RiskPersistence.Profile profile = persistence.profile(PAPER_STANDARD_ID, "1.0.0").orElseThrow();

        validator.validate(profile, false);
        assertThat(profile.policyId()).isEqualTo("TRADING_OS_STANDARD_RISK");
        assertThat(profile.policyVersion()).isEqualTo("1.0.0");
        assertThat(profile.authority()).isEqualTo("PLATFORM");
        assertThat(profile.provenance()).isEqualTo(
                "Trading OS PAPER Standard Risk Policy v1, human-approved product policy, 2026-09-15");
        assertThat(profile.rules()).extracting(RiskPersistence.ProfileRule::ruleId)
                .containsExactlyInAnyOrder("MAX_POSITION_RISK", "MAX_EXPOSURE", "DAILY_DRAWDOWN");
        assertThat(profile.rules()).filteredOn(rule -> "MAX_POSITION_RISK".equals(rule.ruleId()))
                .singleElement().extracting(RiskPersistence.ProfileRule::maximumRatio)
                .isEqualTo(new BigDecimal("0.010000000000"));
        assertThat(profile.rules()).filteredOn(rule -> "MAX_EXPOSURE".equals(rule.ruleId()))
                .singleElement().extracting(RiskPersistence.ProfileRule::maximumRatio)
                .isEqualTo(new BigDecimal("0.030000000000"));
        assertThat(profile.rules()).filteredOn(rule -> "DAILY_DRAWDOWN".equals(rule.ruleId()))
                .singleElement().extracting(RiskPersistence.ProfileRule::maximumRatio)
                .isEqualTo(new BigDecimal("0.030000000000"));
        assertThat(catalog.eligibleProfiles()).anySatisfy(entry -> {
            assertThat(entry.profileId()).isEqualTo(PAPER_STANDARD_ID);
            assertThat(entry.semanticVersion()).isEqualTo("1.0.0");
        });
        assertThat(jdbc.queryForObject("select count(*) from account_risk_profile_assignment where profile_id=?",
                Integer.class, PAPER_STANDARD_ID)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from accounts", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from broker_account", Integer.class)).isZero();
    }

    @Test
    void loadsExactAssignedSemanticProfileWithPolicyRuleAndAssignmentProvenance() {
        UUID user = UUID.randomUUID(); UUID account = UUID.randomUUID(); UUID profile = UUID.randomUUID();
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                user, "risk-profile", "x", "risk-profile@test.local", "ROLE_USER");
        jdbc.update("insert into accounts(account_id,name,base_currency,peak_equity,equity,user_id) values(?,?,?,?,?,?)",
                account, "main", "USD", 0, 0, user);
        insertRiskConfiguration(account);
        jdbc.update("insert into risk_profile(id,semantic_version,policy_id,policy_version,authority,created_at,provenance) values(?,?,?,?,?,?,?)",
                profile, "2.1.0", "policy", "7.0.0", "PLATFORM", Instant.now(), "policy-source");
        for (String rule : new String[]{"MAX_POSITION_RISK", "MAX_EXPOSURE", "DAILY_DRAWDOWN"}) {
            jdbc.update("insert into risk_profile_rule(profile_id,profile_semantic_version,rule_id,rule_version,category,severity,priority,maximum_ratio,provenance) values(?,?,?,?,?,?,?,?,?)",
                    profile, "2.1.0", rule, "3.0.0", "ACCOUNT", "BLOCKING", 10, ".05", "rule-source:" + rule);
        }
        jdbc.update("update risk_profile_rule set breach_boundary='STRICT' where profile_id=? and "
                        + "profile_semantic_version=? and rule_id='DAILY_DRAWDOWN'", profile, "2.1.0");
        jdbc.update("insert into account_risk_profile_assignment(account_id,profile_id,profile_semantic_version,assigned_at,provenance) values(?,?,?,?,?)",
                account, profile, "2.1.0", Instant.now(), "assignment-source");

        RiskPersistence.Profile loaded = persistence.assignedProfile(account).orElseThrow();

        assertThat(loaded.semanticVersion()).isEqualTo("2.1.0");
        assertThat(loaded.policyVersion()).isEqualTo("7.0.0");
        assertThat(loaded.provenance()).isEqualTo("policy-source");
        assertThat(loaded.assignmentProvenance()).isEqualTo("assignment-source");
        assertThat(loaded.rules()).hasSize(3).allMatch(rule -> rule.provenance().startsWith("rule-source:"));
        assertThat(loaded.rules()).filteredOn(rule -> "DAILY_DRAWDOWN".equals(rule.ruleId()))
                .singleElement().extracting(RiskPersistence.ProfileRule::breachBoundary)
                .isEqualTo("STRICT");
    }

    @Test
    void paperProvisioningPersistsCanonicalIdentityConfigurationAndExactProfile() {
        UUID profileId = UUID.randomUUID();
        User user = users.save(User.builder().username("paper-provisioning")
                .password("x").email("paper-provisioning@test.local").role(Role.ROLE_USER).build());
        UUID userId = user.getUserId();
        jdbc.update("insert into risk_profile(id,semantic_version,policy_id,policy_version,authority,created_at,provenance) values(?,?,?,?,?,?,?)",
                profileId, "2.1.0", "policy", "7.0.0", "PLATFORM", Instant.now(), "policy-source");
        insertRule(profileId, "2.1.0", "MAX_POSITION_RISK", "POSITION");
        insertRule(profileId, "2.1.0", "MAX_EXPOSURE", "PORTFOLIO");
        insertRule(profileId, "2.1.0", "DAILY_DRAWDOWN", "ACCOUNT");

        var response = brokerAccountService.create(userId, new CreateBrokerAccountRequest(
                BrokerProvider.KRAKEN, "paper", ExecutionMode.PAPER, new BigDecimal("10000"),
                new RiskProfileReference(profileId, "2.1.0")));

        UUID brokerAccountId = response.id();
        UUID accountId = jdbc.queryForObject("select account_id from accounts where broker_account_id=?",
                UUID.class, brokerAccountId);
        assertThat(jdbc.queryForObject("select count(*) from accounts where broker_account_id=?",
                Integer.class, brokerAccountId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select broker_account_id from account_risk_configuration where account_id=?",
                UUID.class, accountId)).isEqualTo(brokerAccountId);
        assertThat(jdbc.queryForObject("select profile_id from account_risk_profile_assignment where account_id=?",
                UUID.class, accountId)).isEqualTo(profileId);
        assertThat(jdbc.queryForObject("select profile_semantic_version from account_risk_profile_assignment where account_id=?",
                String.class, accountId)).isEqualTo("2.1.0");
    }

    private void insertRule(UUID profileId, String version, String ruleId, String category) {
        jdbc.update("insert into risk_profile_rule(profile_id,profile_semantic_version,rule_id,rule_version,category,severity,priority,maximum_ratio,provenance) values(?,?,?,?,?,?,?,?,?)",
                profileId, version, ruleId, "3.0.0", category, "BLOCKING", 10, ".05", "rule-source:" + ruleId);
    }

    @Test
    void baselineIsFirstWriterImmutableAndReturnsStoredAmountAndProvenance() {
        UUID user = UUID.randomUUID(); UUID account = UUID.randomUUID();
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                user, "baseline-user", "x", "baseline@test.local", "ROLE_USER");
        jdbc.update("insert into accounts(account_id,name,base_currency,peak_equity,equity,user_id) values(?,?,?,?,?,?)",
                account, "main", "USD", 0, 0, user);
        insertRiskConfiguration(account);
        LocalDate day = LocalDate.parse("2026-08-01");
        Instant startsAt = Instant.parse("2026-08-01T00:00:00Z");
        Instant endsAt = Instant.parse("2026-08-02T00:00:00Z");

        RiskPersistence.Baseline first = persistence.baseline(account, day, startsAt, endsAt,
                "USD", new BigDecimal("10000"), "first-provenance");
        RiskPersistence.Baseline second = persistence.baseline(account, day, startsAt, endsAt,
                "USD", new BigDecimal("99999"), "second-provenance");

        assertThat(second.version()).isEqualTo(first.version());
        assertThat(second.amount()).isEqualByComparingTo("10000");
        assertThat(second.payload()).isEqualTo("first-provenance");
        assertThat(jdbc.queryForObject("select count(*) from risk_day_baseline where account_id=? and risk_day=?",
                Integer.class, account, day)).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentBaselineCreationReturnsTheFirstStoredBaseline() throws Exception {
        UUID user = UUID.randomUUID(); UUID account = UUID.randomUUID();
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                user, "concurrent-baseline-user", "x", "concurrent-baseline@test.local", "ROLE_USER");
        jdbc.update("insert into accounts(account_id,name,base_currency,peak_equity,equity,user_id) values(?,?,?,?,?,?)",
                account, "main", "USD", 0, 0, user);
        insertRiskConfiguration(account);
        LocalDate day = LocalDate.parse("2026-08-02");
        Instant startsAt = Instant.parse("2026-08-02T00:00:00Z");
        Instant endsAt = Instant.parse("2026-08-03T00:00:00Z");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<RiskPersistence.Baseline>> futures = new ArrayList<>();
            futures.add(executor.submit(() -> baselineAfter(start, ready, account, day, startsAt, endsAt,
                    new BigDecimal("10000"), "first")));
            futures.add(executor.submit(() -> baselineAfter(start, ready, account, day, startsAt, endsAt,
                    new BigDecimal("99999"), "second")));
            ready.await();
            start.countDown();

            RiskPersistence.Baseline first = futures.get(0).get();
            RiskPersistence.Baseline second = futures.get(1).get();
            assertThat(first.version()).isEqualTo(second.version());
            assertThat(first.amount()).isEqualByComparingTo(second.amount());
            assertThat(List.of("first", "second")).contains(first.payload());
            assertThat(List.of("first", "second")).contains(second.payload());
            assertThat(jdbc.queryForObject("select count(*) from risk_day_baseline where account_id=? and risk_day=?",
                    Integer.class, account, day)).isEqualTo(1);
        } finally {
            executor.shutdownNow();
            jdbc.update("delete from risk_day_baseline where account_id=?", account);
            jdbc.update("delete from account_risk_configuration where account_id=?", account);
            jdbc.update("delete from accounts where account_id=?", account);
            jdbc.update("delete from users where user_id=?", user);
        }
    }

    private RiskPersistence.Baseline baselineAfter(CountDownLatch start, CountDownLatch ready, UUID account,
                                                     LocalDate day, Instant startsAt, Instant endsAt,
                                                     BigDecimal amount, String payload) throws Exception {
        ready.countDown();
        start.await();
        return persistence.baseline(account, day, startsAt, endsAt, "USD", amount, payload);
    }

    private void insertRiskConfiguration(UUID account) {
        jdbc.update("insert into account_risk_configuration(account_id,broker_account_id,risk_time_zone,"
                        + "risk_day_reset_time,reporting_currency,portfolio_id) values(?,?,?,?,?,?)",
                account, UUID.randomUUID(), "UTC", "00:00", "USD", UUID.randomUUID());
    }

    @Test
    void challengeMigrationAllowsEquityAndSettlementRequirement() {
        UUID definition = UUID.randomUUID();
        Instant now = Instant.parse("2026-10-12T10:00:00Z");
        jdbc.update("insert into challenge_definition(id,definition_version,provider,product,plan_code,"
                        + "capital_currency,starting_capital,profit_target_ratio,progression_value_source,"
                        + "required_settlement_model,risk_policy_id,risk_policy_version,source_url,retrieved_at,"
                        + "effective_from,provenance,created_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                definition, "1.0.0", "TEST", "PROP", "EQUITY", "USD", 10000, .10, "EQUITY", "CASH",
                PAPER_STANDARD_ID, "1.0.0", "https://example.test", now, now, "test", now);

        assertThat(jdbc.queryForObject("select progression_value_source from challenge_definition where id=?",
                String.class, definition)).isEqualTo("EQUITY");
        assertThat(jdbc.queryForObject("select required_settlement_model from challenge_definition where id=?",
                String.class, definition)).isEqualTo("CASH");
    }
}
