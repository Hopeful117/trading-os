package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketPriceSnapshotResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;

/** Reads several markets while someone waits for the answer. */
final class MarketsInTime {
    private static final Logger log = LoggerFactory.getLogger(MarketsInTime.class);
    static final Duration TIME_LIMIT = Duration.ofSeconds(25);
    private static final Duration PRICES_LIMIT = Duration.ofSeconds(6);
    private static final Duration PRICE_TIMEOUT = Duration.ofSeconds(2);

    private MarketsInTime() { }

    /**
     * One market after the other, to respect the request limit of the provider. After the time limit, the market
     * being read is finished in the background: its candles are kept, so the next call does not ask for them again.
     */
    static <T> Map<UUID, T> read(String name, List<UUID> marketIds, Duration timeLimit,
                                 Supplier<Function<UUID, T>> preparation) {
        Map<UUID, T> outcomes = new ConcurrentHashMap<>();
        AtomicBoolean stopped = new AtomicBoolean();
        CountDownLatch finished = new CountDownLatch(1);
        Thread.ofVirtual().name(name).start(() -> {
            try {
                Function<UUID, T> reader = preparation.get();
                for (UUID marketId : marketIds) {
                    if (stopped.get()) return;
                    outcomes.put(marketId, reader.apply(marketId));
                }
            } finally {
                finished.countDown();
            }
        });
        try {
            if (!finished.await(timeLimit.toMillis(), TimeUnit.MILLISECONDS)) {
                log.info("Reading of markets stopped at its time limit name={} read={} requested={}",
                        name, outcomes.size(), marketIds.size());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            stopped.set(true);
        }
        return Map.copyOf(outcomes);
    }

    /** One market without a quote must not delay the others: the last finished candle then gives the price. */
    static Map<UUID, MarketPriceSnapshotResponse> prices(MarketReadingService readings, List<UUID> marketIds) {
        CompletableFuture<Map<UUID, MarketPriceSnapshotResponse>> prices = new CompletableFuture<>();
        Thread.ofVirtual().name("market-prices").start(() -> {
            try {
                prices.complete(readings.prices(marketIds, PRICE_TIMEOUT));
            } catch (RuntimeException exception) {
                prices.completeExceptionally(exception);
            }
        });
        return prices.completeOnTimeout(Map.of(), PRICES_LIMIT.toMillis(), TimeUnit.MILLISECONDS)
                .exceptionally(failure -> Map.of()).join();
    }
}
