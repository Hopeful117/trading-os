package com.hope.trading.market_intelligence.adapter.marketdata;

import com.hope.trading.market_intelligence.domain.trendcontext.TrendContextProfile;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendContextRole;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendContextRoleDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The candles of a market reading. Each timeframe asks for more history by the rule of the scans, so both work
 * on the same candles. They are kept until the next candle of the shortest timeframe closes.
 */
@Component
public class MarketReadingCandles {
    private static final Logger log = LoggerFactory.getLogger(MarketReadingCandles.class);
    /** A candle can reach the provider a little after its close. */
    private static final Duration PUBLICATION_DELAY = Duration.ofMinutes(1);

    private static final String DAILY = "ONE_DAY";
    /** Enough for a usual day (14 finished days) and for a whole previous week. */
    private static final int DAILY_CANDLES = 20;

    private final LiveOhlcEvidenceSource source;
    private final TrendContextProfile profile;
    private final Clock clock;
    private final Map<UUID, Kept> kept = new ConcurrentHashMap<>();

    public MarketReadingCandles(LiveOhlcEvidenceSource source, TrendContextProfile profile, Clock clock) {
        this.source = source;
        this.profile = profile;
        this.clock = clock;
    }

    /**
     * The candles by timeframe, and the timeframes that could not be read. The daily candles are absent when they
     * could not be read, and empty when the provider has none.
     */
    public record Candles(Map<TrendContextRole, List<OhlcResponse>> byRole, Set<TrendContextRole> failed,
                          Optional<List<OhlcResponse>> daily) {
        public Candles {
            byRole = Map.copyOf(byRole);
            failed = Set.copyOf(failed);
        }
    }

    private record Kept(Candles candles, Instant until) { }

    public Candles read(UUID marketId) {
        Instant now = clock.instant();
        kept.values().removeIf(value -> !now.isBefore(value.until()));
        Kept current = kept.get(marketId);
        if (current != null) return current.candles();

        Map<TrendContextRole, List<OhlcResponse>> byRole = new EnumMap<>(TrendContextRole.class);
        Set<TrendContextRole> failed = EnumSet.noneOf(TrendContextRole.class);
        profile.roles().forEach((role, definition) -> {
            try {
                byRole.put(role, acquire(marketId, definition, now));
            } catch (RuntimeException exception) {
                log.warn("Market reading candles unavailable market={} interval={} errorType={} message={}",
                        marketId, definition.interval(), exception.getClass().getSimpleName(),
                        exception.getMessage());
                failed.add(role);
            }
        });
        Candles candles = new Candles(byRole, failed, daily(marketId, now));
        // A failure can be over at the next call, so it is not kept.
        if (failed.isEmpty() && candles.daily().isPresent()) kept.put(marketId, new Kept(candles, keptUntil(candles, now)));
        return candles;
    }

    private Optional<List<OhlcResponse>> daily(UUID marketId, Instant now) {
        try {
            return Optional.of(List.copyOf(source.acquire(marketId, DAILY, DAILY_CANDLES, now).observations()));
        } catch (RuntimeException exception) {
            log.warn("Market reading candles unavailable market={} interval={} errorType={} message={}",
                    marketId, DAILY, exception.getClass().getSimpleName(), exception.getMessage());
            return Optional.empty();
        }
    }

    private List<OhlcResponse> acquire(UUID marketId, TrendContextRoleDefinition definition, Instant now) {
        int maximum = TrendContextRoleHistoryContextContributor.MAX_OHLC_LIMIT;
        int limit = Math.min(definition.requestedCandles(), maximum);
        List<OhlcResponse> values = List.of();
        for (int attempt = 0; attempt < TrendContextRoleHistoryContextContributor.MAX_ATTEMPTS; attempt++) {
            values = source.acquire(marketId, definition.interval(), limit, now).observations();
            long usable = values.stream().filter(value -> value.closed() && !value.synthetic()
                    && !value.closeTime().isAfter(now)).count();
            if (values.isEmpty() || usable >= definition.minimumEligibleCandles() || limit >= maximum) break;
            limit = Math.min(limit * 2, maximum);
        }
        return List.copyOf(values);
    }

    private Instant keptUntil(Candles candles, Instant now) {
        TrendContextRoleDefinition shortest = profile.roles().values().stream()
                .min(Comparator.comparing(TrendContextRoleDefinition::intervalDuration)).orElseThrow();
        long step = shortest.intervalDuration().toSeconds();
        Instant lastBoundary = Instant.ofEpochSecond(Math.floorDiv(now.getEpochSecond(), step) * step);
        boolean lastCandleReceived = candles.byRole().getOrDefault(shortest.role(), List.of()).stream()
                .anyMatch(value -> value.closed() && !value.closeTime().isBefore(lastBoundary));
        Instant publication = lastBoundary.plus(PUBLICATION_DELAY);
        return !lastCandleReceived && now.isBefore(publication)
                ? publication : lastBoundary.plusSeconds(step);
    }
}
