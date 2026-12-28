package com.hope.trading.trading_core.challenge.application;

public class ChallengeConflictException extends IllegalStateException {
    private final String code;

    public ChallengeConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() { return code; }
}
