package com.hope.trading.market_data.ctrader;

import com.hope.trading.market_data.helper.InstrumentProductType;
import com.hope.trading.market_data.helper.MarketStateBuilder;
import com.hope.trading.market_data.helper.MarketProvider;
import com.hope.trading.market_data.helper.TradingStatus;
import com.hope.trading.market_data.model.Market;
import com.hope.trading.market_data.model.MarketConstraints;
import com.hope.trading.market_data.model.MarketStreamParameters;
import com.hope.trading.market_data.model.MarketStreamRequest;
import com.hope.trading.market_data.model.MarketStreamType;
import com.hope.trading.market_data.model.OrderBookKey;
import com.hope.trading.market_data.model.OhlcEvent;
import com.hope.trading.market_data.model.TickerEvent;
import com.hope.trading.market_data.service.OhlcEventPublisher;
import com.hope.trading.market_data.service.OrderBookEventPublisher;
import com.hope.trading.market_data.service.OrderBookEvidenceCaptureService;
import com.hope.trading.market_data.service.OrderBookStateService;
import com.hope.trading.market_data.service.TickerEventPublisher;
import com.hope.trading.market_data.ctrader.authentication.CTraderEnvironment;
import com.hope.trading.market_data.ctrader.authentication.CTraderMarketDataProperties;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CTraderDataStreamProviderTest {
    private static final Instant RECEIVED = Instant.parse("2026-10-25T12:00:00Z");
    private static final MarketStreamRequest TICKER = new MarketStreamRequest(MarketStreamType.TICKER, null);

    @Test
    void completesAQuoteWithTheLastKnownOtherSide() {
        Fixture fixture = new Fixture();
        fixture.provider.subscribe(List.of(fixture.market), TICKER).block();

        fixture.emit(quote(123450L, null, RECEIVED.minusSeconds(3)));
        assertThat(fixture.tickers).isEmpty();
        fixture.emit(quote(null, 123550L, RECEIVED.minusSeconds(2)));
        fixture.emit(quote(123460L, null, RECEIVED.minusSeconds(1)));
        fixture.emit(quote(null, null, RECEIVED));

        assertThat(fixture.tickers).hasSize(2);
        assertThat(fixture.tickers.getFirst().bid()).isEqualByComparingTo("1.2345");
        assertThat(fixture.tickers.getFirst().ask()).isEqualByComparingTo("1.2355");
        assertThat(fixture.tickers.getLast().bid()).isEqualByComparingTo("1.2346");
        assertThat(fixture.tickers.getLast().ask()).isEqualByComparingTo("1.2355");
        assertThat(fixture.tickers.getLast().occurredAt()).isEqualTo(RECEIVED.minusSeconds(1));
        assertThat(fixture.tickers.getLast().last()).isNull();
        assertThat(fixture.tickers.getLast().fetchedAt()).isEqualTo(RECEIVED);
        assertThat(fixture.tickers.getLast().providerSymbol()).isEqualTo("42");
    }

    @Test
    void doesNotPublishABidAboveTheAskWhileTheOtherSideIsStillComing() {
        Fixture fixture = new Fixture();
        fixture.provider.subscribe(List.of(fixture.market), TICKER).block();

        fixture.emit(quote(123450L, 123460L, RECEIVED));
        fixture.emit(quote(123470L, null, RECEIVED));
        assertThat(fixture.tickers).hasSize(1);
        fixture.emit(quote(null, 123480L, RECEIVED));

        assertThat(fixture.tickers).hasSize(2);
        assertThat(fixture.tickers.getLast().bid()).isEqualByComparingTo("1.2347");
        assertThat(fixture.tickers.getLast().ask()).isEqualByComparingTo("1.2348");
    }

    @Test
    void doesNotCompleteAQuoteWithAPriceOfThePreviousConnection() throws Exception {
        Fixture fixture = new Fixture();
        fixture.provider.subscribe(List.of(fixture.market), TICKER).block();
        fixture.emit(quote(123450L, 123550L, RECEIVED));

        fixture.terminate();
        fixture.awaitStreamCount(2);
        fixture.awaitSpotSubscription(42);
        fixture.emit(quote(123460L, null, RECEIVED));

        assertThat(fixture.tickers).hasSize(1);
    }

    @Test
    void doesNotCompleteAQuoteWithAPriceReceivedBeforeTheMarketWasLeft() {
        Fixture fixture = new Fixture();
        fixture.provider.subscribe(List.of(fixture.market), TICKER).block();
        fixture.emit(quote(123450L, 123550L, RECEIVED));

        fixture.provider.unsubscribe(List.of(fixture.market), TICKER).block();
        fixture.emit(quote(null, 123560L, RECEIVED));
        fixture.provider.subscribe(List.of(fixture.market), TICKER).block();
        fixture.emit(quote(123460L, null, RECEIVED));

        assertThat(fixture.tickers).hasSize(1);
    }

    private static CTraderOpenApiClient.CTraderSpotEvent quote(Long bid, Long ask, Instant occurredAt) {
        return new CTraderOpenApiClient.CTraderSpotEvent(42, bid, ask, occurredAt);
    }

    @Test
    void keepsTradabilityUnknownWhenACompleteSpotArrives() {
        Fixture fixture = new Fixture();
        fixture.market.setMarketState(new MarketStateBuilder().buildUnknownState());
        fixture.provider.subscribe(List.of(fixture.market), new MarketStreamRequest(MarketStreamType.TICKER, null)).block();

        fixture.emit(new CTraderOpenApiClient.CTraderSpotEvent(42, 123450L, 123550L, RECEIVED));

        assertThat(fixture.market.getMarketState().isTradable()).isFalse();
        assertThat(fixture.market.getMarketState().getTradingStatus())
                .isEqualTo(com.hope.trading.market_data.helper.TradingStatus.UNKNOWN);
    }

    @Test
    void keepsAQuietMarketOpenWhileTheConnectionIsAlive() {
        Fixture fixture = new Fixture();
        fixture.client.symbol = openSymbol();
        fixture.provider.subscribe(List.of(fixture.market), TICKER).block();
        fixture.client.current.silence = java.time.Duration.ofSeconds(31);

        fixture.provider.refreshScheduledMarketStates();

        assertThat(fixture.market.getMarketState().getTradingStatus()).isEqualTo(TradingStatus.OPEN);
        assertThat(fixture.client.current.closed).isFalse();
        assertThat(fixture.tickers).isEmpty();
    }

    @Test
    void replacesAConnectionThatReceivesNothingAndRestoresTheStateWithoutAPrice() throws Exception {
        Fixture fixture = new Fixture(new java.time.Duration[]{java.time.Duration.ofMillis(100)});
        fixture.client.symbol = openSymbol();
        fixture.provider.subscribe(List.of(fixture.market), TICKER).block();
        FakeStream silent = fixture.client.current;
        silent.silence = java.time.Duration.ofSeconds(46);

        fixture.provider.refreshScheduledMarketStates();

        assertThat(fixture.market.getMarketState().getTradingStatus()).isEqualTo(TradingStatus.UNKNOWN);
        assertThat(silent.closed).isTrue();
        fixture.awaitStreamCount(2);
        fixture.awaitStatus(TradingStatus.OPEN);
        assertThat(fixture.tickers).isEmpty();
    }

    @Test
    void anOpenScheduleStaysUnknownWithoutAConnection() {
        Fixture fixture = new Fixture(new java.time.Duration[]{java.time.Duration.ofMinutes(1)});
        fixture.client.symbol = openSymbol();
        fixture.provider.subscribe(List.of(fixture.market), TICKER).block();
        fixture.terminate();
        List<TradingStatus> stored = new ArrayList<>();
        doAnswer(invocation -> stored.add(
                invocation.getArgument(0, Market.class).getMarketState().getTradingStatus()))
                .when(fixture.tickerPublisher).persistMarketState(any());

        fixture.provider.refreshScheduledMarketStates();

        assertThat(stored).containsExactly(TradingStatus.UNKNOWN);
    }

    @Test
    void twoMarketsWithTheSameProviderSymbolBothReceiveThePriceThroughOneSubscription() {
        Fixture fixture = new Fixture();
        Market cfd = fixture.market("EUR/USD", 42);
        fixture.provider.subscribe(List.of(fixture.market), TICKER).block();
        fixture.provider.subscribe(List.of(cfd), TICKER).block();

        fixture.emit(new CTraderOpenApiClient.CTraderSpotEvent(42, 123450L, 123550L, RECEIVED));

        assertThat(fixture.tickers).extracting(TickerEvent::marketId)
                .containsExactlyInAnyOrder(fixture.market.getMarketId(), cfd.getMarketId());
        assertThat(fixture.client.current.spotSubscriptionBatches).containsExactly(List.of(42L));

        fixture.provider.unsubscribe(List.of(fixture.market), TICKER).block();
        assertThat(fixture.client.current.unsubscribedSpots).isEmpty();
        fixture.tickers.clear();
        fixture.emit(new CTraderOpenApiClient.CTraderSpotEvent(42, 123460L, 123560L, RECEIVED));
        assertThat(fixture.tickers).extracting(TickerEvent::marketId).containsExactly(cfd.getMarketId());

        fixture.provider.unsubscribe(List.of(cfd), TICKER).block();
        assertThat(fixture.client.current.unsubscribedSpots).containsExactly(42L);
    }

    @Test
    void twoMarketsWithTheSameProviderSymbolKeepTheirOwnOrderBook() {
        Fixture fixture = new Fixture();
        Market cfd = fixture.market("EUR/USD", 42);
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.ORDER_BOOK,
                new MarketStreamParameters(null, 2));
        fixture.provider.subscribe(List.of(fixture.market), request).block();
        fixture.provider.subscribe(List.of(cfd), request).block();

        fixture.emit(new CTraderOpenApiClient.CTraderDepthEvent(42,
                List.of(new CTraderOpenApiClient.CTraderDepthQuote(1, 123450L, null, 100),
                        new CTraderOpenApiClient.CTraderDepthQuote(2, null, 123550L, 200)), List.of()));

        verify(fixture.evidenceCapture, org.mockito.Mockito.times(2)).acceptLocalSnapshot(any());
        fixture.provider.unsubscribe(List.of(fixture.market), request).block();
        verify(fixture.evidenceCapture).invalidate(new OrderBookKey(fixture.market.getMarketId(), 2));
        verify(fixture.evidenceCapture, never()).invalidate(new OrderBookKey(cfd.getMarketId(), 2));
        assertThat(fixture.client.current.unsubscribedDepths).isEmpty();
    }

    @Test
    void keepsClosedStateWhenProviderIsSilentOutsideBrokerSession() {
        Fixture fixture = new Fixture();
        fixture.client.symbol = new CTraderOpenApiClient.CTraderSymbol(42, "EURUSD", 5, 1, 2, 1,
                "ENABLED", "UTC", List.of(new CTraderOpenApiClient.CTraderInterval(
                        86_400 + 9 * 3_600, 86_400 + 17 * 3_600)), List.of());
        fixture.provider.subscribe(List.of(fixture.market), new MarketStreamRequest(MarketStreamType.TICKER, null)).block();

        fixture.provider.refreshScheduledMarketStates();

        assertThat(fixture.market.getMarketState().getTradingStatus())
                .isEqualTo(com.hope.trading.market_data.helper.TradingStatus.CLOSED);
        assertThat(fixture.market.getMarketState().isTradable()).isFalse();
    }

    @Test
    void keepsClosedForexClosedWhenFreshQuotesArrive() {
        Fixture fixture = new Fixture();
        fixture.client.symbol = new CTraderOpenApiClient.CTraderSymbol(42, "EURUSD", 5, 1, 2, 1,
                "ENABLED", "UTC", List.of(new CTraderOpenApiClient.CTraderInterval(
                86_400 + 9 * 3_600, 86_400 + 17 * 3_600)), List.of());
        fixture.market.setMarketState(com.hope.trading.market_data.model.MarketState.builder()
                .tradingStatus(com.hope.trading.market_data.helper.TradingStatus.CLOSED)
                .tradable(false)
                .closureReason(com.hope.trading.market_data.helper.MarketClosureReason.WEEKEND)
                .lastUpdated(RECEIVED).build());
        fixture.provider.subscribe(List.of(fixture.market), new MarketStreamRequest(MarketStreamType.TICKER, null)).block();

        fixture.emit(new CTraderOpenApiClient.CTraderSpotEvent(42, 123450L, 123550L, RECEIVED));

        assertThat(fixture.market.getMarketState().isTradable()).isFalse();
        assertThat(fixture.market.getMarketState().getTradingStatus())
                .isEqualTo(com.hope.trading.market_data.helper.TradingStatus.CLOSED);
        assertThat(fixture.market.getMarketState().getClosureReason())
                .isEqualTo(com.hope.trading.market_data.helper.MarketClosureReason.OUTSIDE_TRADING_HOURS);
    }

    @Test
    void keepsCryptoUnknownWhenFreshQuotesArriveWithoutAuthoritativeStatus() {
        Fixture fixture = new Fixture();
        fixture.market.setSymbol("BTC/USD");
        fixture.market.setMarketState(new MarketStateBuilder().buildUnknownState());
        fixture.provider.subscribe(List.of(fixture.market), new MarketStreamRequest(MarketStreamType.TICKER, null)).block();

        fixture.emit(new CTraderOpenApiClient.CTraderSpotEvent(42, 123450L, 123550L, RECEIVED));

        assertThat(fixture.market.getMarketState().isTradable()).isFalse();
        assertThat(fixture.market.getMarketState().getTradingStatus())
                .isEqualTo(com.hope.trading.market_data.helper.TradingStatus.UNKNOWN);
    }

    @Test
    void publishesFormingBarsAndClosesThePreviousBarOnlyWhenNextProviderBarArrives() {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.OHLC,
                new MarketStreamParameters(1, null));
        fixture.provider.subscribe(List.of(fixture.market), request).block();

        fixture.emit(bar(600, 100, RECEIVED.minusSeconds(30)));
        fixture.emit(bar(600, 100, RECEIVED.minusSeconds(30)));
        fixture.emit(bar(660, 110, RECEIVED));
        fixture.emit(bar(600, 100, RECEIVED.minusSeconds(29)));

        assertThat(fixture.ohlc).hasSize(3);
        assertThat(fixture.ohlc.get(0).closed()).isFalse();
        assertThat(fixture.ohlc.get(1).closed()).isTrue();
        assertThat(fixture.ohlc.get(1).closeTime()).isEqualTo(Instant.ofEpochSecond(660));
        assertThat(fixture.ohlc.get(2).closed()).isFalse();
    }

    @Test
    void usesSpotBidAsFormingCloseWhenProviderOmitsDeltaClose() {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.OHLC,
                new MarketStreamParameters(1, null));
        fixture.provider.subscribe(List.of(fixture.market), request).block();

        fixture.emit(new CTraderOpenApiClient.CTraderLiveTrendbarEvent(42, "M1",
                new CTraderOpenApiClient.CTraderTrendbar(600, 100, 300, 10000, 0, 100),
                RECEIVED, 123450L, false));

        assertThat(fixture.ohlc).hasSize(1);
        assertThat(fixture.ohlc.getFirst().closed()).isFalse();
        assertThat(fixture.ohlc.getFirst().close()).isEqualByComparingTo("1.2345");
    }

    @Test
    void deduplicatesRepeatedFormingUpdatesWithoutDeltaClose() {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.OHLC,
                new MarketStreamParameters(1, null));
        fixture.provider.subscribe(List.of(fixture.market), request).block();
        CTraderOpenApiClient.CTraderTrendbar bar =
                new CTraderOpenApiClient.CTraderTrendbar(600, 100, 300, 10000, 0, 100);

        fixture.emit(new CTraderOpenApiClient.CTraderLiveTrendbarEvent(42, "M1", bar,
                RECEIVED, 123450L, false));
        fixture.emit(new CTraderOpenApiClient.CTraderLiveTrendbarEvent(42, "M1", bar,
                RECEIVED, 123450L, false));

        assertThat(fixture.ohlc).hasSize(1);
    }

    @Test
    void doesNotDuplicateSubscriptionsAndReplaysThemAfterTermination() throws Exception {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market), request).block();
        fixture.provider.subscribe(List.of(fixture.market), request).block();
        assertThat(fixture.client.streams.getFirst().spotSubscriptions).containsExactly(42L);

        fixture.terminate();
        Thread.sleep(1_200);
        assertThat(fixture.client.streams).hasSize(2);
        assertThat(fixture.client.streams.get(1).spotSubscriptions).containsExactly(42L);
    }

    @Test
    void coordinatesConcurrentSpotBootstrapAcrossTickerAndOhlcDemand() throws Exception {
        Fixture fixture = new Fixture();
        fixture.client.spotStarted = new CountDownLatch(1);
        fixture.client.allowSpot = new CountDownLatch(1);

        CompletableFuture<Void> ticker = CompletableFuture.runAsync(() ->
                fixture.provider.subscribe(List.of(fixture.market),
                        new MarketStreamRequest(MarketStreamType.TICKER, null)).block());
        assertThat(fixture.client.spotStarted.await(2, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Void> ohlc = CompletableFuture.runAsync(() ->
                fixture.provider.subscribe(List.of(fixture.market),
                        new MarketStreamRequest(MarketStreamType.OHLC,
                                new MarketStreamParameters(1, null))).block());
        fixture.client.allowSpot.countDown();

        ticker.join();
        ohlc.join();

        assertThat(fixture.client.current.spotSubscriptionBatches).hasSize(1);
    }

    @Test
    void failedSpotBootstrapCanBeRetried() {
        Fixture fixture = new Fixture();
        fixture.client.failSpotSubscription = true;

        assertThatThrownBy(() -> fixture.provider.subscribe(List.of(fixture.market),
                new MarketStreamRequest(MarketStreamType.TICKER, null)).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("spot subscription failed");

        fixture.client.failSpotSubscription = false;
        fixture.provider.subscribe(List.of(fixture.market),
                new MarketStreamRequest(MarketStreamType.TICKER, null)).block();

        assertThat(fixture.client.current.spotSubscriptionBatches).hasSize(2);
    }

    @Test
    void failedOhlcSetupPreservesPreExistingSharedSpotSubscription() {
        Fixture fixture = new Fixture();
        MarketStreamRequest ticker = new MarketStreamRequest(MarketStreamType.TICKER, null);
        MarketStreamRequest ohlc = new MarketStreamRequest(MarketStreamType.OHLC,
                new MarketStreamParameters(1, null));
        fixture.provider.subscribe(List.of(fixture.market), ticker).block();
        fixture.client.failTrendbarSubscription = true;

        assertThatThrownBy(() -> fixture.provider.subscribe(List.of(fixture.market), ohlc).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("trendbar subscription failed");

        fixture.provider.subscribe(List.of(fixture.market), ticker).block();

        assertThat(fixture.client.current.spotSubscriptionBatches).hasSize(1);
        assertThat(fixture.client.current.unsubscribedSpots).isEmpty();
    }

    @Test
    void failedOhlcSetupRestartsSessionForOperationOwnedSpotAndAllowsRetry() {
        Fixture fixture = new Fixture();
        MarketStreamRequest ohlc = new MarketStreamRequest(MarketStreamType.OHLC,
                new MarketStreamParameters(1, null));
        fixture.client.failTrendbarSubscription = true;

        assertThatThrownBy(() -> fixture.provider.subscribe(List.of(fixture.market), ohlc).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("trendbar subscription failed");

        fixture.client.failTrendbarSubscription = false;
        fixture.provider.subscribe(List.of(fixture.market), ohlc).block();

        assertThat(fixture.client.streams).hasSize(2);
        assertThat(fixture.client.streams.get(0).closed).isTrue();
        assertThat(fixture.client.streams.get(1).spotSubscriptionBatches).containsExactly(List.of(42L));
        assertThat(fixture.client.streams.get(1).trendbarSubscriptions).containsExactly("42:M1");
    }

    @Test
    void batchesSpotSubscriptionsForMultipleMarkets() {
        Fixture fixture = new Fixture();
        Market secondMarket = Market.builder().marketId(UUID.randomUUID()).provider(MarketProvider.CTRADER)
                .symbol("GBP/USD").providerSymbol("43").baseAsset("GBP").quoteAsset("USD")
                .productType(InstrumentProductType.SPOT)
                .marketConstraints(fixture.market.getMarketConstraints())
                .marketState(fixture.market.getMarketState()).build();

        fixture.provider.subscribe(List.of(fixture.market, secondMarket),
                new MarketStreamRequest(MarketStreamType.TICKER, null)).block();

        assertThat(fixture.client.streams.getFirst().spotSubscriptionBatches)
                .containsExactly(List.of(42L, 43L));
    }

    @Test
    void unsubscribesFinalSpotDemandWithoutClosingTheSharedStream() {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market), request).block();

        fixture.provider.unsubscribe(List.of(fixture.market), request).block();

        assertThat(fixture.client.streams).hasSize(1);
        assertThat(fixture.client.current.closed).isFalse();
        assertThat(fixture.client.current.unsubscribedSpots).containsExactly(42L);
    }

    @Test
    void preservesRemainingSpotDemandWhenOneMarketIsReleased() {
        Fixture fixture = new Fixture();
        Market second = Market.builder().marketId(UUID.randomUUID()).provider(MarketProvider.CTRADER)
                .symbol("GBP/USD").providerSymbol("43").baseAsset("GBP").quoteAsset("USD")
                .productType(InstrumentProductType.SPOT)
                .marketConstraints(fixture.market.getMarketConstraints())
                .marketState(fixture.market.getMarketState()).build();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market, second), request).block();

        fixture.provider.unsubscribe(List.of(fixture.market), request).block();

        assertThat(fixture.client.streams).hasSize(1);
        assertThat(fixture.client.current.unsubscribedSpots).containsExactly(42L);
        assertThat(fixture.client.current.spotSubscriptions).containsExactly(42L, 43L);
    }

    @Test
    void preservesSharedSpotDemandUntilTheLastTickerOrOhlcConsumerReleases() {
        Fixture fixture = new Fixture();
        MarketStreamRequest ticker = new MarketStreamRequest(MarketStreamType.TICKER, null);
        MarketStreamRequest ohlc = new MarketStreamRequest(MarketStreamType.OHLC,
                new MarketStreamParameters(1, null));
        fixture.provider.subscribe(List.of(fixture.market), ticker).block();
        fixture.provider.subscribe(List.of(fixture.market), ohlc).block();

        fixture.provider.unsubscribe(List.of(fixture.market), ticker).block();
        assertThat(fixture.client.current.unsubscribedSpots).isEmpty();

        fixture.provider.unsubscribe(List.of(fixture.market), ohlc).block();
        assertThat(fixture.client.current.unsubscribedSpots).containsExactly(42L);
    }

    @Test
    void unsubscribesOnlyTheReleasedTrendbarInterval() {
        Fixture fixture = new Fixture();
        MarketStreamRequest m1 = new MarketStreamRequest(MarketStreamType.OHLC,
                new MarketStreamParameters(1, null));
        MarketStreamRequest m5 = new MarketStreamRequest(MarketStreamType.OHLC,
                new MarketStreamParameters(5, null));
        fixture.provider.subscribe(List.of(fixture.market), m1).block();
        fixture.provider.subscribe(List.of(fixture.market), m5).block();

        fixture.provider.unsubscribe(List.of(fixture.market), m1).block();

        assertThat(fixture.client.current.unsubscribedTrendbars).containsExactly("42:M1");
        assertThat(fixture.client.current.unsubscribedSpots).isEmpty();
        assertThat(fixture.client.streams).hasSize(1);
    }

    @Test
    void failedUnsubscribeReconcilesTheRemainingDesiredSetOnANewSession() {
        Fixture fixture = new Fixture();
        Market second = Market.builder().marketId(UUID.randomUUID()).provider(MarketProvider.CTRADER)
                .symbol("GBP/USD").providerSymbol("43").baseAsset("GBP").quoteAsset("USD")
                .productType(InstrumentProductType.SPOT)
                .marketConstraints(fixture.market.getMarketConstraints())
                .marketState(fixture.market.getMarketState()).build();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market, second), request).block();
        fixture.client.failSpotUnsubscription = true;

        assertThatThrownBy(() -> fixture.provider.unsubscribe(List.of(fixture.market), request).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("spot unsubscription failed");

        assertThat(fixture.client.streams).hasSize(2);
        assertThat(fixture.client.streams.getFirst().closed).isTrue();
        assertThat(fixture.client.streams.get(1).spotSubscriptionBatches).containsExactly(List.of(43L));
    }

    @Test
    void stopsAutomaticReconnectAfterMaximumAttempts() throws Exception {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market), request).block();

        for (int streamCount = 2; streamCount <= 4; streamCount++) {
            fixture.terminate();
            fixture.awaitStreamCount(streamCount);
        }
        fixture.terminate();
        Thread.sleep(50);

        assertThat(fixture.client.streams).hasSize(4);
    }

    @Test
    void resetsRecoveryBudgetAfterLiveDataResumesAndRecoversRepeatedly() throws Exception {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market), request).block();

        for (int streamCount = 2; streamCount <= 4; streamCount++) {
            fixture.terminate();
            fixture.awaitStreamCount(streamCount);
            fixture.emit(new CTraderOpenApiClient.CTraderSpotEvent(42, 123450L, 123550L, RECEIVED));
        }

        assertThat(fixture.client.streams).hasSize(4);
        assertThat(fixture.tickers).hasSize(3);
        assertThat(fixture.client.current.spotSubscriptions).hasSize(1);
        assertThat(fixture.client.current.spotSubscriptions.getFirst()).isEqualTo(42L);
    }

    @Test
    void retriesARecoveryThatFailsDuringReplacementAuthentication() throws Exception {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market), request).block();
        fixture.client.failOpenStreamCount = 1;

        fixture.terminate();
        fixture.awaitStreamCount(2);
        fixture.awaitSpotSubscription(42L);

        assertThat(fixture.client.current.spotSubscriptions).hasSize(1);
        assertThat(fixture.client.current.spotSubscriptions.getFirst()).isEqualTo(42L);
    }

    @Test
    void retriesARecoveryThatFailsDuringSubscriptionReplay() throws Exception {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market), request).block();
        fixture.client.failSpotSubscriptionCount = 1;

        fixture.terminate();
        fixture.awaitStreamCount(3);
        fixture.awaitSpotSubscription(42L);

        assertThat(fixture.client.streams.get(1).closed).isTrue();
        assertThat(fixture.client.current.spotSubscriptions).containsExactly(42L);
    }

    @Test
    void rejectsLateEventsFromTheDeadGeneration() throws Exception {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market), request).block();
        FakeStream old = fixture.client.current;

        fixture.terminate();
        fixture.awaitStreamCount(2);
        old.emit(new CTraderOpenApiClient.CTraderSpotEvent(42, 999999L, 999999L, RECEIVED));
        fixture.emit(new CTraderOpenApiClient.CTraderSpotEvent(42, 123450L, 123550L, RECEIVED));

        assertThat(fixture.tickers).hasSize(1);
        assertThat(fixture.tickers.getFirst().bid()).isEqualByComparingTo("1.23450");
    }

    @Test
    void releaseDuringRecoveryConvergesToTheCurrentDesiredSet() throws Exception {
        Fixture fixture = new Fixture();
        Market second = fixture.market("GBP/USD", 43);
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market, second), request).block();
        fixture.client.spotStarted = new CountDownLatch(1);
        fixture.client.allowSpot = new CountDownLatch(1);

        fixture.terminate();
        assertThat(fixture.client.spotStarted.await(2, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<Void> release = CompletableFuture.runAsync(() ->
                fixture.provider.unsubscribe(List.of(fixture.market), request).block());
        fixture.client.allowSpot.countDown();
        release.join();

        assertThat(fixture.client.streams).hasSize(2);
        assertThat(fixture.client.current.spotSubscriptions).containsExactlyInAnyOrder(42L, 43L);
        assertThat(fixture.client.current.unsubscribedSpots).containsExactly(42L);
    }

    @Test
    void acquireDuringRecoveryConvergesOnTheSharedReplacementStream() throws Exception {
        Fixture fixture = new Fixture();
        Market second = fixture.market("GBP/USD", 43);
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market), request).block();
        fixture.client.spotStarted = new CountDownLatch(1);
        fixture.client.allowSpot = new CountDownLatch(1);

        fixture.terminate();
        assertThat(fixture.client.spotStarted.await(2, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<Void> acquire = CompletableFuture.runAsync(() ->
                fixture.provider.subscribe(List.of(second), request).block());
        fixture.client.allowSpot.countDown();
        acquire.join();

        assertThat(fixture.client.streams).hasSize(2);
        assertThat(fixture.client.current.spotSubscriptions).containsExactly(42L, 43L);
    }

    @Test
    void replaysSpotAndTrendbarDemandAfterTermination() throws Exception {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.OHLC,
                new MarketStreamParameters(1, null));
        fixture.provider.subscribe(List.of(fixture.market), request).block();

        fixture.terminate();
        fixture.awaitStreamCount(2);
        fixture.awaitTrendbarSubscription("42:M1");

        assertThat(fixture.client.current.spotSubscriptions).containsExactly(42L);
        assertThat(fixture.client.current.trendbarSubscriptions).containsExactly("42:M1");
    }

    @Test
    void doesNotReconnectAfterDemandDisappearsDuringRecoveryDelay() throws Exception {
        Fixture fixture = new Fixture(new java.time.Duration[]{
                java.time.Duration.ofMillis(100), java.time.Duration.ofMillis(100), java.time.Duration.ofMillis(100)});
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.TICKER, null);
        fixture.provider.subscribe(List.of(fixture.market), request).block();

        fixture.terminate();
        fixture.provider.unsubscribe(List.of(fixture.market), request).block();
        Thread.sleep(200);

        assertThat(fixture.client.streams).hasSize(1);
    }

    @Test
    void rejectsUnsupportedAndInvalidProviderRequests() {
        Fixture fixture = new Fixture();
        assertThatThrownBy(() -> fixture.provider.subscribe(List.of(fixture.market),
                new MarketStreamRequest(MarketStreamType.TRADES, null)).block())
                .isInstanceOf(UnsupportedOperationException.class);
        Market invalid = Market.builder().marketId(UUID.randomUUID()).provider(MarketProvider.CTRADER)
                .symbol("EUR/USD").providerSymbol("not-a-symbol").baseAsset("EUR").quoteAsset("USD")
                .productType(InstrumentProductType.SPOT).marketConstraints(fixture.market.getMarketConstraints())
                .marketState(fixture.market.getMarketState()).build();
        assertThatThrownBy(() -> fixture.provider.subscribe(List.of(invalid),
                new MarketStreamRequest(MarketStreamType.TICKER, null)).block())
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cTraderDepthDoesNotTreatTheFirstEventAsACompleteBook() {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.ORDER_BOOK,
                new MarketStreamParameters(null, 2));
        fixture.provider.subscribe(List.of(fixture.market), request).block();

        fixture.emit(new CTraderOpenApiClient.CTraderDepthEvent(42,
                List.of(new CTraderOpenApiClient.CTraderDepthQuote(1, 123450L, null, 100)), List.of()));

        verify(fixture.evidenceCapture, never()).acceptLocalSnapshot(any());
        assertThat(fixture.client.current.depthSubscriptions).containsExactly(42L);
        assertThat(fixture.client.current.spotSubscriptions).containsExactly(42L);

        fixture.emit(new CTraderOpenApiClient.CTraderDepthEvent(42,
                List.of(new CTraderOpenApiClient.CTraderDepthQuote(2, null, 123550L, 200)), List.of()));

         verify(fixture.evidenceCapture, never()).acceptLocalSnapshot(any());

         fixture.emit(new CTraderOpenApiClient.CTraderDepthEvent(42,
                 List.of(new CTraderOpenApiClient.CTraderDepthQuote(3, 123450L, null, 100),
                         new CTraderOpenApiClient.CTraderDepthQuote(4, null, 123550L, 200)), List.of()));

         verify(fixture.evidenceCapture).acceptLocalSnapshot(any());
     }

    @Test
    void clearsPublishedBookAndInvalidatesEvidenceWhenFinalDepthDemandIsReleased() {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.ORDER_BOOK,
                new MarketStreamParameters(null, 2));
        fixture.provider.subscribe(List.of(fixture.market), request).block();
        fixture.emit(new CTraderOpenApiClient.CTraderDepthEvent(42,
                List.of(new CTraderOpenApiClient.CTraderDepthQuote(1, 123450L, null, 100),
                        new CTraderOpenApiClient.CTraderDepthQuote(2, null, 123550L, 200)), List.of()));

        fixture.provider.unsubscribe(List.of(fixture.market), request).block();

        verify(fixture.evidenceCapture).invalidate(new OrderBookKey(fixture.market.getMarketId(), 2));
        assertThat(fixture.orderBookEventPublisher.streamByMarketAndDepth(fixture.market.getMarketId(), 2)
                .hasElements().timeout(java.time.Duration.ofMillis(100)).onErrorReturn(false).block()).isFalse();
        assertThat(fixture.client.current.unsubscribedDepths).containsExactly(42L);
    }

    @Test
    void invalidatesDepthEvidenceWhenTheTransportIsDisconnected() {
        Fixture fixture = new Fixture();
        MarketStreamRequest request = new MarketStreamRequest(MarketStreamType.ORDER_BOOK,
                new MarketStreamParameters(null, 2));
        fixture.provider.subscribe(List.of(fixture.market), request).block();
        fixture.emit(new CTraderOpenApiClient.CTraderDepthEvent(42,
                List.of(new CTraderOpenApiClient.CTraderDepthQuote(1, 123450L, null, 100),
                        new CTraderOpenApiClient.CTraderDepthQuote(2, null, 123550L, 200)), List.of()));

        fixture.provider.disconnect().block();

        verify(fixture.evidenceCapture).invalidate(new OrderBookKey(fixture.market.getMarketId(), 2));
        assertThat(fixture.client.current.closed).isTrue();
        assertThat(fixture.market.getMarketState().getTradingStatus())
                .isEqualTo(com.hope.trading.market_data.helper.TradingStatus.UNKNOWN);
        verify(fixture.tickerPublisher, org.mockito.Mockito.atLeastOnce()).persistMarketState(fixture.market);
    }

    private static CTraderOpenApiClient.CTraderSymbol openSymbol() {
        return new CTraderOpenApiClient.CTraderSymbol(42, "EURUSD", 5, 1, 2, 1,
                "ENABLED", "UTC", List.of(new CTraderOpenApiClient.CTraderInterval(0, 86_399)), List.of());
    }

    private CTraderOpenApiClient.CTraderLiveTrendbarEvent bar(long timestamp, long low, Instant occurredAt) {
        return new CTraderOpenApiClient.CTraderLiveTrendbarEvent(42, "M1",
                new CTraderOpenApiClient.CTraderTrendbar(timestamp, 1, 3, low, 2, 100), occurredAt);
    }

    private final class Fixture {
        private final List<TickerEvent> tickers = new ArrayList<>();
        private final List<OhlcEvent> ohlc = new ArrayList<>();
        private final Market market = Market.builder().marketId(UUID.randomUUID()).provider(MarketProvider.CTRADER)
                .symbol("EUR/USD").providerSymbol("42").baseAsset("EUR").quoteAsset("USD")
                .productType(InstrumentProductType.SPOT)
                .marketConstraints(MarketConstraints.builder().pricePrecision(5).build())
                .marketState(new MarketStateBuilder().buildInitialState(
                        com.hope.trading.market_data.helper.MarketAvailability.AVAILABLE)).build();
        private final FakeClient client = new FakeClient();
        private final TickerEventPublisher tickerPublisher = mock(TickerEventPublisher.class);
        private final OhlcEventPublisher ohlcPublisher = mock(OhlcEventPublisher.class);
        private final OrderBookStateService orderBookStateService = new OrderBookStateService();
        private final OrderBookEventPublisher orderBookEventPublisher = new OrderBookEventPublisher();
        private final OrderBookEvidenceCaptureService evidenceCapture = mock(OrderBookEvidenceCaptureService.class);
        private final CTraderDataStreamProvider provider;

        private Fixture() {
            this(new java.time.Duration[]{java.time.Duration.ZERO, java.time.Duration.ZERO, java.time.Duration.ZERO});
        }

        private Fixture(java.time.Duration[] reconnectDelays) {
            when(evidenceCapture.acceptLocalSnapshot(any())).thenReturn(true);
            when(evidenceCapture.acceptLocalUpdate(any())).thenReturn(true);
            provider = new CTraderDataStreamProvider(client, tickerPublisher, ohlcPublisher,
                     Clock.fixed(RECEIVED, ZoneOffset.UTC),
                     new CTraderMarketDataProperties(CTraderEnvironment.DEMO, "client", "secret", "wss://fixture",
                             java.time.Duration.ofSeconds(1), Map.of()), new MarketStateBuilder(),
                     orderBookStateService, orderBookEventPublisher, evidenceCapture, reconnectDelays);
            doAnswer(invocation -> { tickers.add(invocation.getArgument(0)); return null; })
                    .when(tickerPublisher).publish(any(TickerEvent.class));
            doAnswer(invocation -> { ohlc.add(invocation.getArgument(0)); return null; })
                    .when(ohlcPublisher).publish(any(OhlcEvent.class));
        }
        private void emit(CTraderOpenApiClient.CTraderStreamEvent event) { client.events.accept(event); }
        private void terminate() { client.current.termination.run(); }
        private void awaitStreamCount(int expected) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (client.streams.size() < expected && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertThat(client.streams).hasSize(expected);
        }
        private void awaitStatus(TradingStatus expected) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (market.getMarketState().getTradingStatus() != expected && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertThat(market.getMarketState().getTradingStatus()).isEqualTo(expected);
        }
        private void awaitSpotSubscription(long symbolId) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!client.current.spotSubscriptions.contains(symbolId) && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertThat(client.current.spotSubscriptions).contains(symbolId);
        }
        private void awaitTrendbarSubscription(String subscription) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!client.current.trendbarSubscriptions.contains(subscription) && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertThat(client.current.trendbarSubscriptions).contains(subscription);
        }
        private Market market(String symbol, long providerSymbol) {
            return Market.builder().marketId(UUID.randomUUID()).provider(MarketProvider.CTRADER)
                    .symbol(symbol).providerSymbol(Long.toString(providerSymbol)).baseAsset(symbol.substring(0, 3))
                    .quoteAsset("USD").productType(InstrumentProductType.SPOT)
                    .marketConstraints(this.market.getMarketConstraints()).marketState(this.market.getMarketState()).build();
        }
    }

    private static final class FakeClient implements CTraderOpenApiClient {
        private Consumer<CTraderStreamEvent> events;
        private volatile FakeStream current;
        private final List<FakeStream> streams = new CopyOnWriteArrayList<>();
        private CountDownLatch spotStarted;
        private CountDownLatch allowSpot;
        private int failOpenStreamCount;
        private int failSpotSubscriptionCount;
        private boolean failSpotSubscription;
        private boolean failSpotUnsubscription;
        private boolean failTrendbarSubscription;
        private CTraderSymbol symbol;
        @Override public List<CTraderSymbol> symbols() { return List.of(); }
        @Override public CTraderSymbol symbol(long symbolId) {
            if (symbol != null) return symbol;
            throw new UnsupportedOperationException();
        }
        @Override public List<CTraderTrendbar> trendbars(long symbolId, String period, Instant from, Instant to, int count) { return List.of(); }
        @Override public CTraderStream openStream(Consumer<CTraderStreamEvent> events, Runnable termination) {
            if (failOpenStreamCount > 0) {
                failOpenStreamCount--;
                throw new IllegalStateException("open stream failed");
            }
            this.events = events;
            current = new FakeStream(this, events, termination);
            streams.add(current);
            return current;
        }
    }

    private static final class FakeStream implements CTraderOpenApiClient.CTraderStream {
        private final FakeClient client;
        private final Consumer<CTraderOpenApiClient.CTraderStreamEvent> events;
        private final Runnable termination;
        private final List<Long> spotSubscriptions = new CopyOnWriteArrayList<>();
        private final List<List<Long>> spotSubscriptionBatches = new CopyOnWriteArrayList<>();
        private final List<Long> unsubscribedSpots = new CopyOnWriteArrayList<>();
        private final List<String> trendbarSubscriptions = new CopyOnWriteArrayList<>();
        private final List<String> unsubscribedTrendbars = new CopyOnWriteArrayList<>();
        private final List<Long> depthSubscriptions = new CopyOnWriteArrayList<>();
        private final List<Long> unsubscribedDepths = new CopyOnWriteArrayList<>();
        private boolean closed;
        private volatile java.time.Duration silence = java.time.Duration.ZERO;
        private FakeStream(FakeClient client, Consumer<CTraderOpenApiClient.CTraderStreamEvent> events,
                           Runnable termination) {
            this.client = client;
            this.events = events;
            this.termination = termination;
        }
        @Override public void subscribeSpots(long symbolId) { if (!spotSubscriptions.contains(symbolId)) spotSubscriptions.add(symbolId); }
        @Override public void subscribeSpots(List<Long> symbolIds) {
            spotSubscriptionBatches.add(List.copyOf(symbolIds));
            if (client.spotStarted != null) client.spotStarted.countDown();
            if (client.allowSpot != null) {
                try {
                    client.allowSpot.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("spot subscription interrupted", exception);
                }
            }
            if (client.failSpotSubscriptionCount > 0) {
                client.failSpotSubscriptionCount--;
                throw new IllegalStateException("spot subscription failed");
            }
            if (client.failSpotSubscription) throw new IllegalStateException("spot subscription failed");
            symbolIds.forEach(this::subscribeSpots);
        }
        @Override public void unsubscribeSpots(long symbolId) {
            if (client.failSpotUnsubscription) throw new IllegalStateException("spot unsubscription failed");
            unsubscribedSpots.add(symbolId);
        }
        @Override public void subscribeDepth(long symbolId) { depthSubscriptions.add(symbolId); }
        @Override public void unsubscribeDepth(long symbolId) { unsubscribedDepths.add(symbolId); }
        @Override public void subscribeLiveTrendbar(long symbolId, String period) {
            if (client.failTrendbarSubscription) throw new IllegalStateException("trendbar subscription failed");
            trendbarSubscriptions.add(symbolId + ":" + period);
        }
        @Override public void unsubscribeLiveTrendbar(long symbolId, String period) {
            unsubscribedTrendbars.add(symbolId + ":" + period);
        }
        @Override public java.time.Duration silence() { return silence; }
        @Override public void close() { closed = true; }
        private void emit(CTraderOpenApiClient.CTraderStreamEvent event) { events.accept(event); }
    }
}
