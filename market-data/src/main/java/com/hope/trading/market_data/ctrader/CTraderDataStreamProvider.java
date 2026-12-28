package com.hope.trading.market_data.ctrader;

import com.hope.trading.market_data.brokerclient.MarketDataStreamProvider;
import com.hope.trading.market_data.ctrader.authentication.CTraderMarketDataProperties;
import com.hope.trading.market_data.helper.MarketProvider;
import com.hope.trading.market_data.helper.MarketStateBuilder;
import com.hope.trading.market_data.helper.MarketSubscriptionKey;
import com.hope.trading.market_data.helper.TradingStatus;
import com.hope.trading.market_data.model.Market;
import com.hope.trading.market_data.model.MarketStreamRequest;
import com.hope.trading.market_data.model.MarketStreamType;
import com.hope.trading.market_data.model.MarketState;
import com.hope.trading.market_data.model.OhlcEvent;
import com.hope.trading.market_data.model.OhlcInterval;
import com.hope.trading.market_data.model.OrderBookDelta;
import com.hope.trading.market_data.model.OrderBookDeltaType;
import com.hope.trading.market_data.model.OrderBookKey;
import com.hope.trading.market_data.model.OrderBookLevel;
import com.hope.trading.market_data.model.TickerEvent;
import com.hope.trading.market_data.service.OhlcEventPublisher;
import com.hope.trading.market_data.service.OrderBookEventPublisher;
import com.hope.trading.market_data.service.OrderBookEvidenceCaptureService;
import com.hope.trading.market_data.service.OrderBookStateService;
import com.hope.trading.market_data.service.TickerEventPublisher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Set;
import java.util.HashMap;
import java.util.Comparator;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "ctrader.market-data.enabled", havingValue = "true")
@Slf4j
public class CTraderDataStreamProvider implements MarketDataStreamProvider {
    private static final int MAX_RECONNECT_ATTEMPTS = 3;
    private static final Duration SYMBOL_METADATA_MAX_AGE = Duration.ofMinutes(5);
    /** Without other messages cTrader sends a heartbeat about every 30 seconds. */
    private static final Duration MAX_CONNECTION_SILENCE = Duration.ofSeconds(45);
    private static final Duration[] RECONNECT_DELAYS = {
            Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(15)
    };

    private final CTraderOpenApiClient client;
    private final TickerEventPublisher tickerPublisher;
    private final OhlcEventPublisher ohlcPublisher;
    private final Clock clock;
    private final CTraderMarketDataProperties properties;
    private final MarketStateBuilder marketStateBuilder;
    private final Duration[] reconnectDelays;
    private final Map<MarketSubscriptionKey, ActiveSubscription> desired = new ConcurrentHashMap<>();
    private final Map<MarketSubscriptionKey, OhlcEvent> forming = new ConcurrentHashMap<>();
    private final Set<Long> subscribedSpots = ConcurrentHashMap.newKeySet();
    /** Last bid and ask received for each symbol on the current connection. */
    private final Map<Long, CTraderOpenApiClient.CTraderSpotEvent> lastQuotes = new ConcurrentHashMap<>();
    private final Set<String> subscribedTrendbars = ConcurrentHashMap.newKeySet();
    private final Set<Long> subscribedDepths = ConcurrentHashMap.newKeySet();
    private final Map<Long, DepthBook> depthBooks = new ConcurrentHashMap<>();
    private final Map<OrderBookKey, Object> orderBookLifecycleLocks = new ConcurrentHashMap<>();
    private final AtomicInteger reconnectAttempts = new AtomicInteger();
    private final Map<MarketSubscriptionKey, Instant> lastProviderObservations = new ConcurrentHashMap<>();
    private final Map<Long, CTraderOpenApiClient.CTraderSymbol> symbolMetadata = new ConcurrentHashMap<>();
    private final Map<Long, Instant> symbolMetadataObservedAt = new ConcurrentHashMap<>();
    private final CTraderMarketStateResolver marketStateResolver;
    private final OrderBookStateService orderBookStateService;
    private final OrderBookEventPublisher orderBookEventPublisher;
    private final OrderBookEvidenceCaptureService orderBookEvidenceCaptureService;
    private volatile CTraderOpenApiClient.CTraderStream stream;
    private volatile boolean intentionallyDisconnected;
    private boolean recoveryScheduled;
    private boolean recoveryInProgress;
    private long connectionGeneration;

    public CTraderDataStreamProvider(CTraderOpenApiClient client, TickerEventPublisher tickerPublisher,
                                     OhlcEventPublisher ohlcPublisher, Clock clock,
                                     CTraderMarketDataProperties properties, MarketStateBuilder marketStateBuilder) {
        this(client, tickerPublisher, ohlcPublisher, clock, properties, marketStateBuilder,
                null, null, null, RECONNECT_DELAYS);
    }

    @Autowired
    public CTraderDataStreamProvider(CTraderOpenApiClient client, TickerEventPublisher tickerPublisher,
                                     OhlcEventPublisher ohlcPublisher, Clock clock,
                                     CTraderMarketDataProperties properties, MarketStateBuilder marketStateBuilder,
                                     OrderBookStateService orderBookStateService,
                                     OrderBookEventPublisher orderBookEventPublisher,
                                     OrderBookEvidenceCaptureService orderBookEvidenceCaptureService) {
        this(client, tickerPublisher, ohlcPublisher, clock, properties, marketStateBuilder,
                orderBookStateService, orderBookEventPublisher, orderBookEvidenceCaptureService, RECONNECT_DELAYS);
    }

