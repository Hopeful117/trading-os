package com.hope.trading.trading_core.broker.synchronization;

import java.time.Instant;
import java.util.UUID;

/**
 * @param state  ACTIVE, PAUSED or DISABLED
 * @param reason why the synchronization is paused or did not succeed last time, otherwise null
 */
public record AutomaticSynchronizationStatus(
        UUID brokerAccountId,
        String state,
        String reason,
        Instant lastSynchronizedAt,
        Instant nextSynchronizationAt) {
}
