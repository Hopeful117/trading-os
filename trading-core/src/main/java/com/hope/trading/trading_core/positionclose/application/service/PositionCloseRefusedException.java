package com.hope.trading.trading_core.positionclose.application.service;

import org.springframework.http.HttpStatus;

/** A request about a close that stopped before anything was sent to the broker. */
public class PositionCloseRefusedException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    private PositionCloseRefusedException(HttpStatus status, String code, Throwable cause) {
        super(code, cause);
        this.status = status;
        this.code = code;
    }

    static PositionCloseRefusedException notOwned() {
        return new PositionCloseRefusedException(HttpStatus.FORBIDDEN, "POSITION_NOT_OWNED", null);
    }

    static PositionCloseRefusedException commandNotFound() {
        return new PositionCloseRefusedException(HttpStatus.NOT_FOUND, "POSITION_CLOSE_NOT_FOUND", null);
    }

    static PositionCloseRefusedException keyAlreadyUsed() {
        return new PositionCloseRefusedException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT", null);
    }

    static PositionCloseRefusedException notSent(Throwable cause) {
        return new PositionCloseRefusedException(HttpStatus.SERVICE_UNAVAILABLE, "POSITION_CLOSE_NOT_SENT", cause);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
