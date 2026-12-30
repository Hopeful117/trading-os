package com.hope.trading.market_intelligence.application.watch;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.watch.WatchReading.Problem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class WatchedMarketsServiceTest {
    private static final Instant T0 = Instant.parse("2027-01-11T08:00:00Z");
    private final UUID euro = UUID.randomUUID();
    private final UUID euroSpot = UUID.randomUUID();
    private final UUID kraken = UUID.randomUUID();
    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final MarketWatchService watch = mock(MarketWatchService.class);
    private final InMemoryMarketWatchStore readings = new InMemoryMarketWatchStore();
    private final WatchedMarkets watched = WatchedMarketsFixture.watching("XAU/USD");
    private final WatchedMarketsService service = new WatchedMarketsService(watched, readings, watch, marketData);

    @BeforeEach
    void setUp() {
        when(marketData.findAllMarkets()).thenReturn(List.of(market(euro, "CTRADER", "CFD"),
                market(euroSpot, "CTRADER", "SPOT"), market(kraken, "KRAKEN", "SPOT")));
    }

    @Test
    void addsAMarketAndReadsItSoon() {
        service.add(euro);
        assertThat(watched.markets()).containsExactly("XAU/USD", "EUR/USD");
        verify(watch).readSoon("EUR/USD");
    }

    @Test
    void refusesAMarketThatItsNameWouldNotGive() {
        refused("MARKET_NOT_FOUND", UUID.randomUUID());
        refused("MARKET_NOT_WATCHABLE", euroSpot);
        refused("MARKET_NOT_WATCHABLE", kraken);
        when(marketData.findAllMarkets()).thenThrow(new IllegalStateException("down"));
        refused("MARKET_CATALOGUE_UNAVAILABLE", euro);
        assertThat(watched.markets()).containsExactly("XAU/USD");
        verifyNoInteractions(watch);
    }

    @Test
    void refusesAnEleventhMarket() {
        IntStream.range(0, 9).forEach(index -> watched.add("M" + index + "/USD"));
        refused("WATCH_LIST_FULL", euro);
        service.remove("M0/USD");
        service.add(euro);
        assertThat(watched.markets()).hasSize(10).contains("EUR/USD");
    }

    @Test
    void showsTheLastReadingAndTheLastFullOne() {
        assertThat(service.list()).singleElement().satisfies(value -> {
            assertThat(value.lastReadingAt()).isNull();
            assertThat(value.marketId()).isNull();
        });
        UUID gold = UUID.randomUUID();
        readings.save("CTRADER", new WatchReading("XAU/USD", gold, T0, null, Set.of()), List.of());
        readings.save("CTRADER", new WatchReading("XAU/USD", null, T0.plusSeconds(900), Problem.CATALOGUE_UNAVAILABLE,
                Set.of()), List.of());
        assertThat(service.list()).singleElement().satisfies(value -> {
            assertThat(value.marketId()).isEqualTo(gold);
            assertThat(value.lastReadingAt()).isEqualTo(T0.plusSeconds(900));
            assertThat(value.lastProblem()).isEqualTo(Problem.CATALOGUE_UNAVAILABLE);
            assertThat(value.lastFullReadingAt()).isEqualTo(T0);
        });
    }

    @Test
    void keepsTheListOfTheSiteAfterARestart() {
        WatchedMarketsFixture.Store store = new WatchedMarketsFixture.Store();
        WatchedMarkets before = WatchedMarketsFixture.watching(store, "EUR/USD");
        before.add("GBP/USD");
        before.remove("EUR/USD");
        assertThat(WatchedMarketsFixture.watching(store, "EUR/USD").markets()).containsExactly("GBP/USD");
        before.remove("GBP/USD");
        assertThat(WatchedMarketsFixture.watching(store, "EUR/USD").enabled()).isFalse();
    }

    private void refused(String code, UUID marketId) {
        assertThatThrownBy(() -> service.add(marketId)).isInstanceOfSatisfying(MarketReadingException.class,
                exception -> assertThat(exception.code()).isEqualTo(code));
    }

    private static MarketResponse market(UUID marketId, String provider, String productType) {
        return new MarketResponse(marketId, provider, "EUR/USD", null, null, productType, null);
    }
}
