package com.hope.trading.broker_service.broker.domain.capability;

/** Who asked for an account snapshot. Automatic requests have a smaller daily allowance than the user's. */
public enum SnapshotTrigger {
    USER_REQUEST,
    AUTOMATIC
}
