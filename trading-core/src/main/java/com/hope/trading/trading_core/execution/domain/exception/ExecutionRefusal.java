package com.hope.trading.trading_core.execution.domain.exception;

/** Stable codes of the refusals raised before a request sends any order to the broker. */
public enum ExecutionRefusal {
    MARKET_CLOSED,
    MARKET_STATE_UNKNOWN,
    MARKET_AMBIGUOUS,
    RISK_APPROVAL_REQUIRED,
    CHALLENGE_REFUSED,
    EXECUTION_EXPIRED,
    EXECUTION_ALREADY_EXISTS,
    EXECUTION_FINISHED,
    EXECUTION_NOT_RETRYABLE,
    RECONCILIATION_REQUIRED
}
