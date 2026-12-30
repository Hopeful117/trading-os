package com.hope.trading.market_data.controller;

import com.hope.trading.market_data.exception.MarketDataExceptionHandler;
import com.hope.trading.market_data.exception.MarketDataProviderException;
import com.hope.trading.market_data.helper.MarketMapper;
import com.hope.trading.market_data.helper.MarketProvider;
import com.hope.trading.market_data.model.Market;
import com.hope.trading.market_data.model.MarketStreamRequest;
import com.hope.trading.market_data.model.OhlcEvent;
import com.hope.trading.market_data.model.OhlcInterval;
import com.hope.trading.market_data.service.MarketHistoryService;
import com.hope.trading.market_data.service.MarketService;
import com.hope.trading.market_data.service.MarketSubscriptionService;
import com.hope.trading.market_data.service.MarketSynchronization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * STORY-0020A-3C: the market catalogue is the entry point of every trader
 * journey — protects catalogue listing, instrument lookup, sync trigger,
 * subscription lifecycle and OHLC history contracts.
 */
class MarketControllerTest {

    private final MarketSynchronization synchronization = mock(MarketSynchronization.class);
    private final MarketService marketService = mock(MarketService.class);
    private final MarketSubscriptionService subscriptionService =
            mock(MarketSubscriptionService.class);
    private final MarketHistoryService historyService = mock(MarketHistoryService.class);

    private MockMvc mockMvc;

