package com.hope.trading.market_intelligence.adapter.marketdata;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** About three months of daily candles, kept until the next hour (Story 0281). */
@Component
public class DailyCandles {
    /** 61 closes give 60 moves. The rest covers the current day and the days that another market does not have. */
    static final int CANDLES = 70;
    /** A candle can reach the provider a little after its close. */
    private static final Duration PUBLICATION_DELAY = Duration.ofMinutes(1);

    private final LiveOhlcEvidenceSource source;
    private final Clock clock;
    private final Map<UUID, Kept> kept = new ConcurrentHashMap<>();

    public DailyCandles(LiveOhlcEvidenceSource source, Clock clock) {
        this.source = source;
        this.clock = clock;
    }

    private record Kept(List<OhlcResponse> candles, Instant until) { }

    /** Only the finished days, from the oldest to the newest. A failure is not kept. */
    public List<OhlcResponse> finished(UUID marketId) {
        Instant now = clock.instant();
        kept.values().removeIf(value -> !now.isBefore(value.until()));
        Kept current = kept.get(marketId);
        if (current != null) return current.candles();
        List<OhlcResponse> candles = source.acquire(marketId, "ONE_DAY", CANDLES, now).observations().stream()
                .filter(value -> value.closed() && !value.synthetic() && !value.closeTime().isAfter(now))
                .filter(value -> value.close() != null && value.close().signum() > 0)
                .sorted(java.util.Comparator.comparing(OhlcResponse::openTime)).toList();
        if (!candles.isEmpty()) {
            Instant refresh = now.truncatedTo(ChronoUnit.HOURS).plus(PUBLICATION_DELAY);
            kept.put(marketId, new Kept(candles, now.isBefore(refresh) ? refresh : refresh.plus(Duration.ofHours(1))));
        }
        return candles;
    }
}
