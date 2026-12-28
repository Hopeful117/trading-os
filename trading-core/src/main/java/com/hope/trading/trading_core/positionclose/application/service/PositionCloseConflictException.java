package com.hope.trading.trading_core.positionclose.application.service;

public class PositionCloseConflictException extends RuntimeException {
    public PositionCloseConflictException(String message) { super(message); }
}
