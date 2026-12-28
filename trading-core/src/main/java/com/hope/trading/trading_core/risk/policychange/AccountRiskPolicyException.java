package com.hope.trading.trading_core.risk.policychange;

import org.springframework.http.HttpStatus;

public class AccountRiskPolicyException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    AccountRiskPolicyException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
}