    CTraderDataStreamProvider(CTraderOpenApiClient client, TickerEventPublisher tickerPublisher,
                              OhlcEventPublisher ohlcPublisher, Clock clock,
                              CTraderMarketDataProperties properties, MarketStateBuilder marketStateBuilder,
                              Duration[] reconnectDelays) {
        this(client, tickerPublisher, ohlcPublisher, clock, properties, marketStateBuilder,
                null, null, null, reconnectDelays);
    }

    CTraderDataStreamProvider(CTraderOpenApiClient client, TickerEventPublisher tickerPublisher,
                              OhlcEventPublisher ohlcPublisher, Clock clock,
                              CTraderMarketDataProperties properties, MarketStateBuilder marketStateBuilder,
                              OrderBookStateService orderBookStateService,
                              OrderBookEventPublisher orderBookEventPublisher,
                              OrderBookEvidenceCaptureService orderBookEvidenceCaptureService,
                              Duration[] reconnectDelays) {
        this.client = client;
        this.tickerPublisher = tickerPublisher;
        this.ohlcPublisher = ohlcPublisher;
        this.clock = clock;
        this.properties = properties;
        this.marketStateBuilder = marketStateBuilder;
        this.marketStateResolver = new CTraderMarketStateResolver(clock);
        this.orderBookStateService = orderBookStateService;
        this.orderBookEventPublisher = orderBookEventPublisher;
        this.orderBookEvidenceCaptureService = orderBookEvidenceCaptureService;
        this.reconnectDelays = reconnectDelays.clone();
    }

    @Override public MarketProvider provider() { return MarketProvider.CTRADER; }

    @Override
    public synchronized Mono<Void> connect() {
        return connect(true);
    }

    private synchronized Mono<Void> connect(boolean resetReconnectAttempts) {
        intentionallyDisconnected = false;
        if (stream != null) return Mono.empty();
        if (resetReconnectAttempts) reconnectAttempts.set(0);
        long generation = ++connectionGeneration;
        long startedNanos = System.nanoTime();
        String diagnosticId = diagnosticId();
        log.info("CTRADER_OPEN_STREAM_ENTER diagnosticId={} accountId=unknown environment={} generation={} thread={} virtual={}",
                diagnosticId, properties.environment(), generation,
                Thread.currentThread().getName(), Thread.currentThread().isVirtual());
        try {
            stream = client.openStream(event -> handleEvent(generation, event), () -> handleTermination(generation));
            log.info("CTRADER_OPEN_STREAM_EXIT diagnosticId={} accountId=unknown environment={} generation={} durationMs={}",
                    diagnosticId, properties.environment(), generation,
                    elapsedMillis(startedNanos));
            Mono<Void> resubscribed = resubscribe();
            refreshDesiredMarketStates();
            return resubscribed;
        } catch (RuntimeException exception) {
            invalidateFailedConnection(generation);
            log.warn("CTRADER_OPEN_STREAM_ERROR diagnosticId={} accountId=unknown environment={} generation={} durationMs={} errorType={} message={}",
                    diagnosticId, properties.environment(), generation,
                    elapsedMillis(startedNanos), exception.getClass().getSimpleName(), exception.getMessage());
            throw exception;
        }
    }

    @Override
    public synchronized Mono<Void> disconnect() {
        intentionallyDisconnected = true;
        connectionGeneration++;
        recoveryScheduled = false;
        recoveryInProgress = false;
        reconnectAttempts.set(0);
        CTraderOpenApiClient.CTraderStream current = stream;
        stream = null;
        forgetProviderSubscriptions();
        if (current != null) current.close();
        forming.clear();
        invalidateDepthBooks();
        markUnavailable();
        return Mono.empty();
    }

    @Override
    public synchronized Mono<Void> subscribe(List<Market> markets, MarketStreamRequest request) {
        validate(markets, request);
        return connect().then(Mono.fromRunnable(() -> {
            List<Market> added = markets.stream().filter(Objects::nonNull)
                    .filter(market -> desired.putIfAbsent(key(market, request), new ActiveSubscription(market, request)) == null)
                    .toList();
            added.forEach(this::refreshMarketStateFromBroker);
            try {
                if (request.type() == MarketStreamType.ORDER_BOOK) {
                    subscribeDepth(added);
                } else {
                    subscribeSpots(added, request);
                    added.stream().filter(market -> request.type() == MarketStreamType.OHLC)
                            .forEach(market -> subscribeTrendbar(market, request));
                }
            } catch (RuntimeException exception) {
                rollbackSubscriptions(added, request);
                throw exception;
            }
        }));
    }

    @Override
    public synchronized Mono<Void> unsubscribe(List<Market> markets, MarketStreamRequest request) {
        validate(markets, request);
        return Mono.fromRunnable(() -> markets.stream().filter(Objects::nonNull).forEach(market -> {
            ActiveSubscription removed = desired.remove(key(market, request));
            if (removed != null) {
                forming.remove(key(market, request));
                lastProviderObservations.remove(key(market, request));
            }
            if (removed != null && request.type() == MarketStreamType.ORDER_BOOK) {
                clearOrderBook(market, request.parameters().depth());
                DepthBook book = depthBooks.get(symbolId(market));
                if (book != null) book.forget(new OrderBookKey(market.getMarketId(), request.parameters().depth()));
            }
        })).then(Mono.fromRunnable(this::reconcileAfterDemandChange));
    }

