package com.hope.trading.market_intelligence.application.watch;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** One attempt to read one market. Without a problem, the whole market was read. */
public record WatchReading(String symbol, UUID marketId, Instant readAt, Problem problem,
                           Set<String> unusableIntervals) {
    public enum Problem {
        CATALOGUE_UNAVAILABLE, UNKNOWN_MARKET, AMBIGUOUS_MARKET, CANDLES_UNAVAILABLE, OLD_OR_MISSING_DATA,
        /** Only some timeframes were read. */
        PARTLY_OLD_OR_MISSING_DATA
    }

    /** True when the market was read well enough to know if a situation on these timeframes was there. */
    boolean covers(Set<String> intervals) {
        return (problem == null || problem == Problem.PARTLY_OLD_OR_MISSING_DATA)
                && unusableIntervals.stream().noneMatch(intervals::contains);
    }
}
