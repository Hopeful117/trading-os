package com.hope.trading.trading_core.tradeplanning.clientdecision;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hope.trading.trading_core.agent.application.AgentAuthorizationService;
import com.hope.trading.trading_core.agent.model.AgentPermission;
import com.hope.trading.trading_core.agent.model.AgentResourceType;
import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.agent.repository.AgentIdentityRepository;
import com.hope.trading.trading_core.broker.synchronization.AccountFactsRefreshService;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.repository.UserRepository;
import com.hope.trading.trading_core.risk.application.RiskEvaluationException;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels;
import com.hope.trading.trading_core.risk.application.TradePlanRiskEvaluationService;
import com.hope.trading.trading_core.security.AgentPrincipal;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.PreparationRecord;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationService;
import com.hope.trading.trading_core.tradeplanning.application.AnalysisTradePlanGenerationException;
import com.hope.trading.trading_core.tradeplanning.application.OpportunityTradePlanOrchestrationService;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionEntity.Decision;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionEntity.Status;
import com.hope.trading.trading_core.tradeplanning.infrastructure.MarketIntelligenceTradePlanningClient.PlanTransport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ClientDecisionServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");

    private final ClientDecisionRepository forms = mock(ClientDecisionRepository.class);
    private final AgentAuthorizationService authorization = mock(AgentAuthorizationService.class);
    private final BrokerAccountRepository brokerAccounts = mock(BrokerAccountRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final OpportunityTradePlanOrchestrationService plans = mock(OpportunityTradePlanOrchestrationService.class);
    private final AccountFactsRefreshService refresh = mock(AccountFactsRefreshService.class);
    private final TradePlanRiskEvaluationService risk = mock(TradePlanRiskEvaluationService.class);
    private final AgentPlanPreparationService preparations = mock(AgentPlanPreparationService.class);
    private final MovableClock clock = new MovableClock();
    private final ClientDecisionService service = new ClientDecisionService(forms, authorization,
            mock(AgentIdentityRepository.class), brokerAccounts, accounts, users, plans, refresh, risk, preparations,
            new ObjectMapper().registerModule(new JavaTimeModule()), clock);

    private final UUID ownerId = UUID.randomUUID();
    private final UUID accountId = UUID.randomUUID();
    private final UUID planId = UUID.randomUUID();
    private final AgentPrincipal agent =
            new AgentPrincipal(UUID.randomUUID(), ownerId, UUID.randomUUID(), 1, "token");
    private final BrokerAccount brokerAccount = BrokerAccount.importConnected(UUID.randomUUID(), ownerId,
            BrokerAccountService.CTRADER_PROVIDER, ExecutionMode.LIVE, "FTMO", "50056451", NOW);
    private final Map<UUID, ClientDecisionEntity> stored = new HashMap<>();

    @BeforeEach
    void openPlan() {
        grant(true);
        when(brokerAccounts.findByIdAndOwnerId(brokerAccount.id(), ownerId)).thenReturn(Optional.of(brokerAccount));
        Account account = mock(Account.class);
        when(account.getAccountId()).thenReturn(accountId);
        when(account.getBaseCurrency()).thenReturn("USD");
        when(accounts.findByBrokerAccountId(brokerAccount.id())).thenReturn(Optional.of(account));
        User user = mock(User.class);
        when(user.getUsername()).thenReturn("trader");
        when(users.findById(ownerId)).thenReturn(Optional.of(user));
        when(plans.load(any(), any(), anyLong())).thenThrow(refusal(404));
        plan(plan(1, "PROPOSED", "1.0725", accountId));
        when(forms.save(any())).thenAnswer(call -> {
            ClientDecisionEntity form = call.getArgument(0);
            stored.put(form.id(), form);
            return form;
        });
        when(forms.findById(any())).thenAnswer(call -> Optional.ofNullable(stored.get(call.<UUID>getArgument(0))));
        when(forms.findByIdAndAgentId(any(), eq(agent.agentId())))
                .thenAnswer(call -> Optional.ofNullable(stored.get(call.<UUID>getArgument(0))));
        when(forms.findByAgentIdAndTradePlanIdAndTradePlanVersionAndStatusOrderByCreatedAtDesc(
                any(), any(), anyLong(), any())).thenAnswer(call -> List.copyOf(stored.values()));
        when(forms.claim(any(), any(), any())).thenReturn(1);
    }

    @Test
    void showsTheStoredValuesAndLeavesFourMinutesToAnswer() {
        var form = open();

        assertThat(form.answerBefore()).isEqualTo(NOW.plus(Duration.ofMinutes(4)));
        assertThat(form.content().accountName()).isEqualTo("FTMO");
        assertThat(form.content().executionMode()).isEqualTo("LIVE");
        assertThat(form.content().stopLoss()).isEqualTo("1.0725");
        assertThat(form.content().takeProfits()).containsExactly("1.0625");
        assertThat(form.content().quantity()).isEqualTo("1000");
        verify(plans, never()).decide(any(), any(), anyLong(), any());
    }

    @Test
    void namesTheAgentThatPreparedThePlan() {
        when(preparations.recordOf(ownerId, planId)).thenReturn(Optional.of(new PreparationRecord("Claude", NOW, "1.0686")));
        assertThat(open().content().preparedBy()).isEqualTo("Claude");
    }

    @Test
    void doesNotNameAnAgentForAPlanOfTheTrader() {
        assertThat(open().content().preparedBy()).isNull();
    }

    @Test
    void returnsTheSameFormWhileItIsOpen() {
        assertThat(open().formId()).isEqualTo(open().formId());
    }

    @Test
    void neverWaitsLongerThanThePlanLives() {
        clock.now = NOW.plus(Duration.ofMinutes(58));

        assertThat(open().answerBefore()).isEqualTo(NOW.plus(Duration.ofHours(1)));
    }

    @Test
    void acceptsThenRefreshesTheAccountThenEvaluatesTheRisk() {
        UUID formId = open().formId();
        when(plans.decide(ownerId, planId, 1, "ACCEPT")).thenReturn(plan(2, "ACCEPTED", "1.0725", accountId));
        when(risk.evaluate(any())).thenReturn(evaluation(false, "DAILY_LOSS"));

        var result = service.decide(agent, formId, Decision.ACCEPT, "c");

        assertThat(result.tradePlanVersion()).isEqualTo(2);
        assertThat(result.risk().evaluated()).isTrue();
        assertThat(result.risk().approved()).isFalse();
        assertThat(result.risk().reasons()).extracting("code").containsExactly("DAILY_LOSS");
        assertThat(stored.get(formId).status()).isEqualTo(Status.RECORDED);
        assertThat(stored.get(formId).decidedPlanVersion()).isEqualTo(2L);
        InOrder order = inOrder(plans, refresh, risk);
        order.verify(plans).decide(ownerId, planId, 1, "ACCEPT");
        order.verify(refresh).refreshIfOld(accountId, ownerId, "trader");
        order.verify(risk).evaluate(any());
    }

    @Test
    void rejectsWithoutEvaluatingTheRisk() {
        UUID formId = open().formId();
        when(plans.decide(ownerId, planId, 1, "REJECT")).thenReturn(plan(2, "REJECTED", "1.0725", accountId));

        assertThat(service.decide(agent, formId, Decision.REJECT, "c").risk()).isNull();
        assertThat(stored.get(formId).status()).isEqualTo(Status.RECORDED);
        verifyNoInteractions(refresh, risk);
    }

    @Test
    void reportsAnAcceptedPlanWhoseRiskCouldNotBeEvaluated() {
        UUID formId = open().formId();
        when(plans.decide(ownerId, planId, 1, "ACCEPT")).thenReturn(plan(2, "ACCEPTED", "1.0725", accountId));
        when(risk.evaluate(any())).thenThrow(new RiskEvaluationException("BROKER_FACTS_STALE", "old", 503));

        var result = service.decide(agent, formId, Decision.ACCEPT, "c");

        assertThat(result.risk().evaluated()).isFalse();
        assertThat(result.risk().failure()).isEqualTo("BROKER_FACTS_STALE");
        assertThat(stored.get(formId).status()).isEqualTo(Status.RECORDED);
    }

    @Test
    void aSynchronizationToRepeatLaterIsNotADefinitiveRefusal() {
        UUID formId = open().formId();
        when(plans.decide(ownerId, planId, 1, "ACCEPT")).thenReturn(plan(2, "ACCEPTED", "1.0725", accountId));
        var deferred = mock(feign.FeignException.Conflict.class);
        when(deferred.contentUTF8()).thenReturn("{\"code\":\"BROKER_SNAPSHOT_DEFERRED\"}");
        when(refresh.refreshIfOld(any(), any(), any())).thenThrow(deferred);

        var result = service.decide(agent, formId, Decision.ACCEPT, "c").risk();

        assertThat(result.failure()).isEqualTo("BROKER_SNAPSHOT_DEFERRED");
        assertThat(result.failureDetail()).contains("Réessayez dans deux minutes");
        assertThat(result.failureNextStep()).isEqualTo(com.hope.trading.trading_core.api.NextStep.RETRY_LATER);
    }

    @Test
    void givesTheMeasuredValueAndTheLimitOfARiskRefusal() {
        UUID formId = open().formId();
        when(plans.decide(ownerId, planId, 1, "ACCEPT")).thenReturn(plan(2, "ACCEPTED", "1.0725", accountId));
        var values = Map.of("current", new BigDecimal("2.135"), "maximum", new BigDecimal("2"));
        when(risk.evaluate(any())).thenReturn(new RiskEvaluationModels.Response(UUID.randomUUID(), planId, 2,
                accountId, "COMPLETED", "REJECTED", false, List.of(new RiskEvaluationModels.Reason(
                "MAX_EXPOSURE", "1", "BLOCKING", "maximum-exposure", values)), List.of(), Map.of(), NOW, null));

        var reason = service.decide(agent, formId, Decision.ACCEPT, "c").risk().reasons().getFirst();

        assertThat(reason.detail()).isEqualTo("Valeur totale des positions : 213,5 % du capital, limite 200 %");
        assertThat(reason.metrics()).isEqualTo(values);
    }

    @Test
    void ignoresAnAnswerGivenTooLate() {
        UUID formId = open().formId();
        clock.now = NOW.plus(Duration.ofMinutes(4));

        refuses(() -> service.decide(agent, formId, Decision.ACCEPT, "c"), 409, "DECISION_FORM_EXPIRED");
    }

    @Test
    void refusesASecondAnswer() {
        UUID formId = open().formId();
        when(forms.claim(any(), any(), any())).thenReturn(0);

        refuses(() -> service.decide(agent, formId, Decision.ACCEPT, "c"), 409, "DECISION_FORM_ALREADY_USED");
    }

    @Test
    void refusesWhenTheShownValuesChanged() {
        UUID formId = open().formId();
        plan(plan(1, "PROPOSED", "1.0750", accountId));

        refuses(() -> service.decide(agent, formId, Decision.ACCEPT, "c"), 409, "TRADE_PLAN_CHANGED");
    }

    @Test
    void refusesAPlanDecidedElsewhereWhileTheFormWasOpen() {
        UUID formId = open().formId();
        plan(plan(2, "ACCEPTED", "1.0725", accountId));

        refuses(() -> service.decide(agent, formId, Decision.REJECT, "c"), 409,
                "TRADE_PLAN_ALREADY_DECIDED_OR_REPLACED");
    }

    @Test
    void refusesAnExpiredPlan() {
        clock.now = NOW.plus(Duration.ofHours(1));

        refuses(this::open, 409, "TRADE_PLAN_EXPIRED");
    }

    @Test
    void refusesWithoutThePermissionOnThatAccount() {
        UUID formId = open().formId();
        grant(false);

        refuses(this::open, 403, "TRADE_PLAN_DECISION_NOT_AUTHORIZED");
        refuses(() -> service.decide(agent, formId, Decision.ACCEPT, "c"), 403, "TRADE_PLAN_DECISION_NOT_AUTHORIZED");
    }

    @Test
    void reportsAPlanOfAnotherOwnerOrAccountLikeAMissingOne() {
        plan(plan(1, "PROPOSED", "1.0725", UUID.randomUUID()));
        refuses(this::open, 404, "TRADE_PLAN_NOT_FOUND");

        when(plans.load(ownerId, planId, 1)).thenThrow(refusal(403));
        refuses(this::open, 404, "TRADE_PLAN_NOT_FOUND");
    }

    @Test
    void keepsAnUncertainOutcomeDistinctFromARefusal() {
        UUID uncertain = open().formId();
        doThrow(refusal(503)).when(plans).decide(any(), any(), anyLong(), any());
        assertThatThrownBy(() -> service.decide(agent, uncertain, Decision.ACCEPT, "c"))
                .hasMessage("DECISION_OUTCOME_UNKNOWN");
        assertThat(stored.get(uncertain).status()).isEqualTo(Status.UNKNOWN);

        stored.clear();
        UUID refused = open().formId();
        doThrow(refusal(409)).when(plans).decide(any(), any(), anyLong(), any());
        assertThatThrownBy(() -> service.decide(agent, refused, Decision.ACCEPT, "c"))
                .hasMessage("TRADE_PLAN_DECISION_REFUSED");
        assertThat(stored.get(refused).status()).isEqualTo(Status.FAILED);
        verifyNoInteractions(refresh, risk);
    }

    private ClientDecisionDtos.Form open() {
        return service.open(agent, planId, 1, brokerAccount.id(), "c");
    }

    private void refuses(Runnable action, int status, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(AgentOperationException.class, refusal -> {
            assertThat(refusal.status()).isEqualTo(status);
            assertThat(refusal.getMessage()).isEqualTo(code);
        });
        verify(plans, never()).decide(any(), any(), anyLong(), any());
    }

    private void grant(boolean allowed) {
        var decision = mock(AgentAuthorizationService.Decision.class);
        when(decision.allowed()).thenReturn(allowed);
        when(decision.grantId()).thenReturn(UUID.randomUUID());
        when(authorization.authorize(eq(agent.agentId()), eq(AgentPermission.TRADE_PLAN_DECISION_SUBMIT_CONFIRMED),
                eq(AgentResourceType.BROKER_ACCOUNT), eq(brokerAccount.id()), any())).thenReturn(decision);
    }

    private void plan(PlanTransport plan) {
        doReturn(plan).when(plans).load(ownerId, planId, plan.version());
    }

    private PlanTransport plan(long version, String status, String stopLoss, UUID tradingAccountId) {
        return new PlanTransport(planId, version, null, status, "MANUAL", ownerId, UUID.randomUUID(), 1, NOW,
                "EUR/USD", "SHORT", "CTRADER", "CFD", "MARKET", new BigDecimal("1.06860000"),
                new BigDecimal(stopLoss), List.of(new BigDecimal("1.06250000")), new BigDecimal("1000.0000"),
                new BigDecimal("1068.6"), new BigDecimal("3.90"), new BigDecimal("1.56"),
                NOW.plus(Duration.ofHours(1)), "Trend", Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                NOW, tradingAccountId, null, null, null);
    }

    private RiskEvaluationModels.Response evaluation(boolean approved, String code) {
        return new RiskEvaluationModels.Response(UUID.randomUUID(), planId, 2, accountId, "COMPLETED",
                approved ? "APPROVED" : "REJECTED", approved,
                List.of(new RiskEvaluationModels.Reason(code, "1", "BLOCKING", "message", Map.of())), List.of(),
                Map.of(), NOW, null);
    }

    private static AnalysisTradePlanGenerationException refusal(int status) {
        return new AnalysisTradePlanGenerationException("MARKET_INTELLIGENCE_REJECTED", "refused", status);
    }

    private static final class MovableClock extends Clock {
        private Instant now = NOW;

        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
