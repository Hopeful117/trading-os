package com.hope.trading.trading_core.broker.synchronization;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** The last automatic synchronization tried for a broker account. */
@Entity
@Table(name = "broker_account_automatic_synchronization")
public class AutomaticSynchronizationAttempt {
    @Id
    private UUID brokerAccountId;
    @Column(nullable = false)
    private Instant lastAttemptAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private AutomaticSynchronizationOutcome lastOutcome;

    protected AutomaticSynchronizationAttempt() {
    }

    public AutomaticSynchronizationAttempt(UUID brokerAccountId, Instant attemptedAt,
                                           AutomaticSynchronizationOutcome outcome) {
        this.brokerAccountId = Objects.requireNonNull(brokerAccountId, "brokerAccountId is required");
        this.lastAttemptAt = Objects.requireNonNull(attemptedAt, "attemptedAt is required");
        this.lastOutcome = Objects.requireNonNull(outcome, "outcome is required");
    }

    public Instant lastAttemptAt() { return lastAttemptAt; }
    public AutomaticSynchronizationOutcome lastOutcome() { return lastOutcome; }
}
