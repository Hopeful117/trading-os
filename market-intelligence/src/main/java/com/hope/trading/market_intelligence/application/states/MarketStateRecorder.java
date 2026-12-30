package com.hope.trading.market_intelligence.application.states;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketPriceSnapshotResponse;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.application.ideas.IdeaContext;
import com.hope.trading.market_intelligence.application.reading.MarketReadingService;
import com.hope.trading.market_intelligence.application.watch.MarketWatchService;
import com.hope.trading.market_intelligence.config.MarketWatchProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Each hour, keeps what cannot be rebuilt later from the candles: the live spread, the announcements known then and
 * the trend as the service read it (Story 0308). A missed hour is not made up for, and a market without a live price
 * is taken as closed.
 */
@Service
public class MarketStateRecorder {
    private static final Logger log = LoggerFactory.getLogger(MarketStateRecorder.class);
    private static final Duration PRICE_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration OLDEST_LIVE_PRICE = Duration.ofSeconds(120);
    private static final Duration AHEAD = Duration.ofHours(24);

    private final MarketDataClient marketData;
    private final MarketReadingService readings;
    private final IdeaContext context;
    private final MarketStateStore store;
    private final MarketWatchProperties properties;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean();

    public MarketStateRecorder(MarketDataClient marketData, MarketReadingService readings, IdeaContext context,
                               MarketStateStore store, MarketWatchProperties properties, Clock clock) {
        this.marketData = marketData;
        this.readings = readings;
        this.context = context;
        this.store = store;
        this.properties = properties;
        this.clock = clock;
    }

    /** After the forecasts and the ideas. */
    @Scheduled(cron = "${market-intelligence.states.cron:0 5 * * * *}", zone = "UTC")
    public void start() {
        if (properties.enabled()) Thread.ofVirtual().name("market-states").start(this::recordAll);
    }

    void recordAll() {
        if (!running.compareAndSet(false, true)) return;
        try {
            List<MarketResponse> catalogue = marketData.findAllMarkets();
            for (String symbol : properties.markets()) {
                List<MarketResponse> found = MarketWatchService.named(properties.provider(), symbol, catalogue);
                if (found.size() != 1) continue;
                try {
                    record(found.getFirst().marketId(), symbol);
                } catch (RuntimeException exception) {
                    log.warn("Market state not kept symbol={}", symbol, exception);
                }
            }
        } catch (RuntimeException exception) {
            log.warn("Market states not kept", exception);
        } finally {
            running.set(false);
        }
    }

    private void record(UUID marketId, String symbol) {
        MarketPriceSnapshotResponse price = readings.prices(List.of(marketId), PRICE_TIMEOUT).get(marketId);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        if (price == null || price.bid() == null || price.ask() == null || price.occurredAt() == null
                || Duration.between(price.occurredAt(), now).compareTo(OLDEST_LIVE_PRICE) > 0) return;
        Map<String, BigDecimal> read = context.market(marketId, now, now.plus(AHEAD), price);
        store.add(new MarketState(marketId, symbol, now.truncatedTo(ChronoUnit.HOURS), now, price.bid(), price.ask(),
                whole(read, "trendFourHours"), whole(read, "trendOneHour"), whole(read, "highImportanceAnnouncements"),
                whole(read, "minutesToFirstAnnouncement"), whole(read, "currenciesNotCovered")));
    }

    private static Integer whole(Map<String, BigDecimal> read, String name) {
        BigDecimal value = read.get(name);
        return value == null ? null : value.intValueExact();
    }
}