    private void subscribeProvider(Market market, MarketStreamRequest request) {
        if (request.type() == MarketStreamType.ORDER_BOOK) {
            subscribeDepth(List.of(market));
        } else {
            subscribeSpots(List.of(market), request);
            if (request.type() == MarketStreamType.OHLC) subscribeTrendbar(market, request);
        }
    }

    private void subscribeSpots(long symbolId) {
        subscribeSpots(List.of(symbolId));
    }

    private void subscribeSpots(List<Market> markets, MarketStreamRequest request) {
        if (request.type() != MarketStreamType.TICKER && request.type() != MarketStreamType.OHLC) return;
        subscribeSpots(markets.stream().map(this::symbolId).distinct().toList());
    }

    private synchronized void subscribeSpots(List<Long> symbolIds) {
        List<Long> newSymbolIds = symbolIds.stream().filter(subscribedSpots::add).toList();
        if (newSymbolIds.isEmpty()) return;
        try {
            stream.subscribeSpots(newSymbolIds);
        } catch (RuntimeException exception) {
            subscribedSpots.removeAll(newSymbolIds);
            throw exception;
        }
    }

    private void rollbackSubscriptions(List<Market> markets, MarketStreamRequest request) {
        boolean restartRequired = false;
        for (Market market : markets) {
            desired.remove(key(market, request));
            lastProviderObservations.remove(key(market, request));
            if ((request.type() == MarketStreamType.TICKER || request.type() == MarketStreamType.OHLC
                    || request.type() == MarketStreamType.ORDER_BOOK)
                    && noOtherSpotDemand(symbolId(market))) {
                long symbolId = symbolId(market);
                if (subscribedSpots.remove(symbolId)) {
                    restartRequired = true;
                }
            }
            if (request.type() == MarketStreamType.OHLC) {
                subscribedTrendbars.remove(symbolId(market) + ":" + period(request.parameters().interval()));
            }
            if (request.type() == MarketStreamType.ORDER_BOOK && noOtherDepthDemand(symbolId(market))) {
                subscribedDepths.remove(symbolId(market));
                clearOrderBook(market, request.parameters().depth());
                restartRequired = true;
            }
        }
        if (restartRequired) restartStreamAfterFailedSubscription();
    }

    private void forgetProviderSubscriptions() {
        subscribedSpots.clear();
        subscribedTrendbars.clear();
        subscribedDepths.clear();
        lastQuotes.clear();
    }

    private void restartStreamAfterFailedSubscription() {
        CTraderOpenApiClient.CTraderStream current = stream;
        if (current == null) return;

        intentionallyDisconnected = true;
        connectionGeneration++;
        stream = null;
        forgetProviderSubscriptions();
        invalidateDepthBooks();
        try {
            current.close();
        } catch (RuntimeException exception) {
            log.warn("CTRADER_FAILED_SUBSCRIPTION_SESSION_CLOSE_ERROR errorType={} message={}",
                    exception.getClass().getSimpleName(), exception.getMessage());
        } finally {
            intentionallyDisconnected = false;
        }

        if (!desired.isEmpty()) {
            try {
                connect(false).subscribe();
            } catch (RuntimeException exception) {
                log.warn("CTRADER_FAILED_SUBSCRIPTION_SESSION_RECONNECT_ERROR errorType={} message={}",
                        exception.getClass().getSimpleName(), exception.getMessage());
            }
        }
    }

    private void subscribeTrendbar(Market market, MarketStreamRequest request) {
        long symbolId = symbolId(market);
        String trendbarKey = symbolId + ":" + period(request.parameters().interval());
        if (subscribedTrendbars.add(trendbarKey)) stream.subscribeLiveTrendbar(symbolId, period(request.parameters().interval()));
    }

    private synchronized void subscribeDepth(List<Market> markets) {
        List<Long> newSymbolIds = markets.stream().map(this::symbolId).distinct()
                .filter(subscribedDepths::add).toList();
        if (newSymbolIds.isEmpty()) return;
        try {
            subscribeSpots(newSymbolIds);
            stream.subscribeDepth(newSymbolIds);
        } catch (RuntimeException exception) {
            subscribedDepths.removeAll(newSymbolIds);
            throw exception;
        }
    }

    private boolean noOtherSpotDemand(long symbolId) {
        return desired.values().stream().noneMatch(active ->
                (active.request().type() == MarketStreamType.TICKER || active.request().type() == MarketStreamType.OHLC
                        || active.request().type() == MarketStreamType.ORDER_BOOK)
                        && symbolId(active.market()) == symbolId);
    }

    private boolean noOtherTrendbarDemand(String trendbarKey) {
        String[] parts = trendbarKey.split(":", 2);
        long symbolId = Long.parseLong(parts[0]);
        String period = parts[1];
        return desired.values().stream().noneMatch(active ->
                active.request().type() == MarketStreamType.OHLC
                        && symbolId(active.market()) == symbolId
                        && period(active.request().parameters().interval()).equals(period));
    }

