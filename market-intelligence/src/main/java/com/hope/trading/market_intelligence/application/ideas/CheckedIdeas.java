package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Origin;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Result;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The ideas of one trader since a date, the newest first, with what happened next (Story 0297). */
public record CheckedIdeas(Instant since, Rules rules, List<Summary> byOrigin, List<Idea> ideas, int olderIdeasLeftOut) {
    /** The spread of the check is counted for the whole life of the idea. */
    public record Rules(long longestLifeHours, long revisedWithinMinutes, int finishedIdeasForAnAverage,
                        boolean commissionsIncluded, boolean overnightFeesIncluded, boolean widerSpreadsIncluded) { }

    /**
     * Revised ideas are in no other number. An idea is finished after a stop, a target or the end of its time. The
     * average is absent when too few ideas are finished.
     */
    public record Summary(Origin origin, int revised, int waiting, int finished, int stops, int firstTargets,
                          int closedAfterTime, int entryNotReached, int notMeasurable, BigDecimal averageR) { }

    /** Without a result, the idea is not over yet, or was not measured yet. */
    public record Idea(UUID ideaId, Origin origin, UUID marketId, String symbol, Instant checkedAt, Instant endsAt,
                       TradeDirection direction, EntryType entryType, BigDecimal entryPrice, BigDecimal stopLoss,
                       List<BigDecimal> targets, BigDecimal spread, BigDecimal usualSpreadAhead, boolean revised,
                       Result result) { }
}
