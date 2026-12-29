package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.application.reading.MarketReading.PriceSource;
import com.hope.trading.market_intelligence.domain.trendcontext.SwingType;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendDirection;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendPhase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Several markets sorted by what stands out (Story 0276). It gives no score and nothing stores it.
 * Inside each group, the markets keep the order of the request.
 */
public record MarketComparison(
        Instant comparedAt,
        Rules rules,
        List<Market> withSituation,
        List<Market> withoutSituation,
        List<NotRead> notRead
) {
    /** Nobody measured whether these situations come before a gain. */
    public record Rules(BigDecimal nearLevelInAtr, BigDecimal usualDailyRangeUsedPercent,
                        boolean measuredOnPastResults) { }

    public enum SituationType { PULLBACK_IN_TREND, ALIGNED_TREND, NEAR_LEVEL, STRUCTURE_BREAK, NEAR_DAY_OR_WEEK_LEVEL }

    public enum WarningType { EXTENDED_MOVE, ABNORMAL_ATR, USUAL_DAILY_RANGE_USED, TIMEFRAMES_DISAGREE, OLD_DATA, MISSING_DATA }

    public enum NotReadReason { TIME_LIMIT, UNKNOWN_MARKET, CANDLES_UNAVAILABLE }

    public record Market(UUID marketId, String provider, String symbol, Price price, List<Trend> trends,
                         List<Situation> situations, List<Warning> warnings) { }

    public record Price(BigDecimal value, PriceSource source, long ageSeconds) { }

    public record Trend(String interval, TrendDirection direction, TrendPhase phase) { }

    /** The direction is absent near a level. The level is absent for a trend. */
    public record Situation(SituationType type, List<String> intervals, TrendDirection direction, Level level) { }

    /**
     * For a break, the time is the one of the break. For a day or a week, it is its start. The distance is from the price, positive when the level is
     * above, and measured with the ATR of the setup timeframe.
     */
    public record Level(BigDecimal price, SwingType type, Instant at, BigDecimal distance, BigDecimal distanceInAtr) { }

    /** Without an interval, the warning is about the timeframes together. */
    public record Warning(WarningType type, String interval) { }

    public record NotRead(UUID marketId, NotReadReason reason) { }
}