    private boolean noOtherDepthDemand(long symbolId) {
        return desired.values().stream().noneMatch(active ->
                active.request().type() == MarketStreamType.ORDER_BOOK
                        && symbolId(active.market()) == symbolId);
    }

    private synchronized void reconcileAfterDemandChange() {
        if (stream == null) return;

        List<String> trendbarsToRemove = subscribedTrendbars.stream()
                .filter(this::noOtherTrendbarDemand)
                .toList();
        List<Long> spotsToRemove = subscribedSpots.stream()
                .filter(this::noOtherSpotDemand)
                .toList();
        List<Long> depthsToRemove = subscribedDepths.stream()
                .filter(this::noOtherDepthDemand)
                .toList();

        try {
            for (String trendbarKey : trendbarsToRemove) {
                String[] parts = trendbarKey.split(":", 2);
                stream.unsubscribeLiveTrendbar(Long.parseLong(parts[0]), parts[1]);
            }
            if (!spotsToRemove.isEmpty()) stream.unsubscribeSpots(spotsToRemove);
            if (!depthsToRemove.isEmpty()) stream.unsubscribeDepth(depthsToRemove);
            subscribedTrendbars.removeAll(trendbarsToRemove);
            subscribedSpots.removeAll(spotsToRemove);
            spotsToRemove.forEach(lastQuotes::remove);
            subscribedDepths.removeAll(depthsToRemove);
            depthsToRemove.forEach(symbolId -> depthBooks.remove(symbolId));
        } catch (RuntimeException exception) {
            log.warn("CTRADER_UNSUBSCRIBE_RECONCILIATION_ERROR errorType={} message={}",
                    exception.getClass().getSimpleName(), exception.getMessage());
            restartStreamAfterFailedSubscription();
            throw exception;
        }
    }

    private synchronized void handleEvent(long generation, CTraderOpenApiClient.CTraderStreamEvent event) {
        if (generation != connectionGeneration) return;
        boolean accepted = false;
        if (event instanceof CTraderOpenApiClient.CTraderSpotEvent spot) accepted = handleSpot(spot);
        if (event instanceof CTraderOpenApiClient.CTraderDepthEvent depth) accepted = handleDepth(depth);
        if (event instanceof CTraderOpenApiClient.CTraderLiveTrendbarEvent trendbar) accepted = handleTrendbar(trendbar);
        if (accepted) {
            recoveryInProgress = false;
            reconnectAttempts.set(0);
        }
    }

    private boolean handleSpot(CTraderOpenApiClient.CTraderSpotEvent received) {
        CTraderOpenApiClient.CTraderSpotEvent quote = completeQuote(received);
        return quote != null && publishQuote(quote);
    }

    /**
     * cTrader sends only the side that changed: the other side keeps its last value on the same connection.
     * Returns null while a side is unknown, or while the bid is above the ask because the other change is still coming.
     */
    private CTraderOpenApiClient.CTraderSpotEvent completeQuote(CTraderOpenApiClient.CTraderSpotEvent received) {
        if (received.bid() == null && received.ask() == null) return null;
        if (!subscribedSpots.contains(received.symbolId())) return null;
        CTraderOpenApiClient.CTraderSpotEvent quote = lastQuotes.merge(received.symbolId(), received,
                (known, update) -> new CTraderOpenApiClient.CTraderSpotEvent(update.symbolId(),
                        update.bid() == null ? known.bid() : update.bid(),
                        update.ask() == null ? known.ask() : update.ask(),
                        update.occurredAt()));
        if (quote.bid() == null || quote.ask() == null || quote.bid() > quote.ask()) return null;
        return quote;
    }

    private boolean publishQuote(CTraderOpenApiClient.CTraderSpotEvent spot) {
        List<ActiveSubscription> matching = desired.values().stream()
                .filter(active -> (active.request().type() == MarketStreamType.TICKER
                        || active.request().type() == MarketStreamType.OHLC)
                        && symbolId(active.market()) == spot.symbolId())
                .toList();
        matching.forEach(active -> {
            Instant received = clock.instant();
            MarketSubscriptionKey eventKey = key(active.market(), active.request());
            lastProviderObservations.put(eventKey,
                    spot.occurredAt() == null ? received : spot.occurredAt());
            refreshMarketStateFromBroker(active.market());
            tickerPublisher.publish(new TickerEvent(active.market().getMarketId(), MarketProvider.CTRADER,
                    active.market().getSymbol(), decode(spot.bid(), active.market()), decode(spot.ask(), active.market()),
                    null, null, spot.occurredAt(),
                    new CTraderInstrumentIdentity(spot.symbolId(), active.market().getSymbol(), properties.environment().name()).provenance(),
                    received, Long.toString(spot.symbolId())));
            log.info("CTRADER_SPOT_EVENT_NORMALIZED diagnosticId={} marketId={} symbol={} symbolId={} hasBid=true hasAsk=true bid={} ask={} marketTradable={}",
                    diagnosticId(), active.market().getMarketId(), active.market().getSymbol(), spot.symbolId(),
                    decode(spot.bid(), active.market()), decode(spot.ask(), active.market()),
                    active.market().getMarketState() != null && active.market().getMarketState().isTradable());
        });
        return !matching.isEmpty();
    }

