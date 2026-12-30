package com.hope.trading.trading_core.risk.application;

import com.hope.trading.risk.domain.RiskTypes.RuleStatus;
import com.hope.trading.risk.projection.RiskHeadroomProjection;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerProvider;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.challenge.domain.ChallengeDefinition;
import com.hope.trading.trading_core.challenge.domain.ChallengeInstance;
import com.hope.trading.trading_core.challenge.domain.DailyLossBasis;
import com.hope.trading.trading_core.challenge.domain.ProgressionValueSource;
import com.hope.trading.trading_core.helper.Role;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider.ClosedTrade;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider.DealAvailability;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.shared.domain.model.SettlementModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Loss of an FTMO account of 100,000 USD, from the facts that cTrader gives. */
class LiveChallengeMonitoringTest {
    /** 14:00 in Paris, so the FTMO day started at 23:00 UTC the day before. */
    private static final Instant NOW = Instant.parse("2026-12-30T13:00:00Z");
    private static final Instant MIDNIGHT = Instant.parse("2026-12-29T23:00:00Z");
    private static final UUID POLICY = UUID.randomUUID();
    private static final String CAPITAL = "100000";

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final BrokerAccountRepository brokers = mock(BrokerAccountRepository.class);
    private final RiskFactsProvider facts = mock(RiskFactsProvider.class);
    private final RiskPersistence persistence = mock(RiskPersistence.class);
    private Account account;
    private BrokerAccount broker;

    @BeforeEach
    void setUp() {
        User owner = User.builder().userId(UUID.randomUUID()).username("owner").role(Role.ROLE_USER).build();
        broker = BrokerAccount.create(owner.getUserId(), BrokerProvider.KRAKEN, ExecutionMode.LIVE, "live", NOW);
        account = Account.builder().accountId(UUID.randomUUID()).brokerAccountId(broker.id()).baseCurrency("USD")
                .startingBalance(new BigDecimal(CAPITAL)).user(owner).build();
        when(accounts.findById(account.getAccountId())).thenReturn(Optional.of(account));
        when(brokers.findById(broker.id())).thenReturn(Optional.of(broker));
        when(persistence.configuration(account.getAccountId())).thenReturn(Optional.of(
                new RiskPersistence.AccountConfiguration(account.getAccountId(), broker.id(), "Europe/Paris", "USD",
                        account.getAccountId(), "00:00")));
        when(persistence.profile(POLICY, "1.0.0")).thenReturn(Optional.of(policy()));
        when(persistence.write(any())).thenReturn("{}");
        when(persistence.component(any(), any(), any(), any(), any())).thenReturn(1L);
        when(persistence.context(any(), any(), any())).thenReturn(1L);
        when(persistence.monitoredDayStartBalance(any(), any(), any())).thenReturn(Optional.empty());
    }

