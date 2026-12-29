package com.hope.trading.trading_core.execution.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.execution.application.command.CreateExecutionIntentCommand;
import com.hope.trading.trading_core.execution.application.command.ValidateAndCreateCommand;
import com.hope.trading.trading_core.execution.application.port.ExecutionEventPublisher;
import com.hope.trading.trading_core.execution.domain.aggregate.ExecutionIntent;
import com.hope.trading.trading_core.execution.domain.model.*;
import com.hope.trading.trading_core.execution.domain.service.ExecutionLifecycleService;
import com.hope.trading.trading_core.execution.domain.exception.ExecutionValidationException;
import com.hope.trading.trading_core.execution.domain.repository.ExecutionIntentRepositoryPort;
import com.hope.trading.trading_core.execution.domain.valueobject.*;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels;
import com.hope.trading.trading_core.risk.application.RiskEvaluationException;
import com.hope.trading.trading_core.risk.application.port.TradePlanRiskPort;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.shared.domain.model.EntryIntent;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ValidateAndCreateServiceTest {

    private RiskPersistence riskPersistence;
    private TradePlanRiskPort tradePlans;
    private BrokerAccountRepository brokerAccounts;
    private CreateExecutionIntentService intentCreation;
    private ExecutionIntentRepositoryPort intents;
    private ExecutionLifecycleService lifecycle;
    private ExecutionEventPublisher events;
    private ValidateAndCreateService service;

    private final UUID initiatorId = UUID.randomUUID();
    private final UUID tradePlanId = UUID.randomUUID();
    private final UUID evaluationId = UUID.randomUUID();
    private final UUID brokerAccountId = UUID.randomUUID();
    private final UUID tradingAccountId = UUID.randomUUID(); // distinct from brokerAccountId
    private final Instant now = Instant.parse("2026-08-07T12:00:00Z");
    private final Instant expiresAt = now.plusSeconds(3600);

    @BeforeEach
    void setUp() {
        riskPersistence = mock(RiskPersistence.class);
        tradePlans = mock(TradePlanRiskPort.class);
        brokerAccounts = mock(BrokerAccountRepository.class);
        intentCreation = mock(CreateExecutionIntentService.class);
        intents = mock(ExecutionIntentRepositoryPort.class);
        lifecycle = mock(ExecutionLifecycleService.class);
        events = mock(ExecutionEventPublisher.class);
        service = new ValidateAndCreateService(riskPersistence, tradePlans, brokerAccounts,
                intentCreation, intents, lifecycle, events, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void happyPath_createsValidatedIntent() {
        RiskPersistence.StoredEvaluation evaluation = storedEvaluation("COMPLETED", "APPROVED");
        TradePlanRiskPort.Snapshot plan = marketPlan();

        BrokerAccount brokerAccount = mock(BrokerAccount.class);
        when(brokerAccount.ownerId()).thenReturn(initiatorId);

        ExecutionIntent intent = mock(ExecutionIntent.class);

        when(riskPersistence.evaluationById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(tradePlans.load(tradePlanId, 3)).thenReturn(plan);
        when(tradePlans.prepareForExecution(tradePlanId, 3, evaluationId)).thenReturn(plan);
        when(riskPersistence.configuration(tradingAccountId))
                .thenReturn(Optional.of(new RiskPersistence.AccountConfiguration(
                        tradingAccountId, brokerAccountId, "UTC", "USD", null)));
        when(brokerAccounts.findByIdAndOwnerId(brokerAccountId, initiatorId))
                .thenReturn(Optional.of(brokerAccount));
        when(intentCreation.create(any(CreateExecutionIntentCommand.class))).thenReturn(intent);

        ExecutionIntent result = service.validateAndCreate(command());

        assertThat(result).isNotNull();
        verify(lifecycle).validate(intent, now);
        verify(intents).save(intent);
        verify(events).publish(any());
    }

    @Test
    void anEvaluationThePlanIsNotLinkedToIsRefusedWithAReasonAndCreatesNothing() {
        when(riskPersistence.evaluationById(evaluationId))
                .thenReturn(Optional.of(storedEvaluation("COMPLETED", "APPROVED")));
        when(tradePlans.load(tradePlanId, 3)).thenReturn(marketPlan());
        when(tradePlans.prepareForExecution(tradePlanId, 3, evaluationId)).thenThrow(
                new RiskEvaluationException("TRADE_PLAN_COMMAND_REJECTED", "not linked", 404));
        when(riskPersistence.configuration(tradingAccountId))
                .thenReturn(Optional.of(new RiskPersistence.AccountConfiguration(
                        tradingAccountId, brokerAccountId, "UTC", "USD", null)));
        when(brokerAccounts.findByIdAndOwnerId(brokerAccountId, initiatorId))
                .thenReturn(Optional.of(mock(BrokerAccount.class)));

        assertThatThrownBy(() -> service.validateAndCreate(command()))
                .isInstanceOfSatisfying(ExecutionValidationException.class, refused -> {
                    assertThat(refused.code()).isEqualTo("RISK_EVALUATION_NOT_LINKED");
                    assertThat(refused.status()).isEqualTo(409);
                });
        verifyNoInteractions(intentCreation, intents);
    }

    @Test
    void validationEntryPointDefinesTransactionBoundary() throws NoSuchMethodException {
        assertThat(ValidateAndCreateService.class
                .getMethod("validateAndCreate", ValidateAndCreateCommand.class)
                .isAnnotationPresent(Transactional.class))
                .isTrue();
    }

    @Test
    void evaluationNotFound_throws404() {
        when(riskPersistence.evaluationById(evaluationId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.validateAndCreate(command()))
                .isInstanceOf(ExecutionValidationException.class)
                .satisfies(e -> {
                    var ve = (ExecutionValidationException) e;
                    assertThat(ve.code()).isEqualTo("EVALUATION_NOT_FOUND");
                    assertThat(ve.status()).isEqualTo(404);
                });
    }

    @Test
    void evaluationNotCompleted_throws422() {
        when(riskPersistence.evaluationById(evaluationId))
                .thenReturn(Optional.of(storedEvaluation("PENDING", "APPROVED")));

        assertThatThrownBy(() -> service.validateAndCreate(command()))
                .isInstanceOf(ExecutionValidationException.class)
                .satisfies(e -> {
                    var ve = (ExecutionValidationException) e;
                    assertThat(ve.code()).isEqualTo("EVALUATION_NOT_COMPLETED");
                });
    }

    @Test
    void decisionNotAuthorized_throws422() {
        when(riskPersistence.evaluationById(evaluationId))
                .thenReturn(Optional.of(storedEvaluation("COMPLETED", "REJECTED")));

        assertThatThrownBy(() -> service.validateAndCreate(command()))
                .isInstanceOf(ExecutionValidationException.class)
                .satisfies(e -> {
                    var ve = (ExecutionValidationException) e;
                    assertThat(ve.code()).isEqualTo("DECISION_NOT_AUTHORIZED");
                });
    }

    @Test
    void distinctTradingAccountAndBrokerAccount_succeeds() {
        // Regression test: TradingAccount UUID and BrokerAccount UUID are distinct
        // domain identities. Execution must succeed when all ownership/consistency
        // rules are satisfied, even though tradingAccountId != brokerAccountId.
        RiskPersistence.StoredEvaluation evaluation = storedEvaluation("COMPLETED", "APPROVED");
        TradePlanRiskPort.Snapshot plan = marketPlan();

        BrokerAccount brokerAccount = mock(BrokerAccount.class);
        when(brokerAccount.ownerId()).thenReturn(initiatorId);

        ExecutionIntent intent = mock(ExecutionIntent.class);

        when(riskPersistence.evaluationById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(tradePlans.load(tradePlanId, 3)).thenReturn(plan);
        when(tradePlans.prepareForExecution(tradePlanId, 3, evaluationId)).thenReturn(plan);
        when(riskPersistence.configuration(tradingAccountId))
                .thenReturn(Optional.of(new RiskPersistence.AccountConfiguration(
                        tradingAccountId, brokerAccountId, "UTC", "USD", null)));
        when(brokerAccounts.findByIdAndOwnerId(brokerAccountId, initiatorId))
                .thenReturn(Optional.of(brokerAccount));
        when(intentCreation.create(any(CreateExecutionIntentCommand.class))).thenReturn(intent);

        ExecutionIntent result = service.validateAndCreate(command());

        assertThat(result).isNotNull();
        verify(lifecycle).validate(intent, now);
        // Verify that tradingAccountId (from evaluation/plan) != brokerAccountId (resolved)
        assertThat(tradingAccountId).isNotEqualTo(brokerAccountId);
    }

    @Test
    void tradingAccountMismatch_throws409() {
        // Step 10: evaluation.accountId() must match plan.tradingAccountId()
        UUID mismatchedAccountId = UUID.randomUUID();
        RiskPersistence.StoredEvaluation evaluation = new RiskPersistence.StoredEvaluation(
                evaluationId, tradePlanId, 3, mismatchedAccountId, "COMPLETED", "APPROVED",
                riskResponse());

        BrokerAccount brokerAccount = mock(BrokerAccount.class);
        when(brokerAccount.ownerId()).thenReturn(initiatorId);

        when(riskPersistence.evaluationById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(tradePlans.load(tradePlanId, 3)).thenReturn(marketPlan());
        when(tradePlans.prepareForExecution(tradePlanId, 3, evaluationId)).thenReturn(marketPlan());
        when(riskPersistence.configuration(tradingAccountId))
                .thenReturn(Optional.of(new RiskPersistence.AccountConfiguration(
                        tradingAccountId, brokerAccountId, "UTC", "USD", null)));
        when(brokerAccounts.findByIdAndOwnerId(brokerAccountId, initiatorId))
                .thenReturn(Optional.of(brokerAccount));

        assertThatThrownBy(() -> service.validateAndCreate(command()))
                .isInstanceOf(ExecutionValidationException.class)
                .satisfies(e -> {
                    var ve = (ExecutionValidationException) e;
                    assertThat(ve.code()).isEqualTo("TRADING_ACCOUNT_MISMATCH");
                });
    }

    @Test
    void accountMonitoringEvaluationCannotAuthorizeExecution() {
        RiskPersistence.StoredEvaluation evaluation = new RiskPersistence.StoredEvaluation(
                evaluationId, null, null, tradingAccountId, "COMPLETED", "APPROVED", null,
                "ACCOUNT_MONITORING");
        when(riskPersistence.evaluationById(evaluationId)).thenReturn(Optional.of(evaluation));

        assertThatThrownBy(() -> service.validateAndCreate(command()))
                .isInstanceOf(ExecutionValidationException.class)
                .satisfies(e -> {
                    var validation = (ExecutionValidationException) e;
                    assertThat(validation.code()).isEqualTo("EVALUATION_MODE_NOT_AUTHORIZED");
                });
    }

    @Test
    void brokerAccountForbidden_throws403() {
        when(riskPersistence.evaluationById(evaluationId))
                .thenReturn(Optional.of(storedEvaluation("COMPLETED", "APPROVED")));
        when(tradePlans.load(tradePlanId, 3)).thenReturn(marketPlan());
        when(tradePlans.prepareForExecution(tradePlanId, 3, evaluationId)).thenReturn(marketPlan());
        when(riskPersistence.configuration(tradingAccountId))
                .thenReturn(Optional.of(new RiskPersistence.AccountConfiguration(
                        tradingAccountId, brokerAccountId, "UTC", "USD", null)));
        when(brokerAccounts.findByIdAndOwnerId(brokerAccountId, initiatorId))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.validateAndCreate(command()))
                .isInstanceOf(ExecutionValidationException.class)
                .satisfies(e -> {
                    var ve = (ExecutionValidationException) e;
                    assertThat(ve.code()).isEqualTo("BROKER_ACCOUNT_FORBIDDEN");
                });
    }

    @Test
    void limitEntryIntent_requiresPrice() {
        assertThatThrownBy(() -> new EntryIntent(EntryIntent.OrderType.LIMIT, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void limitEntryIntent_withPrice_succeeds() {
        EntryIntent intent = new EntryIntent(EntryIntent.OrderType.LIMIT, new BigDecimal("50000"));
        assertThat(intent.orderType()).isEqualTo(EntryIntent.OrderType.LIMIT);
        assertThat(intent.price()).isEqualByComparingTo(new BigDecimal("50000"));
    }

    @Test
    void stopEntryIntent_rejectedDuringDerivation() {
        RiskPersistence.StoredEvaluation evaluation = storedEvaluation("COMPLETED", "APPROVED");
        TradePlanRiskPort.Snapshot plan = stopPlan();

        BrokerAccount brokerAccount = mock(BrokerAccount.class);
        when(brokerAccount.ownerId()).thenReturn(initiatorId);

        when(riskPersistence.evaluationById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(tradePlans.load(tradePlanId, 3)).thenReturn(plan);
        when(tradePlans.prepareForExecution(tradePlanId, 3, evaluationId)).thenReturn(plan);
        when(riskPersistence.configuration(tradingAccountId))
                .thenReturn(Optional.of(new RiskPersistence.AccountConfiguration(
                        tradingAccountId, brokerAccountId, "UTC", "USD", null)));
        when(brokerAccounts.findByIdAndOwnerId(brokerAccountId, initiatorId))
                .thenReturn(Optional.of(brokerAccount));

        assertThatThrownBy(() -> service.validateAndCreate(command()))
                .isInstanceOf(ExecutionValidationException.class)
                .satisfies(e -> {
                    var ve = (ExecutionValidationException) e;
                    assertThat(ve.code()).isEqualTo("UNSUPPORTED_ENTRY_INTENT");
                });
    }

    // --- helpers ---

    private ValidateAndCreateCommand command() {
        return new ValidateAndCreateCommand(
                initiatorId, tradePlanId, 3, evaluationId, brokerAccountId,
                new IdempotencyKey("key-1"), expiresAt);
    }

    private RiskPersistence.StoredEvaluation storedEvaluation(String status, String decision) {
        return new RiskPersistence.StoredEvaluation(
                evaluationId, tradePlanId, 3, tradingAccountId, status, decision, riskResponse());
    }

    private RiskEvaluationModels.Response riskResponse() {
        return new RiskEvaluationModels.Response(
                evaluationId, tradePlanId, 3, tradingAccountId, "COMPLETED", "APPROVED",
                true, List.of(), List.of(), Map.of(), now, null);
    }

    private TradePlanRiskPort.Snapshot marketPlan() {
        EntryIntent entryIntent = new EntryIntent(EntryIntent.OrderType.MARKET, null);
        return new TradePlanRiskPort.Snapshot(
                tradePlanId, 3, "ACCEPTED", now,
                UUID.randomUUID(), 1, now, initiatorId, tradingAccountId, "USD",
                UUID.randomUUID(), 1, UUID.randomUUID(), 1,
                 "ETHUSD", "LONG", entryIntent, new BigDecimal("90"), new BigDecimal("120"),
                BigDecimal.ONE, new BigDecimal("1000"), new BigDecimal("100"),
                "USD", "{}");
    }

    private TradePlanRiskPort.Snapshot stopPlan() {
        EntryIntent entryIntent = new EntryIntent(EntryIntent.OrderType.STOP, new BigDecimal("49000"));
        return new TradePlanRiskPort.Snapshot(
                tradePlanId, 3, "ACCEPTED", now,
                UUID.randomUUID(), 1, now, initiatorId, tradingAccountId, "USD",
                UUID.randomUUID(), 1, UUID.randomUUID(), 1,
                 "BTCUSD", "LONG", entryIntent, new BigDecimal("48000"), new BigDecimal("51000"),
                BigDecimal.ONE, new BigDecimal("50000"), new BigDecimal("1000"),
                "USD", "{}");
    }
}
