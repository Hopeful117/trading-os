package com.hope.trading.trading_core.execution.domain.exception;

import java.util.Optional;

public class InvalidExecutionStateException extends RuntimeException {
    private final ExecutionRefusal refusal;

    /** Without a refusal, nothing proves that no order was sent. */
    public InvalidExecutionStateException(String message) { this(null, message); }

    public InvalidExecutionStateException(ExecutionRefusal refusal, String message) {
        super(message);
        this.refusal = refusal;
    }

    public Optional<ExecutionRefusal> refusal() { return Optional.ofNullable(refusal); }
}
