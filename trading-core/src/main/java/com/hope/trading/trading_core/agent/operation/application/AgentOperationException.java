package com.hope.trading.trading_core.agent.operation.application;
public class AgentOperationException extends RuntimeException {
    private final int status;
    private final String detail;
    public AgentOperationException(int status, String message) { this(status, message, message); }
    /** The message is the stable code; the detail is a sentence for the reader, without private data. */
    public AgentOperationException(int status, String code, String detail) { super(code); this.status = status; this.detail = detail; }
    public String detail() { return detail; }
    public int status() { return status; }
}
