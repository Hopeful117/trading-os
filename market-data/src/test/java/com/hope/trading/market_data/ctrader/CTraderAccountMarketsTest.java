package com.hope.trading.market_data.ctrader;

import com.hope.trading.market_data.ctrader.CTraderAccountMarkets.AvailableMarket;
import com.hope.trading.market_data.ctrader.CTraderOpenApiClient.CTraderListedMarket;
import com.hope.trading.market_data.ctrader.CTraderOpenApiClient.CTraderSymbol;
import com.hope.trading.market_data.ctrader.authentication.CTraderEnvironment;
import com.hope.trading.market_data.ctrader.authentication.CTraderMarketDataProperties;
import com.hope.trading.market_data.helper.InstrumentProductType;
import com.hope.trading.market_data.helper.MarketProvider;
import com.hope.trading.market_data.helper.MarketStateBuilder;
import com.hope.trading.market_data.model.Market;
import com.hope.trading.market_data.service.MarketSynchronization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Story 0310, with the real table. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CTraderAccountMarketsTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T16:00:00Z"), ZoneOffset.UTC);

    @Autowired
    private JdbcTemplate jdbc;
    private final CTraderOpenApiClient client = mock(CTraderOpenApiClient.class);
    private final MarketSynchronization synchronization = mock(MarketSynchronization.class);
    private CTraderAddedMarkets added;
    private CTraderMarketData marketData;
    private CTraderAccountMarkets markets;

    @BeforeEach
    void setUp() {
        added = new CTraderAddedMarkets(jdbc, properties(77));
        marketData = new CTraderMarketData(client, properties(77), new MarketStateBuilder(), CLOCK, added);
        markets = new CTraderAccountMarkets(client, marketData, added, synchronization, CLOCK);
        List<CTraderListedMarket> listed = List.of(listed("EURUSD", "EUR", "USD"), listed("EURUSD.x", "EUR", "USD"),
                listed("USDJPY", "USD", "JPY"), listed("USDJPY.x", "USD", "JPY"), listed("US100.cash", "US100.cash", "USD"),
                listed("ODD", null, "USD"), new CTraderListedMarket("USDCHF", null, false, "USD", "CHF"));
        List<CTraderSymbol> symbols = new ArrayList<>();
        for (CTraderListedMarket market : listed) symbols.add(symbol(symbols.size() + 1, market.name(), 1_000));
        when(client.listedMarkets()).thenReturn(listed);
        when(client.symbols()).thenReturn(symbols);
        when(synchronization.synchronizeMarkets(MarketProvider.CTRADER)).thenAnswer(call -> marketData.getMarkets());
    }

    @Test
    void listsOnlyTheMarketsThatCanBeAdded() {
        // USD/JPY is in the settings without a product type: it is off, so the trader can add it.
        assertThat(markets.available()).extracting(AvailableMarket::providerName, AvailableMarket::symbol)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("US100.cash", "US100/USD"),
                        org.assertj.core.groups.Tuple.tuple("USDJPY", "USD/JPY"),
                        org.assertj.core.groups.Tuple.tuple("USDJPY.x", "USD/JPY"));
    }

    @Test
    void addsAMarketThatCanOnlyBeRead() {
        Market market = markets.add("USDJPY.x", InstrumentProductType.CFD);

        assertThat(market.getSymbol()).isEqualTo("USD/JPY");
        assertThat(market.getProviderSymbol()).isEqualTo("4");
        assertThat(market.getProductType()).isEqualTo(InstrumentProductType.CFD);
        assertThat(market.getContractMultiplier()).isNull();
        assertThat(marketData.getMarkets()).extracting(Market::getSymbol)
                .containsExactlyInAnyOrder("EUR/USD", "USD/JPY");
        assertThat(markets.available()).extracting(AvailableMarket::symbol).containsExactly("US100/USD");
        refused("CTRADER_MARKET_ALREADY_KNOWN", "USDJPY");
        // Another account does not have it.
        assertThat(new CTraderAddedMarkets(jdbc, properties(78)).all()).isEmpty();
    }

    @Test
    void refusesWithoutKeepingAnything() {
        refused("CTRADER_MARKET_NOT_FOUND", "NOTHING");
        refused("CTRADER_MARKET_NOT_FOUND", "USDCHF");
        refused("CTRADER_MARKET_NOT_USABLE", "ODD");
        refused("CTRADER_MARKET_ALREADY_KNOWN", "EURUSD.x");
        for (InstrumentProductType type : new InstrumentProductType[]{null, InstrumentProductType.LINEAR_PERPETUAL}) {
            assertThatThrownBy(() -> markets.add("USDJPY", type)).isInstanceOfSatisfying(
                    CTraderMarketRefusedException.class,
                    exception -> assertThat(exception.code()).isEqualTo("CTRADER_PRODUCT_TYPE_REQUIRED"));
        }
        // The account gives no volume limits: the catalogue leaves the market out.
        when(client.symbols()).thenReturn(List.of(symbol(3, "USDJPY", 0)));
        refused("CTRADER_MARKET_NOT_USABLE", "USDJPY");
        when(client.symbols()).thenThrow(new IllegalStateException("down"));
        refused("CTRADER_MARKETS_UNAVAILABLE", "USDJPY");
        when(client.listedMarkets()).thenThrow(new IllegalStateException("down"));
        refused("CTRADER_MARKETS_UNAVAILABLE", "USDJPY");
        assertThat(added.all()).isEmpty();
    }

    @Test
    void theSettingsWinWhenTheyTurnTheSameMarketOnLater() {
        CTraderMarketNames names = CTraderMarketNames.of(Map.of("USDJPY", "USD/JPY"), Map.of("USDJPY", "CFD"),
                name -> false, List.of(new CTraderAddedMarkets.AddedMarket("USDJPY.x", "USD/JPY",
                        InstrumentProductType.SPOT)));
        assertThat(names.symbols()).containsExactly(Map.entry("USDJPY", "USD/JPY"));
        assertThat(names.productTypes()).containsExactly(Map.entry("USDJPY", "CFD"));
    }

    private void refused(String code, String name) {
        assertThatThrownBy(() -> markets.add(name, InstrumentProductType.CFD)).isInstanceOfSatisfying(
                CTraderMarketRefusedException.class, exception -> assertThat(exception.code()).isEqualTo(code));
    }

    private static CTraderListedMarket listed(String name, String base, String quote) {
        return new CTraderListedMarket(name, null, true, base, quote);
    }

    private static CTraderSymbol symbol(long id, String name, long volume) {
        return new CTraderSymbol(id, name, 5, volume, volume * 1_000, volume);
    }

    private static CTraderMarketDataProperties properties(long account) {
        return new CTraderMarketDataProperties(CTraderEnvironment.DEMO, null, null, null, null, null, null, null, null,
                Map.of("EURUSD", "EUR/USD", "USDJPY", "USD/JPY"), Map.of("EURUSD", "CFD", "USDJPY", ""), null, null,
                null, account, 8, 720, false, 0, 0);
    }
}