    private boolean handleDepth(CTraderOpenApiClient.CTraderDepthEvent event) {
        if (orderBookStateService == null || orderBookEvidenceCaptureService == null
                || orderBookEventPublisher == null) {
            throw new IllegalStateException("cTrader order-book capture is not configured");
        }
        List<ActiveSubscription> matching = desired.values().stream()
                .filter(active -> active.request().type() == MarketStreamType.ORDER_BOOK
                        && symbolId(active.market()) == event.symbolId())
                .toList();
        if (matching.isEmpty()) return false;
        Market market = matching.getFirst().market();
        DepthBook book = depthBooks.computeIfAbsent(event.symbolId(), ignored -> new DepthBook());
        DepthBook.Change change = book.apply(event, market);
        if (!change.changed()) return true;
        Instant observedAt = clock.instant();
        for (ActiveSubscription active : matching) {
            int depth = active.request().parameters().depth();
            OrderBookKey key = new OrderBookKey(active.market().getMarketId(), depth);
            synchronized (orderBookLifecycleLocks.computeIfAbsent(key, ignored -> new Object())) {
                if (!book.ready(key)) {
                    if (!book.initialObservation()) continue;
                    OrderBookDelta snapshot = new OrderBookDelta(active.market().getMarketId(), MarketProvider.CTRADER,
                            active.market().getSymbol(), active.market().getProviderSymbol(), depth,
                            OrderBookDeltaType.SNAPSHOT, book.levels(true, depth), book.levels(false, depth),
                            observedAt, null, null);
                    if (!orderBookEvidenceCaptureService.acceptLocalSnapshot(snapshot)) continue;
                    book.markReady(key);
                    orderBookEventPublisher.publish(orderBookStateService.initialize(snapshot));
                    continue;
                }
                OrderBookDelta delta = new OrderBookDelta(active.market().getMarketId(), MarketProvider.CTRADER,
                        active.market().getSymbol(), active.market().getProviderSymbol(), depth,
                        OrderBookDeltaType.UPDATE, change.bids(), change.asks(), observedAt, null, null);
                if (!orderBookEvidenceCaptureService.acceptLocalUpdate(delta)) {
                    clearOrderBook(active.market(), depth);
                    continue;
                }
                orderBookStateService.update(delta).ifPresent(snapshot -> {
                    orderBookEvidenceCaptureService.checkpoint(delta, snapshot);
                    orderBookEventPublisher.publish(snapshot);
                });
            }
        }
        return true;
    }

    private boolean handleTrendbar(CTraderOpenApiClient.CTraderLiveTrendbarEvent event) {
        List<ActiveSubscription> matching = desired.values().stream()
                .filter(active -> active.request().type() == MarketStreamType.OHLC
                        && symbolId(active.market()) == event.symbolId()
                        && period(active.request().parameters().interval()).equals(event.period()))
                .toList();
        matching.forEach(active -> publishTrendbar(active, event));
        return !matching.isEmpty();
    }

    private void publishTrendbar(ActiveSubscription active, CTraderOpenApiClient.CTraderLiveTrendbarEvent event) {
        MarketSubscriptionKey eventKey = key(active.market(), active.request());
        Instant received = clock.instant();
        lastProviderObservations.put(eventKey,
                event.occurredAt() == null ? received : event.occurredAt());
        OhlcInterval interval = OhlcInterval.fromMinutes(active.request().parameters().interval());
        Instant open = Instant.ofEpochSecond(event.trendbar().timestamp());
        Instant close = open.plus(interval.getDuration());
        MarketSubscriptionKey key = key(active.market(), active.request());
        OhlcEvent previous = forming.get(key);
        if (previous != null && open.isBefore(previous.openTime())) return;
        if (previous != null && open.equals(previous.openTime())
                && sameBar(previous, event, active.market())) return;
        if (previous != null && open.isAfter(previous.openTime()) && !previous.closed() && previous.close() != null) {
            ohlcPublisher.publish(new OhlcEvent(previous.marketId(), previous.provider(), previous.symbol(),
                    previous.interval(), previous.openTime(), previous.closeTime(), previous.open(), previous.high(),
                    previous.low(), previous.close(), previous.volume(), previous.vwap(), previous.trades(), true,
                    previous.occurredAt(), false, previous.sourceId(), previous.fetchedAt(), previous.providerSymbol()));
        }
        OhlcEvent current = toEvent(active.market(), interval, event, open, close, false);
        forming.put(key, current);
        ohlcPublisher.publish(current);
    }

    private boolean sameBar(OhlcEvent previous, CTraderOpenApiClient.CTraderLiveTrendbarEvent event, Market market) {
        CTraderOpenApiClient.CTraderTrendbar bar = event.trendbar();
        BigDecimal low = decode(bar.low(), market);
        return previous.open().compareTo(low.add(decode(bar.open(), market))) == 0
                && previous.high().compareTo(low.add(decode(bar.high(), market))) == 0
                && previous.low().compareTo(low) == 0
                && samePrice(previous.close(), effectiveClose(event, low, market))
                && Objects.equals(previous.volume(), bar.volume() > 0 ? BigDecimal.valueOf(bar.volume()) : null);
    }

    private boolean samePrice(BigDecimal previous, BigDecimal current) {
        return previous == null ? current == null : current != null && previous.compareTo(current) == 0;
    }

