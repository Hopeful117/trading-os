package com.hope.trading.trading_core.positionfollowup;

import com.hope.trading.trading_core.ideaoverlap.IdeaOverlap.Direction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The open positions compared with their markets (Story 0283). Facts only: no advice, and nothing stores it. */
public record PositionFollowUp(
        Instant positionsObservedAt,
        List<Position> positions,
        Announcements announcements,
        List<Cost> costsNotIncluded
) {
    public enum Cost { COMMISSION, OVERNIGHT_FEES, SLIPPAGE }

    /** Without a price, the reason says why, and only the facts of the broker are present. */
    public record Position(
            String positionId,
            UUID marketId,
            String symbol,
            Direction direction,
            BigDecimal quantity,
            BigDecimal entryPrice,
            Instant openedAt,
            String reason,
            ClosePrice closePrice,
            BigDecimal moveSinceEntry,
            Protection stopLoss,
            Protection target,
            BigDecimal remainingRewardRisk,
            List<Timeframe> timeframes,
            DayAndWeek dayAndWeek
    ) { }

    public enum PriceSource { BID, ASK, LAST_TRADE, MIDDLE_OF_BID_AND_ASK, LAST_CLOSED_CANDLE }

    /** The price at which the position would close now: the bid for a buy, the ask for a sell. */
    public record ClosePrice(BigDecimal price, PriceSource source, Instant observedAt, long ageSeconds) { }

    public enum ProtectionStatus {
        SET,
        /** The position has none. */
        MISSING,
        /** The broker data does not say whether there is one. */
        UNKNOWN,
        /** The price is already on it or beyond: the position may be closed since the broker data. */
        PASSED
    }

    /** The distance is from the close price. It is absent without a price, or when the price has passed. */
    public record Protection(ProtectionStatus status, BigDecimal price, BigDecimal distance,
                             Boolean atOrBeyondEntry) { }

    public enum TrendRelation { WITH_POSITION, AGAINST_POSITION, NO_CLEAR_TREND, UNKNOWN }

    /** Distances in ATR of this timeframe. A gain is positive in {@code moveSinceEntryInAtr}. */
    public record Timeframe(String interval, String status, TrendRelation trend, BigDecimal atr,
                            BigDecimal moveSinceEntryInAtr, BigDecimal stopDistanceInAtr,
                            BigDecimal targetDistanceInAtr, List<Level> levelsBeforeStop,
                            List<Level> levelsBeforeTarget) { }

    /** The distance is from the close price. */
    public record Level(String type, BigDecimal price, Instant at, boolean protectedLevel, BigDecimal distance,
                        BigDecimal distanceInAtr) { }

    public record DayAndWeek(String status, List<Reference> beforeStop, List<Reference> beforeTarget) { }

    public record Reference(String type, BigDecimal price, BigDecimal distance) { }

    /** With a problem, nothing is known: the empty list never means that no announcement is due. */
    public record Announcements(String problem, Instant until, List<OpenMarketsClient.Announcement> list,
                                List<OpenMarketsClient.Source> sources, List<String> uncoveredCurrencies) { }
}
