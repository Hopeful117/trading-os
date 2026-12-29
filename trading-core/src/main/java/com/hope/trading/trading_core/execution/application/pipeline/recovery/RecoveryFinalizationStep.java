package com.hope.trading.trading_core.execution.application.pipeline.recovery;

import com.hope.trading.trading_core.execution.application.port.*;
import com.hope.trading.trading_core.execution.application.service.TradeOutcomeService;
import com.hope.trading.trading_core.execution.domain.aggregate.*;
import com.hope.trading.trading_core.execution.domain.event.ExecutionEvent;
import com.hope.trading.trading_core.execution.domain.model.ExecutionPurpose;
import com.hope.trading.trading_core.execution.domain.repository.*;
import com.hope.trading.trading_core.execution.domain.service.RecoveryStrategyService.RecoveryStrategy;
import com.hope.trading.trading_core.execution.domain.valueobject.*;
import java.util.Objects;

public final class RecoveryFinalizationStep {
    private final ExecutionIntentRepositoryPort intents;
    private final ExecutionAttemptRepositoryPort attempts;
    private final BrokerOrderRepositoryPort orders;
    private final ExecutionIdGenerator ids;
    private final TradeOutcomeService outcomes;
    public RecoveryFinalizationStep(ExecutionIntentRepositoryPort intents,
            ExecutionAttemptRepositoryPort attempts, BrokerOrderRepositoryPort orders,
            ExecutionIdGenerator ids, TradeOutcomeService outcomes) {
        this.intents = Objects.requireNonNull(intents); this.attempts = Objects.requireNonNull(attempts);
        this.orders = Objects.requireNonNull(orders); this.ids = Objects.requireNonNull(ids);
        this.outcomes = Objects.requireNonNull(outcomes);
    }
    public void execute(RecoveryPipelineContext context) {
        if (context.strategy() == RecoveryStrategy.IGNORE
                || context.strategy() == RecoveryStrategy.NONE) return;
        ExecutionIntent intent = context.intent();
        if (intent.status() != ExecutionStatus.RECONCILIATION_IN_PROGRESS) {
            intent.transition(ExecutionStatus.RECONCILIATION_IN_PROGRESS, context.now());
        }
        normalizeAttempt(context);
        switch (context.reconciliation()) {
            case BrokerExecutionPort.ReconciledOrder result -> {
                String resultCode = "ORDER_" + result.status().name();
                if (result.status().terminal()) {
                    context.attempt().reconcile(result.correlationId(), resultCode, context.now());
                } else {
                    context.attempt().observeNonTerminal(result.correlationId(), resultCode, context.now());
                }
                clearActive(intent, context);
                BrokerOrder existing = orders.findByIntentId(intent.id()).orElse(null);
                BrokerOrder order = BrokerOrder.rehydrate(existing == null ? ids.nextBrokerOrderId() : existing.id(),
                        intent.id(), context.attempt().id(), result.externalOrderId(),
                        result.status(), existing == null ? java.util.List.of() : existing.fills(),
                        existing == null ? context.now() : existing.createdAt(), context.now(),
                        existing == null ? 0 : existing.version());
                orders.save(order);
                intent.addEvent(new ExecutionEvent.BrokerOrderLinked(
                        intent.id(), order.id(), context.now()));
                switch (result.status()) {
                    case FILLED -> {
                        intent.transition(ExecutionStatus.COMPLETED, context.now());
                        intent.addEvent(new ExecutionEvent.BrokerOrderFilled(intent.id(), order.id(), context.now()));
                        intent.addEvent(new ExecutionEvent.ExecutionRecoveryCompleted(intent.id(), context.now()));
                    }
                    case REJECTED -> {
                        intent.transition(ExecutionStatus.FAILED, context.now());
                        intent.addEvent(new ExecutionEvent.BrokerOrderRejected(intent.id(), order.id(), resultCode, context.now()));
                        intent.addEvent(new ExecutionEvent.ExecutionRecoveryCompleted(intent.id(), context.now()));
                    }
                    case CANCELLED -> {
                        intent.transition(ExecutionStatus.FAILED, context.now());
                        intent.addEvent(new ExecutionEvent.BrokerOrderCancelled(intent.id(), order.id(), context.now()));
                        intent.addEvent(new ExecutionEvent.ExecutionRecoveryCompleted(intent.id(), context.now()));
                    }
                    case ACKNOWLEDGED, PARTIALLY_FILLED, UNKNOWN -> {
                        intent.transition(ExecutionStatus.RECOVERY_BLOCKED, context.now());
                        intent.addEvent(new ExecutionEvent.ExecutionRecoveryBlocked(intent.id(), resultCode, context.now()));
                    }
                }
            }
            case BrokerExecutionPort.ConfirmedAbsent ignored -> {
                context.attempt().reconcile(null, "ORDER_CONFIRMED_ABSENT", context.now());
                clearActive(intent, context);
                intent.transition(ExecutionStatus.VALIDATED, context.now());
                intent.addEvent(new ExecutionEvent.ExecutionRecoveryCompleted(
                        intent.id(), context.now()));
            }
            case BrokerExecutionPort.Inconsistent inconsistent -> {
                intent.transition(ExecutionStatus.RECOVERY_BLOCKED, context.now());
                intent.addEvent(new ExecutionEvent.ExecutionRecoveryBlocked(
                        intent.id(), inconsistent.reasonCode(), context.now()));
            }
        }
        attempts.save(context.attempt()); intents.save(intent);
        // Like an order accepted at once, so that the decision history does not miss it.
        if (intent.status() == ExecutionStatus.COMPLETED && intent.purpose() == ExecutionPurpose.ENTRY) {
            orders.findByIntentId(intent.id())
                    .ifPresent(order -> outcomes.acknowledge(intent, order, context.now()));
        }
    }
    private void normalizeAttempt(RecoveryPipelineContext context) {
        if (context.attempt().status() == AttemptStatus.STARTED) {
            context.attempt().markUnknown(context.now());
        } else if (context.attempt().status() == AttemptStatus.TIMED_OUT) {
            context.attempt().markUnknown(context.now());
        }
    }
    private void clearActive(ExecutionIntent intent, RecoveryPipelineContext context) {
        if (intent.activeAttemptId().isPresent()) {
            intent.clearActiveAttempt(context.attempt().id(), context.now());
        }
    }
}
