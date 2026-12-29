package com.hope.trading.market_data.ctrader;

import com.hope.trading.market_data.ctrader.authentication.CTraderMarketDataProperties;
import com.hope.trading.market_data.helper.InstrumentProductType;
import com.hope.trading.market_data.helper.MarketStateBuilder;
import com.hope.trading.market_data.model.Market;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.core.env.PropertiesPropertySource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Reads the real application.properties with the variables that docker-compose.yml gives (Story 0279). */
@ExtendWith(OutputCaptureExtension.class)
class CTraderMarketSettingsTest {
    private static final Instant NOW = Instant.parse("2027-01-10T12:00:00Z");
    private static final String GBPUSD_CONTRACT = "49411967|DEMO|GBPUSD|GBP/USD|CFD|1|1|2027-01-05|ACCEPTED";
    /** The defaults of docker-compose.yml. */
    private static final Map<String, Object> COMPOSE = Map.ofEntries(
            Map.entry("CTRADER_MARKET_DATA_ENVIRONMENT", "DEMO"),
            Map.entry("CTRADER_MARKET_DATA_EXTERNAL_ACCOUNT_ID", "49411967"),
            Map.entry("CTRADER_MARKET_DATA_SYMBOL_MAPPING_EURUSD", "EUR/USD"),
            Map.entry("CTRADER_MARKET_DATA_SYMBOL_MAPPING_GBPUSD", "GBP/USD"),
            Map.entry("CTRADER_MARKET_DATA_SYMBOL_MAPPING_XAUUSD", "XAU/USD"),
            Map.entry("CTRADER_MARKET_DATA_SYMBOL_MAPPING_US30_CASH", "US30/USD"),
            Map.entry("CTRADER_MARKET_DATA_SYMBOL_PRODUCT_TYPE_GBPUSD", ""),
            Map.entry("CTRADER_MARKET_DATA_SYMBOL_PRODUCT_TYPE_XAUUSD", ""),
            Map.entry("CTRADER_MARKET_DATA_MARKET_AUDUSD", "AUDUSD|AUD/USD"),
            Map.entry("CTRADER_MARKET_DATA_MARKET_USDJPY", "USDJPY|USD/JPY"),
            Map.entry("CTRADER_MARKET_DATA_MARKET_EURGBP", "EURGBP|EUR/GBP"),
            Map.entry("CTRADER_MARKET_DATA_MARKET_US100", "US100.cash|US100/USD"),
            Map.entry("CTRADER_MARKET_DATA_MARKET_US500", "US500.cash|US500/USD"),
            Map.entry("CTRADER_MARKET_DATA_MARKET_GER40", "GER40.cash|GER40/EUR"));
    private static final List<String> ACCOUNT = List.of("EURUSD", "GBPUSD", "XAUUSD", "AUDUSD", "USDJPY", "EURGBP",
            "US30.cash", "US100.cash", "US500.cash", "GER40.cash", "EURJPY");

    @Test
    void keepsTheSameMarketsWithoutANewSetting() {
        List<Market> markets = markets(ACCOUNT, Map.of());

        assertThat(markets).extracting(Market::getSymbol).containsExactly("EUR/USD", "US30/USD");
        Market euro = markets.getFirst();
        assertThat(euro.getContractMultiplier()).isEqualByComparingTo("1");
        assertThat(euro.getContractSourceId()).isEqualTo("market-data-contract:EUR/USD");
        assertThat(euro.getContractSourceVersion()).isEqualTo(1L);
        assertThat(euro.getContractObservedAt()).isEqualTo("1970-01-01T00:00:00Z");
        assertThat(euro.getQuantityUnit()).isEqualTo("UNDERLYING_UNITS");
    }

