package com.hope.trading.trading_core.positionclose.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.UUID;

public final class PositionCloseCommand {
    /** Longer than any call to the broker: a request still SUBMITTED after it was interrupted. */
    static final Duration INTERRUPTED_AFTER = Duration.ofMinutes(2);

    public final UUID id;
    public final UUID accountId;
    public final UUID brokerAccountId;
    public final String brokerPositionReference;
    public final String resolvedMutationScope;
    public final BigDecimal closeQuantity;
    public final BigDecimal remainingQuantity;
    public final String idempotencyKey;
    public final PositionCloseStatus status;
    public final ReconciliationCloseResult reconciliationResult;
    public final String externalOrderId;
    public final String failureReason;
    public final Instant createdAt;
    public final Instant updatedAt;
    public final long version;
    /** When the close was last known to be on its way to the broker; null before the first attempt. */
    public final Instant attemptedAt;

    public PositionCloseCommand(UUID id, UUID accountId, UUID brokerAccountId, String brokerPositionReference,
            String resolvedMutationScope, String idempotencyKey, PositionCloseStatus status,
            ReconciliationCloseResult reconciliationResult, String externalOrderId, String failureReason,
            Instant createdAt, Instant updatedAt, long version) {
        this(id, accountId, brokerAccountId, brokerPositionReference, resolvedMutationScope, null, null,
                idempotencyKey, status, reconciliationResult, externalOrderId, failureReason,
                createdAt, updatedAt, version);
    }

    public PositionCloseCommand(UUID id, UUID accountId, UUID brokerAccountId, String brokerPositionReference,
            String resolvedMutationScope, BigDecimal closeQuantity, BigDecimal remainingQuantity,
            String idempotencyKey, PositionCloseStatus status,
            ReconciliationCloseResult reconciliationResult, String externalOrderId, String failureReason,
            Instant createdAt, Instant updatedAt, long version) {
        this(id, accountId, brokerAccountId, brokerPositionReference, resolvedMutationScope, closeQuantity,
                remainingQuantity, idempotencyKey, status, reconciliationResult, externalOrderId, failureReason,
                createdAt, updatedAt, version, null);
    }

    public PositionCloseCommand(UUID id, UUID accountId, UUID brokerAccountId, String brokerPositionReference,
            String resolvedMutationScope, BigDecimal closeQuantity, BigDecimal remainingQuantity,
            String idempotencyKey, PositionCloseStatus status,
            ReconciliationCloseResult reconciliationResult, String externalOrderId, String failureReason,
            Instant createdAt, Instant updatedAt, long version, Instant attemptedAt) {
        this.id = id;
        this.accountId = accountId;
        this.brokerAccountId = brokerAccountId;
        this.brokerPositionReference = brokerPositionReference;
        this.resolvedMutationScope = resolvedMutationScope;
        this.closeQuantity = closeQuantity;
        this.remainingQuantity = remainingQuantity;
        this.idempotencyKey = idempotencyKey;
        this.status = status;
        this.reconciliationResult = reconciliationResult;
        this.externalOrderId = externalOrderId;
        this.failureReason = failureReason;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.version = version;
        this.attemptedAt = attemptedAt;
    }

    public boolean isActive() {
        return status == PositionCloseStatus.CREATED || status == PositionCloseStatus.SUBMITTED
                || status == PositionCloseStatus.ACKNOWLEDGED || status == PositionCloseStatus.UNKNOWN;
    }

    public boolean isTerminal() {
        return !isActive();
    }

    public boolean isReconcilable() {
        return status == PositionCloseStatus.ACKNOWLEDGED || status == PositionCloseStatus.UNKNOWN;
    }

    /** A request left SUBMITTED by a crash has no recorded result, so it can be checked too. */
    public boolean isReconcilable(Instant now) {
        return isReconcilable() || status == PositionCloseStatus.SUBMITTED && attemptedAt != null
                && !now.isBefore(attemptedAt.plus(INTERRUPTED_AFTER));
    }
}