    private OhlcEvent toEvent(Market market, OhlcInterval interval,
                              CTraderOpenApiClient.CTraderLiveTrendbarEvent event,
                              Instant open, Instant close, boolean closed) {
        CTraderOpenApiClient.CTraderTrendbar bar = event.trendbar();
        BigDecimal low = decode(bar.low(), market);
        Instant received = clock.instant();
        String source = new CTraderInstrumentIdentity(event.symbolId(), market.getSymbol(), properties.environment().name()).provenance();
        BigDecimal closePrice = effectiveClose(event, low, market);
        return new OhlcEvent(market.getMarketId(), MarketProvider.CTRADER, market.getSymbol(), interval, open, close,
                low.add(decode(bar.open(), market)), low.add(decode(bar.high(), market)), low,
                closePrice, bar.volume() > 0 ? BigDecimal.valueOf(bar.volume()) : null,
                null, null, closed, event.occurredAt(), false, source, received, Long.toString(event.symbolId()));
    }

    private synchronized void handleTermination(long generation) {
        if (generation != connectionGeneration) return;
        connectionGeneration++;
        stream = null;
        forgetProviderSubscriptions();
        invalidateDepthBooks();
        markUnavailable();
        if (intentionallyDisconnected || desired.isEmpty()) return;
        scheduleRecovery();
    }

    private synchronized void scheduleRecovery() {
        if (recoveryScheduled || recoveryInProgress || intentionallyDisconnected || desired.isEmpty()) return;
        int attempt = reconnectAttempts.incrementAndGet();
        if (attempt > MAX_RECONNECT_ATTEMPTS) {
            log.warn("CTRADER_RECOVERY_EXHAUSTED attempts={} desiredSubscriptions={}",
                    attempt - 1, desired.size());
            return;
        }
        recoveryScheduled = true;
        Duration delay = reconnectDelays[Math.min(attempt - 1, reconnectDelays.length - 1)];
        reactor.core.publisher.Mono.delay(delay).subscribe(ignored -> runRecoveryAttempt(), this::handleRecoveryFailure);
    }

    private void runRecoveryAttempt() {
        synchronized (this) {
            recoveryScheduled = false;
            if (intentionallyDisconnected || desired.isEmpty() || stream != null) return;
            recoveryInProgress = true;
        }
        try {
            connect(false);
            markRecoveryConnectionReady();
        } catch (RuntimeException exception) {
            handleRecoveryFailure(exception);
        }
    }

    private synchronized void markRecoveryConnectionReady() {
        recoveryInProgress = false;
    }

    private void handleRecoveryFailure(Throwable failure) {
        synchronized (this) {
            recoveryScheduled = false;
            recoveryInProgress = false;
            invalidateFailedConnection(connectionGeneration);
            if (!intentionallyDisconnected && !desired.isEmpty()) scheduleRecovery();
        }
        log.warn("CTRADER_RECOVERY_FAILURE errorType={} message={}",
                failure.getClass().getSimpleName(), failure.getMessage());
    }

    private synchronized void invalidateFailedConnection(long generation) {
        if (generation != connectionGeneration) return;
        connectionGeneration++;
        CTraderOpenApiClient.CTraderStream failed = stream;
        stream = null;
        forgetProviderSubscriptions();
        if (failed != null) {
            try {
                failed.close();
            } catch (RuntimeException closeException) {
                log.warn("CTRADER_FAILED_RECOVERY_CLOSE_ERROR errorType={} message={}",
                        closeException.getClass().getSimpleName(), closeException.getMessage());
            }
        }
        invalidateDepthBooks();
        markUnavailable();
    }

    @Scheduled(fixedDelayString = "${ctrader.market-data.freshness-check-delay:PT5S}")
    public void refreshScheduledMarketStates() {
        refreshMarketStates(MAX_CONNECTION_SILENCE);
    }

    /**
     * Applies the schedule while the connection is alive (ADR-109). A quiet market keeps its state: only its price
     * becomes old. A connection that no longer receives anything is replaced.
     */
    public synchronized void refreshMarketStates(Duration maxConnectionSilence) {
        CTraderOpenApiClient.CTraderStream current = stream;
        if (current != null && current.silence().compareTo(maxConnectionSilence) > 0) {
            log.warn("CTRADER_CONNECTION_SILENT silenceMs={} desiredSubscriptions={}",
                    current.silence().toMillis(), desired.size());
            handleTermination(connectionGeneration);
            closeSilentConnection(current);
            return;
        }
        refreshDesiredMarketStates();
    }

    private void closeSilentConnection(CTraderOpenApiClient.CTraderStream silent) {
        try {
            silent.close();
        } catch (RuntimeException exception) {
            log.warn("CTRADER_SILENT_CONNECTION_CLOSE_ERROR errorType={} message={}",
                    exception.getClass().getSimpleName(), exception.getMessage());
        }
    }

    private void refreshDesiredMarketStates() {
        Map<UUID, Market> markets = new HashMap<>();
        desired.values().forEach(active -> markets.putIfAbsent(active.market().getMarketId(), active.market()));
        markets.values().forEach(this::refreshMarketStateFromBroker);
    }

    private void markUnavailable() {
        desired.values().forEach(active -> {
            active.market().setMarketState(marketStateBuilder.buildUnknownState());
            tickerPublisher.persistMarketState(active.market());
        });
    }

