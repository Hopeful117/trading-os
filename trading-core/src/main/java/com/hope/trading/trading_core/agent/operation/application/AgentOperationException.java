package com.hope.trading.trading_core.agent.operation.application;

import com.hope.trading.trading_core.api.NextStep;

public class AgentOperationException extends RuntimeException {
    private final int status;
    private final String detail;
    public AgentOperationException(int status, String message) { this(status, message, message); }
    /** The message is the stable code; the detail is a sentence for the reader, without private data. */
    public AgentOperationException(int status, String code, String detail) { super(code); this.status = status; this.detail = detail; }
    public String detail() { return detail; }
    /** What the reader can do about it (ADR-108). A code without its own step has the usual one of its status. */
    public NextStep nextStep() {
        return switch (getMessage()) {
            // The decision or the order may exist: only its status can tell.
            case "DECISION_OUTCOME_UNKNOWN", "EXECUTION_INTENT_NOT_FOUND", "EXECUTION_INTENT_MISMATCH" ->
                    NextStep.CHECK_OUTCOME;
            case "ACCOUNT_FACTS_TOO_OLD", "RECENT_PRICE_UNAVAILABLE", "PLANNED_RISK_UNAVAILABLE", "MARKET_NOT_TRADABLE",
                 "PLAN_PREPARATION_IN_PROGRESS", "IDEMPOTENCY_CONFLICT_RETRY" -> NextStep.RETRY_LATER;
            case "ACCOUNT_LIMITS_UNAVAILABLE", "MARKET_CONTRACT_UNAVAILABLE" ->
                    status >= 500 ? NextStep.RETRY_LATER : NextStep.ACT_FIRST;
            default -> switch (status) {
                case 400, 404, 422 -> NextStep.CORRECT_REQUEST;
                default -> status >= 500 ? NextStep.RETRY_LATER : NextStep.ACT_FIRST;
            };
        };
    }
    public int status() { return status; }
}
