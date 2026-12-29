package com.hope.trading.market_intelligence.application.reading;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.hope.trading.market_intelligence.application.reading.MarketReading.TimeframeStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

/**
 * The previous and the current day and week, from the daily candles of the provider (Story 0277). The day is the one
 * of the provider's chart, not the risk day of an account. An unknown value is absent, never estimated.
 */
public record DayAndWeek(
        TimeframeStatus status,
        Period previousDay,
        Period currentDay,
        Period previousWeek,
        Period currentWeek,
        BigDecimal usualDailyRange,
        int daysInUsualRange,
        BigDecimal usualRangeUsedPercent
) {
    static final int USUAL_RANGE_DAYS = 14;

    public enum ReferenceType { PREVIOUS_DAY_HIGH, PREVIOUS_DAY_LOW, PREVIOUS_WEEK_HIGH, PREVIOUS_WEEK_LOW }

    /** Distances are positive when the high or the low is above the reference price. The current close is absent. */
    public record Period(Instant start, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close,
                         BigDecimal highDistance, BigDecimal lowDistance) { }

    /** A finished high or low, that the price can meet again. */
    public record Reference(ReferenceType type, BigDecimal price, Instant periodStart) { }

    public static DayAndWeek without(TimeframeStatus status) {
        return new DayAndWeek(status, null, null, null, null, null, USUAL_RANGE_DAYS, null);
    }

    @JsonIgnore
    public List<Reference> references() {
        return Stream.concat(
                references(previousDay, ReferenceType.PREVIOUS_DAY_HIGH, ReferenceType.PREVIOUS_DAY_LOW),
                references(previousWeek, ReferenceType.PREVIOUS_WEEK_HIGH, ReferenceType.PREVIOUS_WEEK_LOW)).toList();
    }

    private static Stream<Reference> references(Period period, ReferenceType high, ReferenceType low) {
        return period == null ? Stream.empty() : Stream.of(new Reference(high, period.high(), period.start()),
                new Reference(low, period.low(), period.start()));
    }
}
