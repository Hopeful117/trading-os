package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.domain.trendcontext.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Facts calculated from the past prices of one market (Story 0274). It suggests no trade and nothing stores it. */
public record MarketReading(
        UUID marketId,
        String provider,
        String symbol,
        Instant readAt,
        ReferencePrice referencePrice,
        TrendTimeframeAlignment alignment,
        List<Contradiction> contradictions,
        List<Timeframe> timeframes,
        DayAndWeek dayAndWeek
) {
    public enum PriceSource { LAST_TRADE, MIDDLE_OF_BID_AND_ASK, LAST_CLOSED_CANDLE }

    public enum TimeframeStatus {
        AVAILABLE,
        /** The last finished candle is too old, for example while the market is closed. */
        STALE,
        /** Too few candles: some values are missing. */
        INSUFFICIENT_HISTORY,
        /** The provider returned no candle. */
        MISSING,
        /** The candles could not be read. */
        UNAVAILABLE
    }

    public enum PricePosition { ABOVE, AT, BELOW }

    /** Bid and ask are absent when the price comes from a candle. */
    public record ReferencePrice(BigDecimal price, PriceSource source, BigDecimal bid, BigDecimal ask,
                                 Instant observedAt, long ageSeconds) { }

    public record Contradiction(String code, String message) { }

    /** Without candles, only the interval and the status are present. */
    public record Timeframe(
            String interval,
            TimeframeStatus status,
            int candles,
            Instant lastCandleClose,
            TrendDirection direction,
            TrendRegime regime,
            TrendPhase phase,
            SwingRelation lastHighs,
            SwingRelation lastLows,
            Average average,
            Atr atr,
            StructureBreak structureBreak,
            List<Level> levelsAbove,
            List<Level> levelsBelow,
            int fartherLevelsNotShown
    ) { }

    /** Distances are positive when the reference price is above the average. */
    public record Average(int period, BigDecimal value, PricePosition pricePosition, BigDecimal distance,
                          BigDecimal distanceInAtr, TrendEmaSlope slope) { }

    public record Atr(int period, BigDecimal value, BigDecimal ratioToUsual, boolean abnormal) { }

    /** Reclaimed when a later finished candle closed back on the other side of the level, or on it. */
    public record StructureBreak(BreakStatus status, BigDecimal level, Instant at, boolean reclaimed) { }

    /** Distances are positive when the level is above the reference price. */
    public record Level(SwingType type, BigDecimal price, Instant at, boolean protectedLevel,
                        BigDecimal distance, BigDecimal distanceInAtr) { }
}
