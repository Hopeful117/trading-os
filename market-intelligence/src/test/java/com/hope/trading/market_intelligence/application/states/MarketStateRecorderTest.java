package com.hope.trading.market_intelligence.application.states;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketPriceSnapshotResponse;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.adapter.persistence.JdbcMarketStateStore;
import com.hope.trading.market_intelligence.application.ideas.IdeaContext;
import com.hope.trading.market_intelligence.application.reading.MarketReadingService;
import com.hope.trading.market_intelligence.config.MarketWatchProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class MarketStateRecorderTest {
    private static final Instant NOW = Instant.parse("2027-02-10T14:05:00Z");

    @Autowired
    private JdbcMarketStateStore store;
    private final UUID market = UUID.randomUUID();
    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final MarketReadingService readings = mock(MarketReadingService.class);
    private final IdeaContext context = mock(IdeaContext.class);

    @Test
    void keepsTheFirstStateOfAnOpenMarket() {
        when(marketData.findAllMarkets()).thenReturn(List.of(
                new MarketResponse(market, "CTRADER", "EUR/USD", null, null, "CFD", null)));
        price(NOW.minusSeconds(3));
        when(context.market(eq(market), eq(NOW), eq(NOW.plus(Duration.ofHours(24))), any()))
                .thenReturn(Map.of("trendOneHour", BigDecimal.ONE.negate(), "highImportanceAnnouncements", BigDecimal.TWO));
        recorder().recordAll();
        recorder().recordAll();

        assertThat(store.of(market, NOW.minusSeconds(3600))).singleElement().satisfies(state -> {
            assertThat(state.hour()).isEqualTo("2027-02-10T14:00:00Z");
            assertThat(state.bid()).isEqualByComparingTo("1.1");
            assertThat(state.ask()).isEqualByComparingTo("1.1001");
            assertThat(state.trendOneHour()).isEqualTo(-1);
            assertThat(state.announcements()).isEqualTo(2);
            assertThat(state.trendFourHours()).isNull();
        });
    }

    @Test
    void keepsNothingWithoutALivePrice() {
        when(marketData.findAllMarkets()).thenReturn(List.of(
                new MarketResponse(market, "CTRADER", "EUR/USD", null, null, "CFD", null)));
        price(NOW.minusSeconds(121));
        recorder().recordAll();
        assertThat(store.of(market, NOW.minusSeconds(3600))).isEmpty();
        verifyNoInteractions(context);
    }

    private void price(Instant at) {
        when(readings.prices(any(), any())).thenReturn(Map.of(market, new MarketPriceSnapshotResponse(market,
                "EUR/USD", null, new BigDecimal("1.1000"), new BigDecimal("1.1001"), true, at, "AVAILABLE", null, null,
                at)));
    }

    private MarketStateRecorder recorder() {
        return new MarketStateRecorder(marketData, readings, context, store,
                new MarketWatchProperties(null, List.of("EUR/USD"), null), Clock.fixed(NOW, ZoneOffset.UTC));
    }
}
