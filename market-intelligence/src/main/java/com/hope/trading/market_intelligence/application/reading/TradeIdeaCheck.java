package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.application.forecast.AnnouncementCheck;
import com.hope.trading.market_intelligence.application.forecast.TouchChances;
import com.hope.trading.market_intelligence.application.reading.MarketReading.Atr;
import com.hope.trading.market_intelligence.application.reading.MarketReading.TimeframeStatus;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import com.hope.trading.market_intelligence.domain.trendcontext.SwingType;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendDirection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One trade idea compared with the market (Story 0275). It gives no verdict and nothing stores it.
 * Every distance is positive, except the one of a limit order from the current price.
 */
public record TradeIdeaCheck(
        UUID marketId,
        String provider,
        String symbol,
        Instant checkedAt,
        TradeDirection direction,
        EntryType entryType,
        BigDecimal entryPrice,
        CurrentPrice currentPrice,
        LimitOrder limitOrder,
        Spread spread,
        Stop stopLoss,
        List<Target> targets,
        List<Cost> costsNotIncluded,
        List<Timeframe> timeframes,
        DayAndWeekCheck dayAndWeek,
        SpreadAhead spreadAhead,
        ChancesInFourHours chancesInFourHours
) {
    /**
     * The chance out of 100 that each price is touched in about four hours (Story 0293). It gives no direction and does
     * not say which price is touched first. For a limit order, only the entry has a chance: its time is not known.
     * Without a forecast, only the reason is present.
     */
    public record ChancesInFourHours(String missingReason, Instant startsAt, Instant endsAt, Integer entry,
                                     Integer stopLoss, List<TargetChance> targets, TouchChances.Record trackRecord,
                                     AnnouncementCheck announcements) { }

    public record TargetChance(int target, int outOf100) { }

    /** A buyer pays the ask and a seller receives the bid. The last finished candle replaces an unknown price. */
    public enum PriceSource { ASK, BID, LAST_TRADE, LAST_CLOSED_CANDLE }

    public enum Cost { COMMISSION, OVERNIGHT_FEES }

    public enum TrendRelation { WITH_TREND, AGAINST_TREND, NO_CLEAR_TREND, UNKNOWN }

    public record CurrentPrice(BigDecimal price, PriceSource source, Instant observedAt, long ageSeconds) { }

    /** The distance is negative when the limit is below the current price. */
    public record LimitOrder(BigDecimal distanceFromCurrentPrice, boolean priceAlreadyPassed) { }

    public record Spread(BigDecimal value, BigDecimal percentOfStopDistance) { }

    public enum SpreadAheadStatus { AVAILABLE, FEW_DAYS_MEASURED, UNKNOWN }

    /**
     * The hour with the widest usual spread among the open hours of the next 24 (Story 0295). An hour that was never
     * measured is not counted in the measured hours, and could be wider. The warning is a fact about the distance of
     * the stop: it changes neither the risk result nor the approval of a trade.
     */
    public record SpreadAhead(SpreadAheadStatus status, int openHours, int measuredHours, Instant widestHourStart,
                              Integer daysMeasured, BigDecimal usualSpread, BigDecimal usualMaximum,
                              BigDecimal largestSeen, BigDecimal usualMaximumPercentOfStopDistance,
                              boolean warning) { }

    public record Stop(BigDecimal price, BigDecimal distance, BigDecimal distancePercent) { }

    /** The ratio follows the rule of the Trade Plan. */
    public record Target(int number, BigDecimal price, BigDecimal distance, BigDecimal distancePercent,
                         BigDecimal riskReward) { }

    /** The levels come from this number of candles only. An older level is not known. */
    public record Timeframe(
            String interval,
            TimeframeStatus status,
            int candles,
            Instant lastCandleClose,
            TrendDirection trend,
            TrendRelation relationToTrend,
            Atr atr,
            BigDecimal stopDistanceInAtr,
            List<TargetDistance> targetDistancesInAtr,
            List<Level> levelsBeforeStop,
            Level nearestLevelBeyondStop,
            List<TargetLevel> levelsBeforeTargets
    ) { }

    /**
     * The highs and lows of the previous day and week on the way, with their distance from the entry. The range of
     * the day if a target is reached is in percent of a usual day. Without a current day, it is absent.
     */
    public record DayAndWeekCheck(TimeframeStatus status, Instant dayStart, BigDecimal usualDailyRange,
                                  BigDecimal usualRangeUsedPercent, List<Reference> beforeStop,
                                  List<TargetReference> beforeTargets, List<TargetDayRange> dayRangeIfReached) { }

    public record Reference(DayAndWeek.ReferenceType type, BigDecimal price, BigDecimal distance) { }

    public record TargetReference(Reference reference, List<Integer> onTheWayToTargets) { }

    public record TargetDayRange(int target, BigDecimal percentOfUsualRange) { }

    public record TargetDistance(int target, BigDecimal distanceInAtr) { }

    /** Before the stop, the distance is from the entry. Beyond the stop, it is from the stop. */
    public record Level(SwingType type, BigDecimal price, Instant at, boolean protectedLevel,
                        BigDecimal distance, BigDecimal distanceInAtr) { }

    /** The numbers of the targets that the price reaches only after this level, or exactly on it. */
    public record TargetLevel(Level level, List<Integer> onTheWayToTargets) { }
}