    @Test
    void followsTheFtmoExampleOf102000AtMidnightWithOpenPositionsAndNoMargins() {
        given("102000", "98000", List.of(new RiskFactsProvider.Position(UUID.randomUUID(), "position-1", "BROKER",
                "EURUSD", BigDecimal.ONE, BigDecimal.ONE, null, null, BigDecimal.ZERO, List.of())));

        RiskHeadroomProjection headroom = evaluate(started(LocalDate.of(2026, 12, 29)));

        assertThat(dayStart()).isEqualByComparingTo("102000");
        assertThat(headroom.dailyLoss().orElseThrow().limit().amount()).isEqualByComparingTo("5000");
        // The floor of the day is 97,000 USD, and the static one 90,000 USD.
        assertThat(headroom.dailyLoss().orElseThrow().remaining().amount()).isEqualByComparingTo("1000");
        assertThat(headroom.totalLoss().orElseThrow().remaining().amount()).isEqualByComparingTo("8000");
        verify(persistence, never()).baseline(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void anEquityOnTheLimitIsNotABreachAndACentBelowIsOne() {
        given("102000", "97000", List.of());
        assertThat(dailyStatus()).isNotEqualTo(RuleStatus.FAILURE);

        given("102000", "96999.99", List.of());
        assertThat(dailyStatus()).isEqualTo(RuleStatus.FAILURE);
    }

    @Test
    void anEquityOnTheStaticLimitIsNotABreachAndACentBelowIsOne() {
        given("92000", "90000", List.of());
        assertThat(status("MAX_TOTAL_DRAWDOWN")).isNotEqualTo(RuleStatus.FAILURE);

        given("92000", "89999.99", List.of());
        assertThat(status("MAX_TOTAL_DRAWDOWN")).isEqualTo(RuleStatus.FAILURE);
    }

    @Test
    void takesTheBalanceAtMidnightFromTheLastCloseOfTheDaysBefore() {
        given("100500", "100500", List.of(),
                close("today", MIDNIGHT.plusSeconds(3600), "100500"),
                close("yesterday", MIDNIGHT.minusSeconds(60), "102000"),
                close("earlier", MIDNIGHT.minusSeconds(86_400), "101000"));

        evaluate(started(LocalDate.of(2026, 12, 20)));

        assertThat(dayStart()).isEqualByComparingTo("102000");
    }

    @Test
    void takesTheInitialCapitalWhenNothingWasClosedSinceTheStart() {
        given("99000", "99000", List.of(), close("today", MIDNIGHT, "99000"));

        evaluate(started(LocalDate.of(2026, 12, 29)));

        assertThat(dayStart()).isEqualByComparingTo(CAPITAL);
    }

    @Test
    void keepsAnUnknownBalanceAtMidnightUnavailable() {
        given("99000", "99000", List.of(), close("today", MIDNIGHT.plusSeconds(1), "99000"));
        // The evaluation started before the seven days of deals that the broker gives.
        assertThatThrownBy(() -> evaluate(started(LocalDate.of(2026, 12, 18))))
                .hasMessageContaining("start of the Risk day");

        given("99000", "99000", List.of(), close("today", MIDNIGHT.plusSeconds(1), "99000"),
                close("yesterday", MIDNIGHT.minusSeconds(1), null));
        assertThatThrownBy(() -> evaluate(started(LocalDate.of(2026, 12, 29))))
                .hasMessageContaining("start of the Risk day");
        verify(persistence, never()).accountMonitoringEvaluation(any(), any(), any(), any(), any(), any(), any(),
                anyLong(), any(), any(), any());
    }

    @Test
    void reusesTheBalanceAlreadyEstablishedForTheSameDay() {
        given("99000", "99000", List.of(), close("today", MIDNIGHT.plusSeconds(1), "99000"));
        when(persistence.monitoredDayStartBalance(any(), any(), any()))
                .thenReturn(Optional.of(new BigDecimal("101000")));

        evaluate(started(LocalDate.of(2026, 12, 18)));

        assertThat(dayStart()).isEqualByComparingTo("101000");
    }

    @Test
    void refusesTruncatedDealsAndAReadingOfTheDayBefore() {
        given(NOW, DealAvailability.TRUNCATED, CAPITAL, CAPITAL, List.of());
        assertThatThrownBy(() -> evaluate(started(LocalDate.of(2026, 12, 29)))).hasMessageContaining("start of");

        given(MIDNIGHT.minusSeconds(1), DealAvailability.AVAILABLE_EMPTY, CAPITAL, CAPITAL, List.of());
        assertThatThrownBy(() -> evaluate(started(LocalDate.of(2026, 12, 29)))).hasMessageContaining("read before");
    }

    private RuleStatus dailyStatus() {
        return status("DAILY_DRAWDOWN");
    }

    private RuleStatus status(String ruleId) {
        return service().evaluate(started(LocalDate.of(2026, 12, 29)), account, NOW).result().ruleResults().stream()
                .filter(rule -> ruleId.equals(rule.ruleId())).findFirst().orElseThrow().status();
    }

    private RiskHeadroomProjection evaluate(ChallengeInstance challenge) {
        service().evaluate(challenge, account, NOW);
        ArgumentCaptor<RiskHeadroomProjection> headroom = ArgumentCaptor.forClass(RiskHeadroomProjection.class);
        verify(persistence).accountMonitoringEvaluation(any(), any(), any(), any(), any(), any(), any(), anyLong(),
                any(), any(), headroom.capture());
        return headroom.getValue();
    }

    private BigDecimal dayStart() {
        ArgumentCaptor<BigDecimal> balance = ArgumentCaptor.forClass(BigDecimal.class);
        verify(persistence).accountMonitoringEvaluation(any(), any(), any(), any(), any(), any(), any(), anyLong(),
                any(), balance.capture(), any());
        return balance.getValue();
    }

    private AccountRiskMonitoringService service() {
        return new AccountRiskMonitoringService(accounts, brokers, facts, persistence, new RiskProfileValidator(),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private void given(String balance, String equity, List<RiskFactsProvider.Position> positions,
                       ClosedTrade... closes) {
        given(NOW, closes.length == 0 ? DealAvailability.AVAILABLE_EMPTY : DealAvailability.AVAILABLE_NON_EMPTY,
                balance, equity, positions, closes);
    }

    private void given(Instant observedAt, DealAvailability deals, String balance, String equity,
                       List<RiskFactsProvider.Position> positions, ClosedTrade... closes) {
        when(facts.load(same(account), same(broker), any(), any(), any(), any())).thenReturn(
                new RiskFactsProvider.Snapshot(broker.id(), 1, observedAt, true, List.of(),
                        Map.of("USD", new BigDecimal(balance)),
                        new RiskFactsProvider.Account("USD", new BigDecimal(balance), new BigDecimal(equity), null,
                                null),
                        positions, List.of(closes), List.of(), "facts", deals));
    }

    private static ClosedTrade close(String reference, Instant at, String balanceAfter) {
        return new ClosedTrade(reference, "EURUSD", "USD", BigDecimal.ZERO, BigDecimal.ONE, at, true,
                balanceAfter == null ? null : new BigDecimal(balanceAfter));
    }

    private ChallengeInstance started(LocalDate day) {
        ChallengeDefinition definition = ChallengeDefinition.create(UUID.randomUUID(), "1.0.0", "FTMO",
                "FREE_TRIAL_2_STEP", "STANDARD", "USD", new BigDecimal(CAPITAL), new BigDecimal("0.05"),
                ProgressionValueSource.BALANCE, (SettlementModel) null, null, POLICY, "1.0.0",
                "https://example.test", NOW, NOW, "test", NOW, List.of(), "Europe/Paris", LocalTime.MIDNIGHT)
                .withTerms(14, DailyLossBasis.INITIAL_CAPITAL);
        return ChallengeInstance.start(UUID.randomUUID(), account.getAccountId(), definition,
                definition.startingCapital(), NOW, day);
    }

    private static RiskPersistence.Profile policy() {
        return new RiskPersistence.Profile(POLICY, "1.0.0", "policy", "1.0.0", "PROP_FIRM", NOW, "test", null, null,
                List.of(rule("MAX_POSITION_RISK", "POSITION", "0.01", "INCLUSIVE"),
                        rule("MAX_EXPOSURE", "PORTFOLIO", "2", "INCLUSIVE"),
                        rule("DAILY_DRAWDOWN", "ACCOUNT", "0.05", "STRICT"),
                        rule("MAX_TOTAL_DRAWDOWN", "ACCOUNT", "0.10", "STRICT")));
    }

    private static RiskPersistence.ProfileRule rule(String id, String category, String ratio, String boundary) {
        return new RiskPersistence.ProfileRule(id, "1.0.0", category, "BLOCKING", 10, new BigDecimal(ratio), "test",
                boundary);
    }
}