    private void refreshMarketStateFromBroker(Market market) {
        long symbolId = symbolId(market);
        CTraderOpenApiClient.CTraderSymbol symbol = symbolMetadata.get(symbolId);
        Instant metadataObservedAt = symbolMetadataObservedAt.get(symbolId);
        if (symbol == null || metadataObservedAt == null
                || metadataObservedAt.isBefore(clock.instant().minus(SYMBOL_METADATA_MAX_AGE))) {
            try {
                CTraderOpenApiClient.CTraderStream current = stream;
                try {
                    symbol = current == null ? client.symbol(symbolId) : current.symbol(symbolId);
                } catch (UnsupportedOperationException unsupportedStreamMetadata) {
                    symbol = client.symbol(symbolId);
                }
                symbolMetadata.put(symbolId, symbol);
                symbolMetadataObservedAt.put(symbolId, clock.instant());
            } catch (RuntimeException exception) {
                symbolMetadata.remove(symbolId);
                symbolMetadataObservedAt.remove(symbolId);
                Instant lastProviderObservationAt = lastProviderObservationForMarket(market);
                MarketState fallbackState = marketStateResolver.resolveWeekendFallback(
                        market.getSymbol(), lastProviderObservationAt);
                market.setMarketState(fallbackState);
                tickerPublisher.persistMarketState(market);
                log.warn("CTRADER_MARKET_STATUS_UNAVAILABLE marketId={} symbolId={} errorType={} message={}",
                        market.getMarketId(), symbolId, exception.getClass().getSimpleName(), exception.getMessage());
                log.info("CTRADER_MARKET_STATUS_FALLBACK marketId={} symbol={} observationAt={} status={} reason={}",
                        market.getMarketId(), market.getSymbol(), lastProviderObservationAt,
                        fallbackState.getTradingStatus(), fallbackState.getClosureReason());
                return;
            }
        }
        MarketState scheduled = marketStateResolver.resolve(symbol, lastProviderObservationForMarket(market));
        // An open schedule proves nothing without a connection.
        market.setMarketState(stream == null && scheduled.getTradingStatus() == TradingStatus.OPEN
                ? marketStateBuilder.buildUnknownState() : scheduled);
        tickerPublisher.persistMarketState(market);
    }

    private Instant lastProviderObservationForMarket(Market market) {
        return desired.values().stream()
                .filter(active -> active.market().getMarketId().equals(market.getMarketId()))
                .map(active -> lastProviderObservations.get(key(active.market(), active.request())))
                .filter(Objects::nonNull)
                .max(Instant::compareTo)
                .orElse(null);
    }

    private Mono<Void> resubscribe() {
        desired.values().stream()
                .collect(java.util.stream.Collectors.groupingBy(ActiveSubscription::request))
                .forEach((request, subscriptions) -> {
                    List<Market> markets = subscriptions.stream().map(ActiveSubscription::market).toList();
                    if (request.type() == MarketStreamType.ORDER_BOOK) subscribeDepth(markets);
                    else subscribeSpots(markets, request);
                    if (request.type() == MarketStreamType.OHLC) {
                        markets.forEach(market -> subscribeTrendbar(market, request));
                    }
                });
        return Mono.empty();
    }

    private BigDecimal decode(Long value, Market market) {
        if (value == null) return null;
        Integer precision = market.getMarketConstraints() == null
                ? null : market.getMarketConstraints().pricePrecision();
        return com.hope.trading.ctrader.openapi.codec.CTraderPriceDecoder.decode(
                value, precision == null ? 5 : precision);
    }

    private BigDecimal effectiveClose(CTraderOpenApiClient.CTraderLiveTrendbarEvent event,
                                      BigDecimal low, Market market) {
        return event.closeAvailable()
                ? low.add(decode(event.trendbar().close(), market))
                : decode(event.spotBid(), market);
    }

    private long symbolId(Market market) {
        if (market == null || market.getProvider() != MarketProvider.CTRADER
                || market.getProviderSymbol() == null || !market.getProviderSymbol().matches("[1-9][0-9]*")) {
            throw new IllegalArgumentException("cTrader market requires a numeric provider symbol");
        }
        return Long.parseLong(market.getProviderSymbol());
    }

    private String diagnosticId() {
        String value = MDC.get("ctraderDiagnosticId");
        return value == null ? "none" : value;
    }

    private long elapsedMillis(long startedNanos) {
        return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }

    /** Two markets can share a provider symbol, so a subscription is identified by its market. */
    private MarketSubscriptionKey key(Market market, MarketStreamRequest request) {
        return new MarketSubscriptionKey(market.getMarketId(), request.type(), request.parameters());
    }

    private String period(Integer minutes) {
        return switch (OhlcInterval.fromMinutes(minutes)) {
            case ONE_MINUTE -> "M1"; case FIVE_MINUTES -> "M5"; case FIFTEEN_MINUTES -> "M15";
            case THIRTY_MINUTES -> "M30"; case ONE_HOUR -> "H1"; case FOUR_HOURS -> "H4";
            case TWELVE_HOURS -> "H12"; case ONE_DAY -> "D1"; case ONE_WEEK -> "W1";
        };
    }

