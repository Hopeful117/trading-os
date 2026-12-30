package com.hope.trading.market_intelligence.application.watch;

import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.watch.WatchedMarketStore.WatchedMarketEntry;
import com.hope.trading.market_intelligence.config.MarketWatchProperties;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * The markets that the trader watches (Story 0309, ADR-118). The list is read again at each use, so a change works
 * without a restart. The settings only give the first list.
 */
@Service
public class WatchedMarkets {
    private final WatchedMarketStore store;
    private final MarketWatchProperties properties;
    private final Clock clock;

    public WatchedMarkets(WatchedMarketStore store, MarketWatchProperties properties, Clock clock) {
        this.store = store;
        this.properties = properties;
        this.clock = clock;
    }

    /** Without a market in the settings, nothing is created: they can still give the first list later. */
    @PostConstruct
    void copySettingsOnce() {
        if (!properties.markets().isEmpty()) store.create(provider(), properties.markets(), now());
    }

    public String provider() {
        return properties.provider();
    }

    public Duration interval() {
        return properties.interval();
    }

    public List<WatchedMarketEntry> entries() {
        return store.list(provider());
    }

    public List<String> markets() {
        return entries().stream().map(WatchedMarketEntry::symbol).toList();
    }

    /** Without a market, the watch is off. */
    public boolean enabled() {
        return !markets().isEmpty();
    }

    public void add(String symbol) {
        if (!store.add(provider(), symbol, MarketWatchProperties.MAX_MARKETS, now())) {
            throw new MarketReadingException("WATCH_LIST_FULL",
                    "At most " + MarketWatchProperties.MAX_MARKETS + " markets can be watched", 409);
        }
    }

    public void remove(String symbol) {
        store.remove(provider(), symbol);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
