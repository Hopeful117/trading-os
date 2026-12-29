package com.hope.trading.trading_core.dashboard.service;

import com.hope.trading.trading_core.broker.dto.BrokerAccountSnapshotV2Dto;
import com.hope.trading.trading_core.broker.dto.SnapshotCollectionAvailability;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Refuses a cTrader snapshot that cannot prove which positions are open. */
@Slf4j
public final class CompletePositionSnapshot {
    /** An old empty snapshot does not prove that no position is open now. */
    private static final Duration EMPTY_SNAPSHOT_MAX_AGE = Duration.ofMinutes(5);
    private static final List<String> OMITTED_POSITION_REASONS = List.of(
            "SYMBOL_MAPPING_UNAVAILABLE", "POSITION_VOLUME_UNAVAILABLE", "POSITION_ENTRY_PRICE_UNAVAILABLE");

    private CompletePositionSnapshot() { }

    public static BrokerAccountSnapshotV2Dto require(BrokerAccountSnapshotV2Dto snapshot, UUID brokerAccountId,
                                                     Duration synchronizationInterval) {
        if (snapshot == null || !brokerAccountId.equals(snapshot.brokerAccountId())
                || snapshot.observedAt() == null || snapshot.positions() == null
                || snapshot.positionAvailability() == SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT
                || snapshot.positionAvailability() == SnapshotCollectionAvailability.TRUNCATED
                || omitsPositions(snapshot)) {
            log.warn("cTrader snapshot has no complete position list brokerAccountId={}", brokerAccountId);
            throw new PositionDataUnavailableException("Authoritative position data unavailable");
        }
        Instant tooOld = Instant.now().minus(EMPTY_SNAPSHOT_MAX_AGE);
        if (snapshot.positions().isEmpty() && snapshot.observedAt().isBefore(tooOld)) {
            throw new EmptyPositionSnapshotTooOldException(snapshot.observedAt(),
                    snapshot.observedAt().isBefore(tooOld.minus(synchronizationInterval)));
        }
        return snapshot;
    }

    /** Broker Service leaves out a position it cannot map and records why. */
    private static boolean omitsPositions(BrokerAccountSnapshotV2Dto snapshot) {
        return snapshot.unavailabilityReasons() != null && snapshot.unavailabilityReasons().stream()
                .anyMatch(reason -> reason != null && OMITTED_POSITION_REASONS.stream().anyMatch(reason::startsWith));
    }
}
