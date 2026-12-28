package com.hope.trading.trading_core.risk.application;

import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PositionLimitsServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-28T18:00:00Z");

    private final UUID accountId = UUID.randomUUID();
    private final UUID ownerId = UUID.randomUUID();
    private final UUID brokerAccountId = UUID.randomUUID();
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final BrokerAccountRepository brokerAccounts = mock(BrokerAccountRepository.class);
    private final RiskFactsProvider facts = mock(RiskFactsProvider.class);
    private final RiskPersistence persistence = mock(RiskPersistence.class);
    private final PositionLimitsService service = new PositionLimitsService(accounts, brokerAccounts, facts,
            persistence, new RiskProfileValidator(), Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(35));

    @BeforeEach
    void account() {
        BrokerAccount broker = mock(BrokerAccount.class);
        when(broker.id()).thenReturn(brokerAccountId);
        when(broker.executionMode()).thenReturn(ExecutionMode.LIVE);
        when(accounts.findById(accountId)).thenReturn(Optional.of(Account.builder().accountId(accountId)
                .brokerAccountId(brokerAccountId).baseCurrency("USD").build()));
        when(brokerAccounts.findByIdAndOwnerId(brokerAccountId, ownerId)).thenReturn(Optional.of(broker));
        when(persistence.configuration(accountId)).thenReturn(Optional.of(new RiskPersistence.AccountConfiguration(
                accountId, brokerAccountId, "UTC", "USD", UUID.randomUUID())));
        when(persistence.assignedProfile(accountId)).thenReturn(Optional.of(profile()));
        facts(Map.of("USD", new BigDecimal("100000")), equity("90000"), NOW.minus(Duration.ofMinutes(30)));
    }

    @Test
    void measuresTheLossOnTheBalanceAndTheValueOnTheEquity() {
        var limits = service.of(accountId, ownerId);

        assertThat(limits.maximumLoss()).isEqualByComparingTo("1000");
        assertThat(limits.maximumValue()).isEqualByComparingTo("180000");
    }

    @Test
    void refusesUnreliableEquityOrAnAccountInSeveralCurrencies() {
        facts(Map.of("USD", new BigDecimal("100000")), RiskFactsProvider.EquityFact.unavailable("X"), NOW);
        refuses("ACCOUNT_LIMITS_UNAVAILABLE");
        facts(Map.of("USD", new BigDecimal("100000"), "EUR", BigDecimal.ONE), equity("90000"), NOW);
        refuses("ACCOUNT_LIMITS_UNAVAILABLE");
        facts(Map.of("USD", new BigDecimal("100000"), "EUR", BigDecimal.ZERO), equity("90000"), NOW);
        assertThat(service.of(accountId, ownerId)).isNotNull();
    }

    @Test
    void refusesFactsOlderThanTheAutomaticSynchronization() {
        facts(Map.of("USD", new BigDecimal("100000")), equity("90000"), NOW.minus(Duration.ofMinutes(36)));

        refuses("ACCOUNT_FACTS_TOO_OLD");
    }

    @Test
    void refusesWithoutAPolicyOrWithoutAnAnswerOfTheBrokerService() {
        doThrow(new IllegalStateException("internal reason")).when(facts).load(any(), any(), any(), any(), any(), any());
        refuses("ACCOUNT_LIMITS_UNAVAILABLE");
        when(persistence.assignedProfile(accountId)).thenReturn(Optional.empty());
        refuses("ACCOUNT_LIMITS_UNAVAILABLE");
    }

    @Test
    void refusesTheAccountOfAnotherOwner() {
        assertThatThrownBy(() -> service.of(accountId, UUID.randomUUID()))
                .isInstanceOf(RiskEvaluationException.class);
    }

    private void refuses(String code) {
        assertThatThrownBy(() -> service.of(accountId, ownerId))
                .isInstanceOfSatisfying(RiskEvaluationException.class, refusal -> {
                    assertThat(refusal.code()).isEqualTo(code);
                    assertThat(refusal.getMessage()).doesNotContain("internal reason");
                });
    }

    private void facts(Map<String, BigDecimal> balances, RiskFactsProvider.EquityFact equity, Instant observedAt) {
        doReturn(new RiskFactsProvider.Snapshot(brokerAccountId, 1, observedAt, false, List.of(), balances,
                new RiskFactsProvider.Account("USD", new BigDecimal("100000"), new BigDecimal("90000"), null, null,
                        equity), List.of(), List.of(), List.of(), "{}"))
                .when(facts).load(any(), any(), eq(brokerAccountId), any(), any(), any());
    }

    private static RiskFactsProvider.EquityFact equity(String value) {
        return RiskFactsProvider.EquityFact.available(new BigDecimal(value), "USD", NOW, NOW, "BROKER", "DERIVED");
    }

    private static RiskPersistence.Profile profile() {
        return new RiskPersistence.Profile(UUID.randomUUID(), "1.0.0", "TRADING_OS_CFD_RISK", "1.0.0", "PLATFORM",
                NOW, "source", NOW, "assignment", List.of(
                rule("MAX_POSITION_RISK", "POSITION", "0.01"), rule("MAX_EXPOSURE", "PORTFOLIO", "2.00"),
                rule("DAILY_DRAWDOWN", "ACCOUNT", "0.03"), rule("MAX_TOTAL_DRAWDOWN", "ACCOUNT", "0.10")));
    }

    private static RiskPersistence.ProfileRule rule(String id, String category, String maximum) {
        return new RiskPersistence.ProfileRule(id, "1.0.0", category, "BLOCKING", 10, new BigDecimal(maximum), "rule");
    }
}
