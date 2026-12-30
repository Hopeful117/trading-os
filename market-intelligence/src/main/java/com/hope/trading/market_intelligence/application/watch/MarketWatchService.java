package com.hope.trading.market_intelligence.application.watch;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.application.reading.MarketComparison.NotReadReason;
import com.hope.trading.market_intelligence.application.reading.MarketComparison.Situation;
import com.hope.trading.market_intelligence.application.reading.MarketComparisonService;
import com.hope.trading.market_intelligence.application.reading.MarketComparisonService.WatchedMarket;
import com.hope.trading.market_intelligence.application.watch.WatchReading.Problem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Makes the comparison of Story 0276 at regular times and keeps the situations that appear (Story 0280, ADR-110).
 * It creates no analysis, observation, opportunity or plan.
 */
@Service
public class MarketWatchService {
    private static final Logger log = LoggerFactory.getLogger(MarketWatchService.class);
    /** A choice, not measured: a price that moves around a limit would repeat the same situation all day. */
    static final Duration RETURN_PAUSE = Duration.ofHours(4);
    private static final String CFD = "CFD";
    static final Duration RETENTION = Duration.ofDays(30);

    private final MarketComparisonService comparisons;
    private final MarketDataClient marketData;
    private final MarketWatchStore store;
    private final WatchedMarkets watchedMarkets;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean();
    /** The markets just added, read before the next turn. */
    private final Queue<String> waiting = new ConcurrentLinkedQueue<>();

    public MarketWatchService(MarketComparisonService comparisons, MarketDataClient marketData,
                              MarketWatchStore store, WatchedMarkets watchedMarkets, Clock clock) {
        this.comparisons = comparisons;
        this.marketData = marketData;
        this.store = store;
        this.watchedMarkets = watchedMarkets;
        this.clock = clock;
    }

    /** The reading can take minutes, so it leaves the thread shared with the other regular work. */
    @Scheduled(initialDelayString = "${market-intelligence.watch.initial-delay:PT1M}",
            fixedDelayString = "${market-intelligence.watch.interval:PT15M}")
    public void start() {
        if (watchedMarkets.enabled()) Thread.ofVirtual().name("market-watch").start(this::readAll);
    }

    /** One reading at a time. A turn that comes during a reading is left out, and is not made up for. */
    boolean readAll() {
        if (!running.compareAndSet(false, true)) {
            log.info("Market watch turn left out: the previous reading is not finished");
            return false;
        }
        try {
            store.deleteBefore(now().minus(RETENTION));
            List<MarketResponse> catalogue = catalogue();
            for (String symbol : watchedMarkets.markets()) {
                try {
                    read(symbol, catalogue);
                } catch (RuntimeException exception) {
                    log.warn("Market watch could not keep the reading symbol={}", symbol, exception);
                }
            }
        } catch (RuntimeException exception) {
            log.warn("Market watch reading failed", exception);
        } finally {
            running.set(false);
        }
        readWaiting();
        return true;
    }

    /** Reads a market that was just added, without waiting for the next turn (Story 0309). */
    public void readSoon(String symbol) {
        waiting.add(symbol);
        Thread.ofVirtual().name("market-watch-added").start(this::readWaiting);
    }

    /** During another reading, nothing starts here: that reading comes back here when it ends. */
    void readWaiting() {
        while (!waiting.isEmpty() && running.compareAndSet(false, true)) {
            try {
                List<MarketResponse> catalogue = catalogue();
                for (String symbol = waiting.poll(); symbol != null; symbol = waiting.poll()) {
                    if (watchedMarkets.markets().contains(symbol)) read(symbol, catalogue);
                }
            } catch (RuntimeException exception) {
                log.warn("Market watch could not read an added market", exception);
            } finally {
                running.set(false);
            }
        }
    }

    private List<MarketResponse> catalogue() {
        try {
            return marketData.findAllMarkets();
        } catch (RuntimeException exception) {
            log.warn("Market watch could not read the catalogue errorType={}", exception.getClass().getSimpleName());
            return null;
        }
    }

