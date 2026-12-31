package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.watch.MarketWatchService;
import com.hope.trading.market_intelligence.application.watch.WatchedMarkets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Each hour, keeps one forecast for each watched market, then adds the results of those that are over (Story 0291,
 * ADR-113). A missed hour is not made up for: a forecast made later could know a part of its result.
 */
@Service
public class RangeForecastRecorder {
    private static final Logger log = LoggerFactory.getLogger(RangeForecastRecorder.class);
    /** Two years: the check of Story 0320 needs more than one. */
    static final Duration RETENTION = Duration.ofDays(730);
    static final Duration LATEST = Duration.ofMinutes(30);

    private final RangeForecastService forecasts;
    private final RangeForecastStore store;
    private final MarketDataClient marketData;
    private final WatchedMarkets watched;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean();

    public RangeForecastRecorder(RangeForecastService forecasts, RangeForecastStore store, MarketDataClient marketData,
                                 WatchedMarkets watched, Clock clock) {
        this.forecasts = forecasts;
        this.store = store;
        this.marketData = marketData;
        this.watched = watched;
        this.clock = clock;
    }

    /** Three minutes after the hour, when the last candle is published. */
    @Scheduled(cron = "${market-intelligence.forecast.cron:0 3 * * * *}", zone = "UTC")
    public void start() {
        if (watched.enabled()) Thread.ofVirtual().name("range-forecast").start(this::recordAll);
    }

    void recordAll() {
        if (!running.compareAndSet(false, true)) return;
        try {
            store.deleteBefore(clock.instant().minus(RETENTION));
            List<MarketResponse> catalogue = marketData.findAllMarkets();
            for (String symbol : watched.markets()) {
                List<MarketResponse> found = MarketWatchService.named(watched.provider(), symbol, catalogue);
                if (found.size() != 1) {
                    log.warn("Range forecast left out symbol={} markets={}", symbol, found.size());
                    continue;
                }
                try {
                    record(found.getFirst().marketId(), symbol);
                } catch (RuntimeException exception) {
                    log.warn("Range forecast failed symbol={} message={}", symbol, exception.getMessage());
                }
            }
        } catch (RuntimeException exception) {
            log.warn("Range forecasts failed", exception);
        } finally {
            running.set(false);
        }
    }

    private void record(UUID marketId, String symbol) {
        RangeForecastService.History history = forecasts.history(marketId);
        forecasts.results(marketId, history).forEach(store::addResult);
        RangeForecastService.Calculated calculated;
        try {
            calculated = forecasts.calculate(history);
        } catch (MarketReadingException refusal) {
            log.info("Range forecast not made symbol={} reason={}", symbol, refusal.code());
            return;
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        if (Duration.between(calculated.result().startsAt(), now).compareTo(LATEST) > 0) return;
        AnnouncementCheck announcements = forecasts.announcements(marketId, calculated.result());
        store.record(new RecordedForecast(UUID.randomUUID(), marketId, symbol, RangeForecastCalculator.METHOD,
                calculated.result().startsAt(), calculated.result().endsAt(), now, calculated.values(),
                calculated.usual(), RecordedForecast.Status.PENDING, null, null, calculated.touches(),
                announcements.status(), announcements.categories(),
                RangeForecastService.widened(calculated.result(), announcements, history)));
    }
}
