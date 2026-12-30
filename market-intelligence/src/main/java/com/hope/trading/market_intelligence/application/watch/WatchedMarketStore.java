package com.hope.trading.market_intelligence.application.watch;

import java.time.Instant;
import java.util.List;

public interface WatchedMarketStore {
    record WatchedMarketEntry(String symbol, Instant addedAt) { }

    /** From the first added to the last. */
    List<WatchedMarketEntry> list(String provider);

    /** Does nothing when the provider already has a list, even an empty one. */
    void create(String provider, List<String> symbols, Instant now);

    /** False when the list is full. A market already in the list changes nothing. */
    boolean add(String provider, String symbol, int maximum, Instant now);

    void remove(String provider, String symbol);
}
