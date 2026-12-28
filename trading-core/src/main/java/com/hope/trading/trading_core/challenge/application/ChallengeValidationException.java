package com.hope.trading.trading_core.challenge.application;

public class ChallengeValidationException extends IllegalArgumentException {
    private final String code;

    public ChallengeValidationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() { return code; }
}