    @Test
    void switchesTheTenMarketsOnWithSettingsOnly() {
        List<Market> markets = markets(ACCOUNT, Map.of(
                "CTRADER_MARKET_DATA_MARKET_GBPUSD", "GBPUSD|GBP/USD|CFD",
                "CTRADER_MARKET_DATA_MARKET_XAUUSD", "XAUUSD | XAU/USD | CFD",
                "CTRADER_MARKET_DATA_MARKET_AUDUSD", "AUDUSD|AUD/USD|CFD",
                "CTRADER_MARKET_DATA_MARKET_USDJPY", "USDJPY|USD/JPY|CFD",
                "CTRADER_MARKET_DATA_MARKET_EURGBP", "EURGBP|EUR/GBP|CFD",
                "CTRADER_MARKET_DATA_MARKET_US100", "US100.cash|US100/USD|CFD",
                "CTRADER_MARKET_DATA_MARKET_US500", "US500.cash|US500/USD|CFD",
                "CTRADER_MARKET_DATA_MARKET_GER40", "GER40.cash|GER40/EUR|CFD"));

        assertThat(markets).hasSize(10).allSatisfy(
                market -> assertThat(market.getProductType()).isEqualTo(InstrumentProductType.CFD));
        assertThat(markets).filteredOn(market -> market.getContractMultiplier() != null)
                .extracting(Market::getSymbol).containsExactly("EUR/USD");
    }

    @Test
    void replacesTheNameOfAnOlderSetting() {
        List<Market> markets = markets(List.of("US30.cash", "DJ30"),
                Map.of("CTRADER_MARKET_DATA_MARKET_US30", "DJ30|US30/USD|CFD"));

        assertThat(markets).singleElement().satisfies(market -> {
            assertThat(market.getSymbol()).isEqualTo("US30/USD");
            assertThat(market.getProviderSymbol()).isEqualTo("2");
        });
    }