    private void validate(List<Market> markets, MarketStreamRequest request) {
        if (markets == null || request == null || request.type() == null) throw new IllegalArgumentException("cTrader stream request is required");
        if (request.type() != MarketStreamType.TICKER && request.type() != MarketStreamType.OHLC
                && request.type() != MarketStreamType.ORDER_BOOK) {
            throw new UnsupportedOperationException("cTrader supports only ticker, OHLC, and capture-only order-book streams");
        }
        if (request.type() == MarketStreamType.OHLC && (request.parameters() == null || request.parameters().interval() == null)) {
            throw new IllegalArgumentException("cTrader OHLC stream requires an interval");
        }
        if (request.type() == MarketStreamType.ORDER_BOOK && (request.parameters() == null
                || request.parameters().depth() == null || request.parameters().depth() < 1)) {
            throw new IllegalArgumentException("cTrader order-book stream requires a positive depth");
        }
        markets.stream().filter(Objects::nonNull).forEach(this::symbolId);
    }

    private void clearOrderBook(Market market, int depth) {
        OrderBookKey key = new OrderBookKey(market.getMarketId(), depth);
        if (orderBookStateService != null) orderBookStateService.clear(key);
        if (orderBookEventPublisher != null) orderBookEventPublisher.clear(key);
        if (orderBookEvidenceCaptureService != null) orderBookEvidenceCaptureService.invalidate(key);
    }

    private void invalidateDepthBooks() {
        desired.values().stream().filter(active -> active.request().type() == MarketStreamType.ORDER_BOOK)
                .forEach(active -> clearOrderBook(active.market(), active.request().parameters().depth()));
        depthBooks.clear();
    }

    private record ActiveSubscription(Market market, MarketStreamRequest request) { }

    private static final class DepthBook {
        private final Map<Long, Quote> quotes = new HashMap<>();
        private final Set<OrderBookKey> readyBooks = new java.util.HashSet<>();
        private boolean initialObservation;
        private Map<BigDecimal, BigDecimal> previousBids = Map.of();
        private Map<BigDecimal, BigDecimal> previousAsks = Map.of();

        private Change apply(CTraderOpenApiClient.CTraderDepthEvent event, Market market) {
            previousBids = aggregate(true);
            previousAsks = aggregate(false);
            event.deletedQuoteIds().forEach(quotes::remove);
            event.newQuotes().forEach(quote -> {
                quotes.remove(quote.id());
                if (quote.size() > 0) {
                    if (quote.bid() != null) quotes.put(quote.id(), new Quote(true, decode(quote.bid(), market), quantity(quote.size())));
                    else if (quote.ask() != null) quotes.put(quote.id(), new Quote(false, decode(quote.ask(), market), quantity(quote.size())));
                }
            });
            boolean hasBid = event.newQuotes().stream().anyMatch(quote -> quote.bid() != null);
            boolean hasAsk = event.newQuotes().stream().anyMatch(quote -> quote.ask() != null);
            initialObservation = initialObservation || hasBid && hasAsk;
            return new Change(changed(previousBids, aggregate(true)), changed(previousAsks, aggregate(false)));
        }

        private boolean ready(OrderBookKey key) { return readyBooks.contains(key); }
        private void markReady(OrderBookKey key) { readyBooks.add(key); }
        private void forget(OrderBookKey key) { readyBooks.remove(key); }
        // cTrader exposes no completeness marker; a same-event two-sided observation is the
        // explicit local capture boundary, never a claim of provider-complete depth.
        private boolean initialObservation() { return initialObservation && !aggregate(true).isEmpty()
                && !aggregate(false).isEmpty(); }

        private List<OrderBookLevel> levels(boolean bids, int depth) {
            Comparator<BigDecimal> comparator = bids ? Comparator.reverseOrder() : Comparator.naturalOrder();
            return aggregate(bids).entrySet().stream().sorted(Map.Entry.comparingByKey(comparator))
                    .limit(depth).map(entry -> new OrderBookLevel(entry.getKey(), entry.getValue())).toList();
        }

        private Map<BigDecimal, BigDecimal> aggregate(boolean bids) {
            Map<BigDecimal, BigDecimal> result = new HashMap<>();
            quotes.values().stream().filter(quote -> quote.bid == bids)
                    .forEach(quote -> result.merge(quote.price, quote.quantity, BigDecimal::add));
            return result;
        }

        private List<OrderBookLevel> changed(Map<BigDecimal, BigDecimal> before, Map<BigDecimal, BigDecimal> after) {
            return java.util.stream.Stream.concat(before.keySet().stream(), after.keySet().stream()).distinct()
                    .filter(price -> !java.util.Objects.equals(before.getOrDefault(price, BigDecimal.ZERO),
                            after.getOrDefault(price, BigDecimal.ZERO)))
                    .map(price -> new OrderBookLevel(price, after.getOrDefault(price, BigDecimal.ZERO))).toList();
        }

        private BigDecimal decode(long value, Market market) {
            int precision = market.getMarketConstraints() == null || market.getMarketConstraints().pricePrecision() == null
                    ? 5 : market.getMarketConstraints().pricePrecision();
            return com.hope.trading.ctrader.openapi.codec.CTraderPriceDecoder.decode(value, precision);
        }

        private BigDecimal quantity(long value) { return BigDecimal.valueOf(value, 2); }
        private record Quote(boolean bid, BigDecimal price, BigDecimal quantity) { }
        private record Change(List<OrderBookLevel> bids, List<OrderBookLevel> asks) {
            private boolean changed() { return !bids.isEmpty() || !asks.isEmpty(); }
        }
    }
}