    private final UUID marketId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new MarketController(
                synchronization, marketService, new MarketMapper(),
                        subscriptionService, historyService))
                .setControllerAdvice(new MarketDataExceptionHandler())
                .build();
    }

    private Market market() {
        Market market = new Market();
        market.setMarketId(marketId);
        market.setProvider(MarketProvider.KRAKEN);
        market.setSymbol("XBT/EUR");
        market.setBaseAsset("XBT");
        market.setQuoteAsset("EUR");
        return market;
    }

    @Test
    void catalogueIsListed() throws Exception {
        when(marketService.findAll()).thenReturn(List.of(market()));

        mockMvc.perform(get("/api/v1/markets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].symbol").value("XBT/EUR"));
    }

    @Test
    void catalogueCanBeFilteredByCanonicalInstrument() throws Exception {
        Market matching = market();
        Market other = market();
        other.setMarketId(UUID.randomUUID());
        other.setSymbol("ETH/EUR");
        when(marketService.findAll()).thenReturn(List.of(matching, other));

        mockMvc.perform(get("/api/v1/markets").param("instrument", "XBT/EUR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].symbol").value("XBT/EUR"))
                .andExpect(jsonPath("$[1]").doesNotExist());
    }

    @Test
    void marketsCanBeLoadedByIdsWithoutLoadingTheWholeCatalogue() throws Exception {
        when(marketService.findByIds(java.util.Set.of(marketId))).thenReturn(List.of(market()));

        mockMvc.perform(get("/api/v1/markets/by-ids").param("ids", marketId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].marketId").value(marketId.toString()))
                .andExpect(jsonPath("$[0].symbol").value("XBT/EUR"));

        verify(marketService).findByIds(java.util.Set.of(marketId));
    }

    @Test
    void duplicateDisplaySymbolsWithDifferentProviderIdsAreNotResolvedForExecution() throws Exception {
        Market first = market();
        first.setProviderSymbol("7");
        first.setProductType(com.hope.trading.market_data.helper.InstrumentProductType.CFD);
        Market second = market();
        second.setMarketId(UUID.randomUUID());
        second.setProviderSymbol("8");
        second.setProductType(com.hope.trading.market_data.helper.InstrumentProductType.CFD);
        when(marketService.findAll()).thenReturn(List.of(first, second));

        mockMvc.perform(get("/api/v1/markets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].providerSymbol").value("7"))
                .andExpect(jsonPath("$[0].identityResolved").value(false))
                .andExpect(jsonPath("$[0].marketState.tradable").value(false))
                .andExpect(jsonPath("$[1].providerSymbol").value("8"))
                .andExpect(jsonPath("$[1].identityResolved").value(false));
    }

    @Test
    void unknownMarketFailsExplicitly() {
        when(marketService.findById(marketId)).thenReturn(Optional.empty());

        // Current contract: unknown market surfaces a raw RuntimeException
        // (no dedicated @ExceptionHandler exists for this controller).
        assertThatThrownBy(() -> mockMvc.perform(
                get("/api/v1/markets/" + marketId)))
                .hasCauseInstanceOf(RuntimeException.class)
                .hasMessageContaining("Market not found");
    }

    @Test
    void synchronizeTriggersCatalogueSync() throws Exception {
        mockMvc.perform(post("/api/v1/markets/synchronize"))
                .andExpect(status().isOk());

        verify(synchronization).synchronizeMarkets();
    }

    @Test
    void subscriptionLifecycleDelegatesToSubscriptionService() throws Exception {
        mockMvc.perform(post("/api/v1/markets/" + marketId + "/subscriptions")
                        .contentType("application/json")
                        .content("""
                            {"type":"TICKER","parameters":{"interval":null,"depth":null}}
                            """))
                .andExpect(status().isNoContent());
        verify(subscriptionService).subscribe(
                org.mockito.ArgumentMatchers.eq(marketId),
                org.mockito.ArgumentMatchers.any(MarketStreamRequest.class));

        mockMvc.perform(org.springframework.test.web.servlet.request
                        .MockMvcRequestBuilders.delete(
                                "/api/v1/markets/" + marketId + "/subscriptions")
                        .contentType("application/json")
                        .content("""
                            {"type":"TICKER","parameters":{"interval":null,"depth":null}}
                            """))
                .andExpect(status().isNoContent());
        verify(subscriptionService).unsubscribe(
                org.mockito.ArgumentMatchers.eq(marketId),
                org.mockito.ArgumentMatchers.any(MarketStreamRequest.class));
    }

    @Test
    void unsupportedSubscriptionReturnsNotImplemented() throws Exception {
        doThrow(new UnsupportedOperationException("Futures OHLC feed is unsupported"))
                .when(subscriptionService).subscribe(any(), any());

        mockMvc.perform(post("/api/v1/markets/" + marketId + "/subscriptions")
                        .contentType("application/json")
                        .content("""
                            {"type":"OHLC","parameters":{"interval":60,"depth":null}}
                            """))
                .andExpect(status().isNotImplemented());
    }

    @Test
    void providerTimeoutIsNotReportedAsAuthorizationFailure() throws Exception {
        doThrow(new MarketDataProviderException(
                MarketDataProviderException.PROVIDER_TIMEOUT,
                "cTrader Open API response timed out"))
                .when(subscriptionService).subscribe(any(), any());

        mockMvc.perform(post("/api/v1/markets/" + marketId + "/subscriptions")
                        .contentType("application/json")
                        .content("""
                            {"type":"TICKER","parameters":null}
                            """))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PROVIDER_TIMEOUT"));
    }

    @Test
    void ohlcHistoryIsExposedWithIntervalAndLimit() throws Exception {
        var event = new OhlcEvent(
                marketId, com.hope.trading.market_data.helper.MarketProvider.KRAKEN,
                "XBT/EUR", OhlcInterval.FIFTEEN_MINUTES,
                Instant.now(), Instant.now().plusSeconds(900),
                new BigDecimal("100"), new BigDecimal("110"),
                new BigDecimal("95"), new BigDecimal("105"),
                new BigDecimal("12.5"), new BigDecimal("102"), 42,
                true, Instant.now());
        when(historyService.findOhlcHistory(marketId,
                OhlcInterval.FIFTEEN_MINUTES, 50)).thenReturn(List.of(event));

        mockMvc.perform(get("/api/v1/markets/" + marketId + "/ohlc")
                        .param("interval", "FIFTEEN_MINUTES")
                        .param("limit", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].close").value(105));
    }

    @Test
    void historyBetweenTwoDatesGivesOnlyClosedCandles() throws Exception {
        Instant from = Instant.parse("2026-10-01T00:00:00Z");
        Instant to = Instant.parse("2026-10-31T00:00:00Z");
        when(historyService.findOhlcHistoryRange(marketId, OhlcInterval.ONE_HOUR, from, to, 720))
                .thenReturn(List.of(hour(from, true), hour(from.plusSeconds(3600), false)));

        mockMvc.perform(range("2026-10-01T00:00:00Z", "2026-10-31T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].high").value(1.2));
    }

    @Test
    void historyRefusesALongReversedOrFuturePeriodBeforeAskingTheProvider() throws Exception {
        mockMvc.perform(range("2026-10-01T00:00:00Z", "2026-10-31T01:00:00Z")).andExpect(status().isBadRequest());
        mockMvc.perform(range("2026-10-02T00:00:00Z", "2026-10-01T00:00:00Z")).andExpect(status().isBadRequest());
        String tomorrow = Instant.now().plusSeconds(86_400).toString();
        mockMvc.perform(range(Instant.now().toString(), tomorrow)).andExpect(status().isBadRequest());

        verifyNoInteractions(historyService);
    }

    private MockHttpServletRequestBuilder range(String from, String to) {
        return get("/api/v1/markets/" + marketId + "/ohlc/range")
                .param("interval", "ONE_HOUR").param("fromInclusive", from).param("toExclusive", to);
    }

    private OhlcEvent hour(Instant open, boolean closed) {
        return new OhlcEvent(marketId, MarketProvider.CTRADER, "EUR/USD", OhlcInterval.ONE_HOUR,
                open, open.plusSeconds(3600), new BigDecimal("1.1"), new BigDecimal("1.2"),
                new BigDecimal("1.0"), new BigDecimal("1.15"), BigDecimal.TEN, null, null, closed, open);
    }
}
