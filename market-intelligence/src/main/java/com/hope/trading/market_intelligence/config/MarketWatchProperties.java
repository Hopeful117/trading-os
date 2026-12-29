package com.hope.trading.market_intelligence.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/** The markets to watch, chosen by the trader (Story 0280). Without a market, the watch is off. */
@ConfigurationProperties(prefix = "market-intelligence.watch")
public record MarketWatchProperties(String provider, List<String> markets, Duration interval) {
    private static final int MAX_MARKETS = 10;

    public MarketWatchProperties {
        provider = provider == null || provider.isBlank() ? "CTRADER" : provider.trim();
        markets = markets == null ? List.of()
                : markets.stream().map(String::trim).filter(market -> !market.isEmpty()).distinct().toList();
        interval = interval == null ? Duration.ofMinutes(15) : interval;
        if (markets.size() > MAX_MARKETS) {
            throw new IllegalArgumentException("At most " + MAX_MARKETS + " markets can be watched");
        }
        if (interval.compareTo(Duration.ofMinutes(5)) < 0) {
            throw new IllegalArgumentException("The markets can be watched every 5 minutes at most");
        }
    }

    public boolean enabled() {
        return !markets.isEmpty();
    }
}
