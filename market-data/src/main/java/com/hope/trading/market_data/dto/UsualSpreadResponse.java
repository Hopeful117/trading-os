package com.hope.trading.market_data.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** The usual spread of one market for each hour of the day in New York. An hour without any measured day is absent. */
public record UsualSpreadResponse(UUID marketId, String timeZone, List<Hour> hours) {
    /**
     * The average is the middle value of the measured days, and the usual maximum the middle value of the largest spread
     * of each day.
     */
    public record Hour(int hour, int days, BigDecimal averageSpread, BigDecimal usualMaximumSpread,
                       BigDecimal largestSpread) { }
}