    @Test
    void givesEachMarketItsOwnContract() {
        Map<String, Object> settings = Map.of(
                "CTRADER_MARKET_DATA_CONTRACT_GBPUSD", GBPUSD_CONTRACT,
                "CTRADER_MARKET_DATA_CONTRACT_XAUUSD", "49411967|DEMO|XAUUSD|XAU/USD|CFD|100|2|2027-01-05|ACCEPTED");

        List<Market> markets = markets(ACCOUNT, settings);

        assertThat(markets).extracting(Market::getSymbol)
                .containsExactly("EUR/USD", "GBP/USD", "XAU/USD", "US30/USD");
        assertThat(markets.get(1).getContractMultiplier()).isEqualByComparingTo("1");
        assertThat(markets.get(1).getContractSourceId()).isEqualTo("market-data-contract:GBP/USD");
        assertThat(markets.get(1).getContractObservedAt()).isEqualTo("2027-01-05T00:00:00Z");
        assertThat(markets.get(2).getContractMultiplier()).isEqualByComparingTo("100");
        assertThat(markets.get(2).getContractSourceVersion()).isEqualTo(2L);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "1|DEMO|GBPUSD|GBP/USD|CFD|1|1|2027-01-05|ACCEPTED",
            "49411967|LIVE|GBPUSD|GBP/USD|CFD|1|1|2027-01-05|ACCEPTED",
            "49411967|DEMO|GBPUSD.x|GBP/USD|CFD|1|1|2027-01-05|ACCEPTED",
            "49411967|DEMO|GBPUSD|GBP/USD|CFD|1|1|2027-02-01|ACCEPTED"})
    void neverUsesTheContractOfAnotherAccountEnvironmentNameOrDate(String contract) {
        List<Market> markets = markets(ACCOUNT, Map.of("CTRADER_MARKET_DATA_MARKET_GBPUSD", "GBPUSD|GBP/USD|CFD",
                "CTRADER_MARKET_DATA_CONTRACT_GBPUSD", contract));

        assertThat(markets).filteredOn(market -> market.getSymbol().equals("GBP/USD")).singleElement()
                .satisfies(market -> assertThat(market.getContractMultiplier()).isNull());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "49411967|DEMO|GBPUSD|GBP/USD|CFD|1|1|2027-01-05|PROPOSED", "49411967|DEMO|GBPUSD|GBP/USD|CFD|1|1|2027-01-05",
            "49411967|DEMO|GBPUSD|GBP/USD|CFD|0|1|2027-01-05|ACCEPTED", "49411967|DEMO|GBPUSD|GBP/USD|CFD|x|1|2027-01-05|ACCEPTED",
            "49411967|DEMO|GBPUSD|GBP/USD|CFD|1|1|05/01/2027|ACCEPTED", "49411967|TEST|GBPUSD|GBP/USD|CFD|1|1|2027-01-05|ACCEPTED"})
    void refusesAnIncompleteContract(String contract) {
        assertThatThrownBy(() -> properties(Map.of("CTRADER_MARKET_DATA_CONTRACT_GBPUSD", contract)))
                .hasRootCauseInstanceOf(Exception.class)
                .hasStackTraceContaining("Invalid cTrader setting \"" + contract);
    }

    @Test
    void refusesAMarketThatIsNotClear() {
        for (String market : List.of("AUDUSD", "AUDUSD|AUDUSD|CFD", "|AUD/USD|CFD", "AUDUSD|AUD/USD|CFD|more")) {
            assertThatThrownBy(() -> properties(Map.of("CTRADER_MARKET_DATA_MARKET_AUDUSD", market)))
                    .as(market).hasStackTraceContaining("Invalid cTrader setting");
        }
        assertThatThrownBy(() -> properties(Map.of("CTRADER_MARKET_DATA_MARKET_AUDUSD", "OTHER|EUR/GBP|CFD")))
                .hasStackTraceContaining("Duplicate cTrader market setting");
    }

    @Test
    void namesWhatIsMissingOnceWithoutStoppingTheOthers(CapturedOutput output) {
        List<String> account = new ArrayList<>(List.of("EURUSD", "GBPUSD", "NAS100", "AUDUSD.pro"));
        CTraderMarketData provider = provider(account,
                Map.of("CTRADER_MARKET_DATA_MARKET_GBPUSD", "GBPUSD|GBP/USD|CFD"));

        assertThat(provider.getMarkets()).extracting(Market::getSymbol).containsExactly("EUR/USD", "GBP/USD");
        provider.getMarkets();

        assertThat(output.getOut())
                .contains("market=EUR/USD providerSymbol=EURUSD state=READY")
                .contains("market=GBP/USD providerSymbol=GBPUSD state=READ_ONLY_WITHOUT_CONTRACT")
                .contains("market=US100/USD providerSymbol=US100.cash state=NAME_NOT_FOUND similarNames=[NAS100]")
                .contains("market=AUD/USD providerSymbol=AUDUSD state=NAME_NOT_FOUND similarNames=[AUDUSD.pro]")
                .contains("market=GER40/EUR providerSymbol=GER40.cash state=NAME_NOT_FOUND similarNames=[]")
                .containsOnlyOnce("market=EUR/USD");

        account.add("USDJPY");
        provider.getMarkets();
        assertThat(output.getOut())
                .contains("market=USD/JPY providerSymbol=USDJPY state=OFF_NOT_CLASSIFIED_OR_REJECTED");
    }

    @Test
    void leavesOutOnlyTheMarketWithoutVolumeLimits() {
        CTraderMarketData provider = new CTraderMarketData(client(() -> List.of(
                new CTraderOpenApiClient.CTraderSymbol(1, "EURUSD", 5, 0, 0, 0),
                new CTraderOpenApiClient.CTraderSymbol(2, "US30.cash", 2, 100, 1000, 100))),
                properties(Map.of()), new MarketStateBuilder(), Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(provider.getMarkets()).extracting(Market::getSymbol).containsExactly("US30/USD");
    }

    private static List<Market> markets(List<String> account, Map<String, Object> settings) {
        return provider(account, settings).getMarkets();
    }

    private static CTraderMarketData provider(List<String> account, Map<String, Object> settings) {
        return new CTraderMarketData(client(() -> Stream.iterate(0, index -> index < account.size(), index -> index + 1)
                .map(index -> new CTraderOpenApiClient.CTraderSymbol(index + 1, account.get(index), 5, 100, 100_000, 100))
                .toList()), properties(settings), new MarketStateBuilder(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static CTraderOpenApiClient client(java.util.function.Supplier<List<CTraderOpenApiClient.CTraderSymbol>> symbols) {
        CTraderOpenApiClient client = org.mockito.Mockito.mock(CTraderOpenApiClient.class);
        org.mockito.Mockito.when(client.symbols()).thenAnswer(call -> symbols.get());
        return client;
    }

    private static CTraderMarketDataProperties properties(Map<String, Object> settings) {
        Map<String, Object> variables = new HashMap<>(COMPOSE);
        variables.putAll(settings);
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("variables", variables));
        try {
            environment.getPropertySources().addLast(new PropertiesPropertySource("application",
                    PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"))));
        } catch (java.io.IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
        return Binder.get(environment).bind("ctrader.market-data", CTraderMarketDataProperties.class).get();
    }
}
