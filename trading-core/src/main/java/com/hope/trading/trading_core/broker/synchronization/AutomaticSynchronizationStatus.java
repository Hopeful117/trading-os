package com.hope.trading.trading_core.broker.synchronization;

import java.time.Instant;
import java.util.UUID;

/**
 * @param state  ACTIVE, PAUSED or DISABLED
 * @param reason why the synchronization is paused or did not succeed last time, otherwise null
 * @param pendingReading an accepted order or close that the account facts do not show yet, otherwise null
 */
public record AutomaticSynchronizationStatus(
        UUID brokerAccountId,
        String state,
        String reason,
        Instant lastSynchronizedAt,
        Instant nextSynchronizationAt,
        PendingReading pendingReading) {

    public enum Cause { ORDER, CLOSE }

    /**
     * @param acceptedAt when the broker accepted it
     * @param expectedAt when the account should be read, or null when no reading is planned
     */
    public record PendingReading(Cause cause, Instant acceptedAt, Instant expectedAt) {
    }
}
