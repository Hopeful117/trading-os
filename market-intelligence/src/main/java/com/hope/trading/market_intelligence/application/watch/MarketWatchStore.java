package com.hope.trading.market_intelligence.application.watch;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MarketWatchStore {
    /** The situations still open, and those seen at this time or later. */
    List<WatchedSituation> openOrSeenSince(UUID marketId, Instant since);

    /** From the oldest to the newest. */
    List<WatchReading> readings(String provider, String symbol, Instant since);

    /** The last attempt, or the last one that read the whole market. */
    Optional<WatchReading> lastReading(String provider, String symbol, boolean full);

    /** The reading and its situations are kept together or not at all. */
    void save(String provider, WatchReading reading, List<WatchedSituation> situations);

    void deleteBefore(Instant limit);
}
