package com.hope.trading.trading_core.broker.synchronization;

public enum AutomaticSynchronizationOutcome {
    STARTED,
    SUCCEEDED,
    /** The broker service refused it because of a recent or running synchronization. */
    DEFERRED,
    DAILY_LIMIT_REACHED,
    /** Only a new connection of the account by its owner can succeed. */
    AUTHORIZATION_REQUIRED,
    FAILED
}
