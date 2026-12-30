package com.hope.trading.market_data.ctrader;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

public interface CTraderOpenApiClient {
    List<CTraderSymbol> symbols();
    CTraderSymbol symbol(long symbolId);

    /** Every market of the account with its two assets, and without the details needed to read or trade it. */
    default List<CTraderListedMarket> listedMarkets() {
        throw new UnsupportedOperationException("cTrader market list is unavailable");
    }

    default Optional<CTraderSpotEvent> currentSpot(long symbolId) {
        return Optional.empty();
    }
    List<CTraderTrendbar> trendbars(long symbolId, String period, Instant from, Instant to, int count);

    default CTraderTrendbarPage trendbarPage(long symbolId, String period, Instant from, Instant to, int count) {
        return new CTraderTrendbarPage(trendbars(symbolId, period, from, to, count), false);
    }

    default CTraderStream openStream(Consumer<CTraderStreamEvent> events, Runnable termination) {
        throw new UnsupportedOperationException("cTrader live streams are unavailable");
    }

    record CTraderListedMarket(String name, String description, boolean enabled, String baseAsset,
                               String quoteAsset) { }
    record CTraderSymbol(long id, String name, int digits, long minVolume, long maxVolume, long stepVolume,
                         String tradingMode, String scheduleTimeZone, List<CTraderInterval> schedule,
                         List<CTraderHoliday> holidays) {
        public CTraderSymbol {
            schedule = List.copyOf(schedule == null ? List.of() : schedule);
            holidays = List.copyOf(holidays == null ? List.of() : holidays);
        }

        public CTraderSymbol(long id, String name, int digits, long minVolume, long maxVolume, long stepVolume) {
            this(id, name, digits, minVolume, maxVolume, stepVolume, null, null, List.of(), List.of());
        }
    }
    record CTraderInterval(long startSecond, long endSecond) { }
    record CTraderHoliday(long holidayDateEpochMillis, boolean recurring, Long startSecond, Long endSecond,
                          String scheduleTimeZone) { }
    record CTraderTrendbar(long timestamp, long open, long high, long low, long close, long volume) { }
    record CTraderTrendbarPage(List<CTraderTrendbar> trendbars, boolean hasMore) {
        public CTraderTrendbarPage {
            trendbars = List.copyOf(trendbars);
        }
    }

    record CTraderSpotEvent(long symbolId, Long bid, Long ask, Instant occurredAt)
            implements CTraderStreamEvent { }
    record CTraderDepthQuote(long id, Long bid, Long ask, long size) { }
    record CTraderDepthEvent(long symbolId, List<CTraderDepthQuote> newQuotes,
                             List<Long> deletedQuoteIds) implements CTraderStreamEvent {
        public CTraderDepthEvent {
            newQuotes = List.copyOf(newQuotes == null ? List.of() : newQuotes);
            deletedQuoteIds = List.copyOf(deletedQuoteIds == null ? List.of() : deletedQuoteIds);
        }
    }
    record CTraderLiveTrendbarEvent(long symbolId, String period, CTraderTrendbar trendbar,
                                    Instant occurredAt, Long spotBid, boolean closeAvailable)
            implements CTraderStreamEvent {
        CTraderLiveTrendbarEvent(long symbolId, String period, CTraderTrendbar trendbar,
                                 Instant occurredAt) {
            this(symbolId, period, trendbar, occurredAt, null, true);
        }
    }

    sealed interface CTraderStreamEvent permits CTraderSpotEvent, CTraderDepthEvent, CTraderLiveTrendbarEvent { }

    interface CTraderStream extends AutoCloseable {
        default CTraderSymbol symbol(long symbolId) {
            throw new UnsupportedOperationException("cTrader stream symbol metadata is unavailable");
        }

        void subscribeSpots(long symbolId);

        default void subscribeSpots(List<Long> symbolIds) {
            symbolIds.forEach(this::subscribeSpots);
        }

        void unsubscribeSpots(long symbolId);

        default void unsubscribeSpots(List<Long> symbolIds) {
            symbolIds.forEach(this::unsubscribeSpots);
        }

        default void subscribeDepth(long symbolId) {
            throw new UnsupportedOperationException("cTrader depth subscriptions are unavailable");
        }

        default void subscribeDepth(List<Long> symbolIds) {
            symbolIds.forEach(this::subscribeDepth);
        }

        default void unsubscribeDepth(long symbolId) {
            throw new UnsupportedOperationException("cTrader depth subscriptions are unavailable");
        }

        default void unsubscribeDepth(List<Long> symbolIds) {
            symbolIds.forEach(this::unsubscribeDepth);
        }

        void subscribeLiveTrendbar(long symbolId, String period);
        void unsubscribeLiveTrendbar(long symbolId, String period);

        /** Time since the provider last sent anything on this connection, heartbeats included. */
        Duration silence();

        @Override void close();
    }
}
