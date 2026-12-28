package com.hope.trading.trading_core.dashboard.service;

import java.time.Instant;

/** The last snapshot has no position, but it is too old to prove that none is open now. */
public class EmptyPositionSnapshotTooOldException extends RuntimeException {
    private final Instant observedAt;
    private final boolean late;

    public EmptyPositionSnapshotTooOldException(Instant observedAt, boolean late) {
        super("POSITION_SNAPSHOT_TOO_OLD");
        this.observedAt = observedAt;
        this.late = late;
    }

    public Instant observedAt() {
        return observedAt;
    }

    /** Whether a newer automatic synchronization should already exist. */
    public boolean late() {
        return late;
    }
}
