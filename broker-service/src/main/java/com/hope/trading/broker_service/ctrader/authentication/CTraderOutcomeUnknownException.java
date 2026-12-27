package com.hope.trading.broker_service.ctrader.authentication;

/**
 * A mutation was sent, or may have been sent, and cTrader's decision is not known.
 * Every other {@link CTraderAuthenticationException} raised by a mutation means that
 * the provider refused it or that it was never sent.
 */
public class CTraderOutcomeUnknownException extends CTraderAuthenticationException {
    public CTraderOutcomeUnknownException(String message) {
        super(message);
    }

    public CTraderOutcomeUnknownException(String message, Throwable cause) {
        super(message, cause);
    }
}
