package com.hope.trading.trading_core.positionclose.domain.model;

public enum PositionCloseStatus {
    CREATED,
    SUBMITTED,
    ACKNOWLEDGED,
    REJECTED,
    UNKNOWN,
    CLOSED,
    PARTIALLY_CLOSED,
    NOT_SUBMITTED,
    /** The broker proved that the close was not executed and no longer can be. */
    NOT_EXECUTED,
    /** An older request for the same position, replaced by a newer one when only one became allowed. */
    SUPERSEDED
}
