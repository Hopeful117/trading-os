package com.hope.trading.market_intelligence.application.watch;

import com.hope.trading.market_intelligence.config.MarketWatchProperties;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** A list of watched markets in memory. */
public final class WatchedMarketsFixture {
    private WatchedMarketsFixture() {
    }

    public static WatchedMarkets watching(String... symbols) {
        return watching(new Store(), symbols);
    }

    /** With the same store, this is a restart. */
    static WatchedMarkets watching(Store store, String... symbols) {
        WatchedMarkets watched = new WatchedMarkets(store, new MarketWatchProperties(null, List.of(symbols), null),
                Clock.systemUTC());
        watched.copySettingsOnce();
        return watched;
    }

    static final class Store implements WatchedMarketStore {
        private List<WatchedMarketEntry> entries;

        @Override
        public synchronized List<WatchedMarketEntry> list(String provider) {
            return entries == null ? List.of() : List.copyOf(entries);
        }

        @Override
        public synchronized void create(String provider, List<String> symbols, Instant now) {
            if (entries != null) return;
            entries = new ArrayList<>();
            symbols.forEach(symbol -> entries.add(new WatchedMarketEntry(symbol, now)));
        }

        @Override
        public synchronized boolean add(String provider, String symbol, int maximum, Instant now) {
            create(provider, List.of(), now);
            if (entries.stream().anyMatch(entry -> entry.symbol().equals(symbol))) return true;
            if (entries.size() >= maximum) return false;
            return entries.add(new WatchedMarketEntry(symbol, now));
        }

        @Override
        public synchronized void remove(String provider, String symbol) {
            if (entries != null) entries.removeIf(entry -> entry.symbol().equals(symbol));
        }
    }
}
