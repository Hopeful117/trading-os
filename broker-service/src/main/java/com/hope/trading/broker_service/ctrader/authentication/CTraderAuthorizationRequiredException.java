package com.hope.trading.broker_service.ctrader.authentication;

/** The user has to connect the cTrader account again; repeating the request cannot succeed. */
public final class CTraderAuthorizationRequiredException extends CTraderAuthenticationException {
    public CTraderAuthorizationRequiredException(String message) {
        super(message);
    }
}
