package com.hope.trading.trading_core.positionclose.api.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record PositionCloseResponse(
    String commandId,
    String status,
    String externalOrderId,
    String failureReason,
    /** The reason in French; {@code failureReason} keeps the code. */
    String failureDetail,
    String resolvedMutationScope,
    String reconciliationResult,
    BigDecimal remainingQuantity,
    /** The position to close, as the broker names it. */
    String brokerPositionReference,
    Instant requestedAt
) {}
