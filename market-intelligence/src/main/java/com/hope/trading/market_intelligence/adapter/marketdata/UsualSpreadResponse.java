package com.hope.trading.market_intelligence.adapter.marketdata;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record UsualSpreadResponse(UUID marketId, String timeZone, List<Hour> hours) {
    public UsualSpreadResponse {
        hours = hours == null ? List.of() : List.copyOf(hours);
    }

    public record Hour(int hour, int days, BigDecimal averageSpread, BigDecimal usualMaximumSpread,
                       BigDecimal largestSpread) { }
}
