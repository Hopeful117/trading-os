package com.hope.trading.market_intelligence.application.watch;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Shows and changes the list of the watched markets for the trader (Story 0309). It creates no plan and no order. */
@Service
public class WatchedMarketsService {
    /** Without a reading, the market was just added or its reading is not finished. */
    public record WatchedMarketView(String symbol, UUID marketId, Instant addedAt, Instant lastReadingAt,
                                    WatchReading.Problem lastProblem, Instant lastFullReadingAt) { }

    private final WatchedMarkets watched;
    private final MarketWatchStore store;
    private final MarketWatchService watch;
    private final MarketDataClient marketData;

    public WatchedMarketsService(WatchedMarkets watched, MarketWatchStore store, MarketWatchService watch,
                                 MarketDataClient marketData) {
        this.watched = watched;
        this.store = store;
        this.watch = watch;
        this.marketData = marketData;
    }

    public List<WatchedMarketView> list() {
        return watched.entries().stream().map(entry -> {
            Optional<WatchReading> last = store.lastReading(watched.provider(), entry.symbol(), false);
            Optional<WatchReading> full = last.filter(reading -> reading.problem() == null)
                    .or(() -> store.lastReading(watched.provider(), entry.symbol(), true));
            return new WatchedMarketView(entry.symbol(),
                    last.map(WatchReading::marketId).or(() -> full.map(WatchReading::marketId)).orElse(null),
                    entry.addedAt(), last.map(WatchReading::readAt).orElse(null),
                    last.map(WatchReading::problem).orElse(null), full.map(WatchReading::readAt).orElse(null));
        }).toList();
    }

    /** The watch finds a market by its name, so the chosen market must be the one that this name gives. */
    public void add(UUID marketId) {
        List<MarketResponse> catalogue = catalogue();
        MarketResponse market = catalogue.stream().filter(value -> marketId.equals(value.marketId())).findFirst()
                .orElseThrow(() -> new MarketReadingException("MARKET_NOT_FOUND", "Unknown market", 404));
        List<MarketResponse> named = MarketWatchService.named(watched.provider(), market.symbol(), catalogue);
        if (named.size() != 1 || !marketId.equals(named.getFirst().marketId())) {
            throw new MarketReadingException("MARKET_NOT_WATCHABLE",
                    "Only the market of " + watched.provider() + " with this name can be watched", 422);
        }
        watched.add(market.symbol());
        watch.readSoon(market.symbol());
    }

    public void remove(String symbol) {
        watched.remove(symbol);
    }

    private List<MarketResponse> catalogue() {
        try {
            return marketData.findAllMarkets();
        } catch (RuntimeException exception) {
            throw new MarketReadingException("MARKET_CATALOGUE_UNAVAILABLE", "The catalogue cannot be read", 503);
        }
    }
}
