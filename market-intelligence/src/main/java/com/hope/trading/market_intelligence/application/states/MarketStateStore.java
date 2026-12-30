package com.hope.trading.market_intelligence.application.states;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface MarketStateStore {
    /** The first record of a market and an hour is kept. */
    void add(MarketState state);

    /** From the oldest to the newest. */
    List<MarketState> of(UUID marketId, Instant since);
}
