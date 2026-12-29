package com.hope.trading.market_intelligence.application.watch;

import com.hope.trading.market_intelligence.application.reading.MarketComparison.SituationType;
import com.hope.trading.market_intelligence.application.watch.WatchReading.Problem;
import com.hope.trading.market_intelligence.domain.trendcontext.SwingType;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendDirection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What appeared on the watched markets after {@code from} and until {@code until} (Story 0280). The next question can
 * start at {@code until}: nothing is repeated or lost.
 */
public record MarketWatch(
        boolean on, Instant from, Instant until, Rules rules, List<Market> markets,
        List<Situation> newSituations, int olderNewSituationsLeftOut, List<Situation> alreadyPresent
) {
    /** Nobody measured whether these situations come before a gain. */
    public record Rules(long readingEveryMinutes, long sameSituationReturnsAfterHours,
                        boolean measuredOnPastResults) { }

    /** The periods that were not fully read. In them, a situation could come and go unseen. */
    public record Market(UUID marketId, String symbol, Instant lastFullReadingAt, List<NotWatched> notWatched,
                         int olderPeriodsLeftOut) { }

    /** Without a reason, Trading OS was not running or not watching. */
    public record NotWatched(Instant from, Instant until, Set<Problem> reasons, Set<String> timeframes) { }

    /**
     * It appeared after absentAt, at appearedAt at the latest. Without absentAt, it was there at the first reading.
     * Without endedAt, it was present at lastSeenAt. The price is the one of the appearance.
     */
    public record Situation(UUID marketId, String symbol, SituationType type, List<String> intervals,
                            TrendDirection direction, BigDecimal levelPrice, SwingType levelType, Instant levelAt,
                            BigDecimal price, Instant absentAt, Instant appearedAt, Instant lastSeenAt,
                            Instant endedAt) { }
}
