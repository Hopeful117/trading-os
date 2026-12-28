package com.hope.trading.trading_core.agent.application;

public class AgentLifecycleException extends RuntimeException {
    private final String code;

    public AgentLifecycleException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() { return code; }
}