    private void read(String symbol, List<MarketResponse> catalogue) {
        if (catalogue == null) {
            notRead(symbol, null, Problem.CATALOGUE_UNAVAILABLE);
            return;
        }
        List<MarketResponse> found = named(watchedMarkets.provider(), symbol, catalogue);
        if (found.size() != 1) {
            notRead(symbol, null, found.isEmpty() ? Problem.UNKNOWN_MARKET : Problem.AMBIGUOUS_MARKET);
            return;
        }
        UUID marketId = found.getFirst().marketId();
        WatchedMarket watched = comparisons.readForWatch(marketId);
        if (watched.failure() != null) {
            notRead(symbol, marketId, watched.failure() == NotReadReason.UNKNOWN_MARKET
                    ? Problem.UNKNOWN_MARKET : Problem.CANDLES_UNAVAILABLE);
        } else if (watched.trendTimeframesUnusable()) {
            notRead(symbol, marketId, Problem.OLD_OR_MISSING_DATA);
        } else {
            Instant now = now();
            store.save(watchedMarkets.provider(), new WatchReading(symbol, marketId, now,
                    watched.unusableIntervals().isEmpty() ? null : Problem.PARTLY_OLD_OR_MISSING_DATA,
                    watched.unusableIntervals()), changes(symbol, watched, now));
        }
    }

    /** When the provider has the symbol as several products, the CFD is the one a plan can use. */
    public static List<MarketResponse> named(String provider, String symbol, List<MarketResponse> catalogue) {
        List<MarketResponse> found = catalogue.stream().filter(market -> provider.equals(market.provider())
                && symbol.equals(market.symbol())).toList();
        List<MarketResponse> cfds = found.stream().filter(market -> CFD.equals(market.productType())).toList();
        return cfds.size() == 1 ? cfds : found;
    }

    private void notRead(String symbol, UUID marketId, Problem problem) {
        store.save(watchedMarkets.provider(), new WatchReading(symbol, marketId, now(), problem, Set.of()), List.of());
    }

    /** What this reading adds, continues or ends. What depends on old or missing candles does not change. */
    private List<WatchedSituation> changes(String symbol, WatchedMarket watched, Instant now) {
        UUID marketId = watched.market().marketId();
        List<WatchedSituation> known = store.openOrSeenSince(marketId, now.minus(RETURN_PAUSE));
        List<WatchReading> earlier = store.readings(watchedMarkets.provider(), symbol, now.minus(RETENTION));
        List<WatchedSituation> changes = new ArrayList<>();
        Set<String> present = new HashSet<>();
        for (Situation situation : watched.market().situations()) {
            Set<String> needed = watched.neededIntervals(situation.type(), situation.intervals());
            String identity = WatchedSituation.identity(situation);
            if (!isUsable(needed, watched) || !present.add(identity)) continue;
            changes.add(known.stream().filter(value -> value.identity().equals(identity))
                    .reduce((older, newer) -> newer).map(value -> value.seen(now))
                    .orElseGet(() -> WatchedSituation.appeared(marketId, situation, watched.market().price().value(),
                            absentAt(earlier, needed), now)));
        }
        known.stream().filter(value -> value.endedAt() == null && !present.contains(value.identity()))
                .filter(value -> isUsable(watched.neededIntervals(value.type(), value.intervals()), watched))
                .forEach(value -> changes.add(value.ended(now)));
        return changes;
    }

    private static boolean isUsable(Set<String> needed, WatchedMarket watched) {
        return watched.unusableIntervals().stream().noneMatch(needed::contains);
    }

    /** The last reading that could have seen the situation, or nothing when this one is the first. */
    private static Instant absentAt(List<WatchReading> earlier, Set<String> needed) {
        return earlier.reversed().stream().filter(reading -> reading.covers(needed))
                .map(WatchReading::readAt).findFirst().orElse(null);
    }

    /** The precision of the database, so that a time read again is the same. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
