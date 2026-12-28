package com.hope.trading.trading_core.agent.operation.application;

import com.hope.trading.trading_core.api.NextStep;
import com.hope.trading.trading_core.api.Refusals;

public class AgentOperationException extends RuntimeException {
    private final int status;
    private final String detail;
    /** The message is the stable code. Its sentence and its next step come from the shared list (ADR-108). */
    public AgentOperationException(int status, String code) { this(status, code, Refusals.sentence(code)); }
    /** With a sentence that holds the values of this refusal, without private data. */
    public AgentOperationException(int status, String code, String detail) { super(code); this.status = status; this.detail = detail; }
    public String detail() { return detail; }
    public NextStep nextStep() { return Refusals.nextStep(getMessage(), status); }
    public int status() { return status; }
}
