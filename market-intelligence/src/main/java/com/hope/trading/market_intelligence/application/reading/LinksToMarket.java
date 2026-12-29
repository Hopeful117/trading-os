package com.hope.trading.market_intelligence.application.reading;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** How other markets move compared with one market (Story 0282). Nothing stores it. */
public record LinksToMarket(UUID marketId, BigDecimal linkedFrom, List<LinkTo> links) {
    /**
     * From −1, opposite moves, to 1, moves together. Without a value, the reason says why, and problemMarketId
     * names the market that could not be read, when there is one.
     */
    public record LinkTo(UUID marketId, BigDecimal value, Integer days, boolean linked, String reason,
                         UUID problemMarketId) {
        static LinkTo missing(UUID marketId, String reason, UUID problemMarketId) {
            return new LinkTo(marketId, null, null, false, reason, problemMarketId);
        }
    }
}
