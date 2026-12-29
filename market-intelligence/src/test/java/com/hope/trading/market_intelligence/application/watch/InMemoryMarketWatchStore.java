package com.hope.trading.market_intelligence.application.watch;

import java.time.Instant;
import java.util.*;

class InMemoryMarketWatchStore implements MarketWatchStore {
    final Map<UUID, WatchedSituation> situations = new LinkedHashMap<>();
    final List<WatchReading> readings = new ArrayList<>();

    @Override
    public List<WatchedSituation> openOrSeenSince(UUID marketId, Instant since) {
        return situations.values().stream().filter(value -> value.marketId().equals(marketId))
                .filter(value -> value.endedAt() == null || !value.lastSeenAt().isBefore(since)).toList();
    }

    @Override
    public List<WatchReading> readings(String provider, String symbol, Instant since) {
        return readings.stream().filter(value -> value.symbol().equals(symbol) && !value.readAt().isBefore(since)).toList();
    }

    @Override
    public void save(String provider, WatchReading reading, List<WatchedSituation> changed) {
        changed.forEach(value -> situations.put(value.situationId(), value));
        readings.add(reading);
    }

    @Override
    public void deleteBefore(Instant limit) {
        situations.values().removeIf(value -> value.lastSeenAt().isBefore(limit));
        readings.removeIf(value -> value.readAt().isBefore(limit));
    }
}
