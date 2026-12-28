package com.hope.trading.broker_service.ctrader.authentication;

/** The daily allowance of automatic synchronization is used; requests made by the user are still accepted. */
public final class CTraderAutomaticBudgetException extends CTraderSafetyException {
    public CTraderAutomaticBudgetException(String message) {
        super(message);
    }
}
