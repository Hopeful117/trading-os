package com.hope.trading.trading_core.risk.policychange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.challenge.application.ChallengeInstanceRepository;
import com.hope.trading.trading_core.challenge.domain.ChallengeStatus;
import com.hope.trading.trading_core.helper.Role;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.repository.UserRepository;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels;
import com.hope.trading.trading_core.risk.application.TradePlanRiskEvaluationService;
import com.hope.trading.trading_core.risk.application.port.MarketValuationPort;
import com.hope.trading.trading_core.risk.application.port.RequiredMarginPort;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider;
import com.hope.trading.trading_core.risk.application.port.TradePlanRiskPort;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.risk.infrastructure.client.MarketValuationClient;
import com.hope.trading.trading_core.risk.policychange.AccountRiskPolicyDtos.ChangeRequest;
import com.hope.trading.trading_core.risk.policychange.AccountRiskPolicyDtos.PolicyReference;
import com.hope.trading.trading_core.shared.domain.model.EntryIntent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AccountRiskPolicyIntegrationTest {
    private static final PolicyReference STANDARD = new PolicyReference(
            UUID.fromString("0a10c7e2-9d1e-4f5a-b6c8-123456789043"), "1.0.0");
    private static final PolicyReference CFD = new PolicyReference(
            UUID.fromString("0a10c7e2-9d1e-4f5a-b6c8-123456789264"), "1.0.0");

    @Autowired private AccountRiskPolicyService service;
    @Autowired private TradePlanRiskEvaluationService evaluations;
    @Autowired private AccountRepository accounts;
    @Autowired private BrokerAccountRepository brokerAccounts;
    @Autowired private UserRepository users;
    @Autowired private RiskPersistence riskPersistence;
    @Autowired private JdbcTemplate jdbc;

    @MockitoBean private TradePlanRiskPort tradePlans;
    @MockitoBean private RiskFactsProvider facts;
    @MockitoBean(name = "marketValuationClient") private MarketValuationClient market;
    @MockitoBean private RequiredMarginPort requiredMargins;
    @MockitoBean private ChallengeInstanceRepository challenges;

    private UUID actorId;
    private String username;
    private UUID accountId;
    private UUID brokerAccountId;
    private final Instant now = Instant.now().minusSeconds(30);

    @BeforeEach
    void setUp() {
        username = "policy-" + UUID.randomUUID();
        User user = users.save(User.builder().username(username).password("test")
                .email(username + "@test.local").role(Role.ROLE_USER).build());
        actorId = user.getUserId();
        accountId = createAccount(user, ExecutionMode.LIVE);
        brokerAccountId = accounts.findById(accountId).orElseThrow().getBrokerAccountId();

        when(facts.load(any(), any(), any(), any(), any(), any())).thenReturn(brokerFacts());
        when(market.value(any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> valuation(
                        invocation.getArgument(2), invocation.getArgument(3), invocation.getArgument(1)));
        when(requiredMargins.resolve(any())).thenReturn(Optional.of(
                new RequiredMarginPort.Fact(new BigDecimal("100"), "USD", "test-margin", 1, now)));
    }

    @Test
    void theNextEvaluationUsesTheNewPolicyAndEarlierResultsStay() {
        // Equity is 10,000 and the price is 100: 100 units are 100% of the equity, 210 units are 210%.
        var before = evaluate("100");
        assertThat(before.decision()).isEqualTo("REJECTED");
        assertThat(blockingRules(before)).containsExactly("MAX_EXPOSURE");
        assertThat(before.trace().policyVersions()).containsOnlyKeys("TRADING_OS_STANDARD_RISK");

        service.change(actorId, brokerAccountId, request(STANDARD, CFD));

        var after = evaluate("100");
        assertThat(blockingRules(after)).isEmpty();
        assertThat(after.decision()).startsWith("APPROVED");
        assertThat(after.trace().policyVersions()).containsOnlyKeys("TRADING_OS_CFD_RISK");
        assertThat(after.trace().ruleVersions()).containsKey("MAX_TOTAL_DRAWDOWN");
        assertThat(blockingRules(evaluate("210"))).containsExactly("MAX_EXPOSURE");
        assertThat(stored(before.tradePlanId())).isEqualTo(before);
    }

    @Test
    void theChangeKeepsItsTraceAndTheBrokerAccountFollows() {
        var view = service.change(actorId, brokerAccountId, request(STANDARD, CFD));

        assertThat(view.current().policyId()).isEqualTo("TRADING_OS_CFD_RISK");
        assertThat(view.changes()).singleElement().satisfies(change -> {
            assertThat(change.previous().policyId()).isEqualTo("TRADING_OS_STANDARD_RISK");
            assertThat(change.next().policyId()).isEqualTo("TRADING_OS_CFD_RISK");
            assertThat(change.changedBy()).isEqualTo(username);
            assertThat(change.reason()).isEqualTo("Limits suited to CFDs");
            assertThat(change.changedAt()).isNotNull();
        });
        var brokerAccount = brokerAccounts.findById(brokerAccountId).orElseThrow();
        assertThat(brokerAccount.riskProfileId()).isEqualTo(CFD.profileId());
        assertThat(brokerAccount.riskProfileSemanticVersion()).isEqualTo("1.0.0");

        service.change(actorId, brokerAccountId, request(CFD, STANDARD));
        assertThat(service.view(actorId, brokerAccountId).changes()).hasSize(2);
    }

    @Test
    void aRefusedChangeLeavesThePolicyAndTheHistoryUntouched() {
        refused(actorId, request(STANDARD, new PolicyReference(UUID.randomUUID(), "1.0.0")),
                "RISK_POLICY_NOT_ELIGIBLE");
        refused(actorId, request(STANDARD, STANDARD), "RISK_POLICY_UNCHANGED");
        refused(actorId, request(CFD, STANDARD), "RISK_POLICY_CHANGED_MEANWHILE");
        refused(UUID.randomUUID(), request(STANDARD, CFD), "TRADING_ACCOUNT_NOT_FOUND");
        when(challenges.existsByAccountIdAndStatus(accountId, ChallengeStatus.ACTIVE)).thenReturn(true);
        refused(actorId, request(STANDARD, CFD), "RISK_POLICY_SET_BY_CHALLENGE");

        assertThat(service.view(actorId, brokerAccountId).current().policyId())
                .isEqualTo("TRADING_OS_STANDARD_RISK");
        assertThat(jdbc.queryForObject("select count(*) from account_risk_policy_change", Integer.class)).isZero();
    }

    @Test
    void aPaperAccountKeepsItsPolicy() {
        UUID paper = createAccount(users.findById(actorId).orElseThrow(), ExecutionMode.PAPER);
        UUID paperBrokerAccount = accounts.findById(paper).orElseThrow().getBrokerAccountId();

        assertThatThrownBy(() -> service.change(actorId, paperBrokerAccount, request(STANDARD, CFD)))
                .isInstanceOfSatisfying(AccountRiskPolicyException.class,
                        failure -> assertThat(failure.code()).isEqualTo("RISK_POLICY_CHANGE_NOT_SUPPORTED"));
    }

    private void refused(UUID owner, ChangeRequest request, String code) {
        assertThatThrownBy(() -> service.change(owner, brokerAccountId, request))
                .isInstanceOfSatisfying(AccountRiskPolicyException.class,
                        failure -> assertThat(failure.code()).isEqualTo(code));
    }

    private static ChangeRequest request(PolicyReference expected, PolicyReference next) {
        return new ChangeRequest(expected, next, " Limits suited to CFDs ", true);
    }

    private UUID createAccount(User user, ExecutionMode mode) {
        BrokerAccount broker = brokerAccounts.save(BrokerAccount.create(user.getUserId(), UUID.randomUUID(), mode,
                "test-" + mode, now, STANDARD.profileId(), STANDARD.semanticVersion()));
        UUID id = accounts.save(Account.builder().name("policy-" + mode).baseCurrency("USD")
                .broker(broker.providerRegistrationReference().toString()).brokerAccountId(broker.id())
                .peakEquity(new BigDecimal("10000")).equity(new BigDecimal("10000"))
                .startingBalance(new BigDecimal("10000")).user(user).build()).getAccountId();
        riskPersistence.configuration(id, broker.id(), "UTC", "USD", UUID.randomUUID());
        riskPersistence.assignProfile(id, STANDARD.profileId(), STANDARD.semanticVersion(), now, "fixture");
        return id;
    }

    /** One new plan each time, with a stop 0.1 away so that only the total value can be too high. */
    private RiskEvaluationModels.Response evaluate(String quantity) {
        UUID planId = UUID.randomUUID();
        BigDecimal units = new BigDecimal(quantity);
        when(tradePlans.load(planId, 1)).thenReturn(new TradePlanRiskPort.Snapshot(planId, 1, "ACCEPTED",
                "OPPORTUNITY", now, UUID.randomUUID(), 1, now, actorId, accountId, "USD", UUID.randomUUID(), 1,
                UUID.randomUUID(), 1, "ETHUSD", null, null, "LONG",
                new EntryIntent(EntryIntent.OrderType.MARKET, null), new BigDecimal("99.9"),
                new BigDecimal("100.2"), units, units.multiply(new BigDecimal("100")),
                units.multiply(new BigDecimal("0.1")), BigDecimal.TWO, "USD", "{\"fixture\":true}", List.of()));
        evaluations.evaluate(new RiskEvaluationModels.Command(actorId, planId, 1, accountId,
                "policy-" + planId, Instant.now()));
        return stored(planId);
    }

    private RiskEvaluationModels.Response stored(UUID planId) {
        return riskPersistence.latestEvaluation(actorId, planId, 1).orElseThrow().response();
    }

    private static List<String> blockingRules(RiskEvaluationModels.Response response) {
        return response.reasons().stream().filter(reason -> "BLOCKING".equals(reason.severity()))
                .map(RiskEvaluationModels.Reason::code).toList();
    }

    private RiskFactsProvider.Snapshot brokerFacts() {
        return new RiskFactsProvider.Snapshot(brokerAccountId, 1, now, true, List.of(),
                Map.of("USD", new BigDecimal("10000")),
                new RiskFactsProvider.Account("USD", new BigDecimal("10000"),
                        new BigDecimal("10000"), new BigDecimal("100"), new BigDecimal("10000"),
                        RiskFactsProvider.EquityFact.available(new BigDecimal("10000"), "USD", now, now,
                                "test-broker", "reported")),
                List.of(), List.of(), List.of(), "{\"fixture\":true}");
    }

    private MarketValuationPort.Snapshot valuation(
            List<MarketValuationPort.Instrument> instruments,
            List<MarketValuationPort.Asset> assets, Instant capturedAt) {
        List<MarketValuationPort.Fact> values = new ArrayList<>();
        assets.forEach(asset -> values.add(new MarketValuationPort.Fact(
                "ASSET", asset.id(), null, asset.currency(), null,
                BigDecimal.ONE, null, null, "AVAILABLE", "test-market")));
        instruments.forEach(instrument -> values.add(new MarketValuationPort.Fact(
                "INSTRUMENT", instrument.id(), UUID.randomUUID(), null,
                instrument.priceUse(), new BigDecimal("100"), new BigDecimal("100"),
                BigDecimal.ONE, "AVAILABLE", "test-market")));
        return new MarketValuationPort.Snapshot(UUID.randomUUID(), 1, "USD", capturedAt, now,
                "test-market-v1", "PT1H", true, values, "{\"fixture\":true}");
    }
}
