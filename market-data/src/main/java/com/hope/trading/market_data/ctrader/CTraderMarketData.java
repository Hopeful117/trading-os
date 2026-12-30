package com.hope.trading.market_data.ctrader;

import com.hope.trading.ctrader.openapi.codec.CTraderPriceDecoder;
import com.hope.trading.market_data.brokerclient.MarketDataProvider;
import com.hope.trading.market_data.ctrader.authentication.CTraderMarketDataProperties;
import com.hope.trading.market_data.helper.InstrumentProductType;
import com.hope.trading.market_data.helper.MarketProvider;
import com.hope.trading.market_data.helper.MarketStateBuilder;
import com.hope.trading.market_data.helper.MarketAvailability;
import com.hope.trading.market_data.model.Market;
import com.hope.trading.market_data.model.MarketActivityCalculationBasis;
import com.hope.trading.market_data.model.MarketConstraints;
import com.hope.trading.market_data.model.MarketHistorySnapshot;
import com.hope.trading.market_data.model.OhlcEvent;
import com.hope.trading.market_data.model.OhlcInterval;
import com.hope.trading.market_data.model.TickerEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

@Component
@Slf4j
@ConditionalOnProperty(name = "ctrader.market-data.enabled", havingValue = "true")
public class CTraderMarketData implements MarketDataProvider {
    // Calendar lookback must account for provider-closed periods while the row count remains bounded.
    private static final int INITIAL_LOOKBACK_MARGIN = 3;
    private static final int MAX_LOOKBACK_ATTEMPTS = 4;
    /** With the weekends, the most rows of one hour cover about 45 days: twice the rows is enough. */
    private static final int LOOKBACK_SLOTS_PER_ROW = 2;

    private final CTraderOpenApiClient client;
    private final CTraderMarketDataProperties properties;
    private final MarketStateBuilder marketStateBuilder;
    private final CTraderMarketStateResolver marketStateResolver;
    private final Clock clock;
    private final Supplier<List<CTraderAddedMarkets.AddedMarket>> addedMarkets;
    private volatile List<String> lastReport = List.of();

    @Autowired
    public CTraderMarketData(CTraderOpenApiClient client, CTraderMarketDataProperties properties,
                             MarketStateBuilder marketStateBuilder, Clock clock, CTraderAddedMarkets addedMarkets) {
        this(client, properties, marketStateBuilder, clock, addedMarkets::all);
    }

    CTraderMarketData(CTraderOpenApiClient client, CTraderMarketDataProperties properties,
                      MarketStateBuilder marketStateBuilder, Clock clock) {
        this(client, properties, marketStateBuilder, clock, List::of);
    }

    CTraderMarketData(CTraderOpenApiClient client, CTraderMarketDataProperties properties,
                      MarketStateBuilder marketStateBuilder, Clock clock,
                      Supplier<List<CTraderAddedMarkets.AddedMarket>> addedMarkets) {
        this.client = client;
        this.properties = properties;
        this.marketStateBuilder = marketStateBuilder;
        this.marketStateResolver = new CTraderMarketStateResolver(clock);
        this.clock = clock;
        this.addedMarkets = addedMarkets;
    }

    @Override
    public List<Market> getMarkets() {
        CTraderMarketNames names = names();
        List<CTraderOpenApiClient.CTraderSymbol> symbols = client.symbols();
        List<Market> markets = symbols.stream().map(symbol -> toMarket(symbol, names))
                .filter(Optional::isPresent).map(Optional::get).toList();
        reportConfiguration(names, symbols, markets);
        Map<String, String> providerSymbolsByIdentity = new HashMap<>();
        for (Market market : markets) {
            String identity = market.getSymbol() + ":" + market.getProductType();
            String previous = providerSymbolsByIdentity.putIfAbsent(identity, market.getProviderSymbol());
            if (previous != null && !previous.equals(market.getProviderSymbol())) {
                throw new IllegalStateException("Ambiguous cTrader mapping for " + identity);
            }
        }
        return markets;
    }

    /** Read again at each use, so that a market added on the site needs no restart (Story 0310). */
    CTraderMarketNames names() {
        return CTraderMarketNames.of(properties.symbolMappings(), properties.symbolProductTypes(),
                name -> contractReference(name).isPresent(), addedMarkets.get());
    }

    @Override
    public MarketProvider getName() { return MarketProvider.CTRADER; }

    @Override
    public Optional<TickerEvent> acquireCurrentSnapshot(Market market) {
        if (market == null || market.getProvider() != MarketProvider.CTRADER) {
            throw new IllegalArgumentException("cTrader market is required");
        }
        if (market.getProviderSymbol() == null || !market.getProviderSymbol().matches("[1-9][0-9]*")) {
            throw new IllegalArgumentException("cTrader provider symbol id is required");
        }
        long symbolId = Long.parseLong(market.getProviderSymbol());
        return client.currentSpot(symbolId).map(spot -> {
            Instant fetchedAt = clock.instant();
            Instant occurredAt = spot.occurredAt() == null ? fetchedAt : spot.occurredAt();
            return new TickerEvent(market.getMarketId(), MarketProvider.CTRADER, market.getSymbol(),
                    CTraderPriceDecoder.decode(spot.bid(), market.getMarketConstraints().pricePrecision()),
                    CTraderPriceDecoder.decode(spot.ask(), market.getMarketConstraints().pricePrecision()),
                    null, null, occurredAt,
                    new CTraderInstrumentIdentity(symbolId, market.getSymbol(), properties.environment().name()).provenance(),
                    fetchedAt, Long.toString(symbolId));
        });
    }

    @Override
    public List<OhlcEvent> findOhlcHistory(Market market, OhlcInterval interval, int limit) {
        return findOhlcHistorySnapshot(market, interval, limit).normalizedEvents();
    }

    @Override
    public MarketHistorySnapshot findOhlcHistorySnapshot(Market market, OhlcInterval interval, int limit) {
        validate(market, interval, limit);
        long symbolId = Long.parseLong(market.getProviderSymbol());
        Instant to = clock.instant();
        CTraderOpenApiClient.CTraderSymbol symbol = new CTraderOpenApiClient.CTraderSymbol(
                symbolId,
                market.getSymbol(),
                market.getMarketConstraints().pricePrecision(),
                0,
                0,
                0
        );
        int maxLookbackSlots = LOOKBACK_SLOTS_PER_ROW * properties.maxTrendbarRows();
        int lookbackSlots = Math.min(maxLookbackSlots, limit + INITIAL_LOOKBACK_MARGIN);
        List<OhlcEvent> events = List.of();
        for (int attempt = 0; attempt < MAX_LOOKBACK_ATTEMPTS; attempt++) {
            Instant from = to.minus(interval.getDuration().multipliedBy(lookbackSlots));
            events = client.trendbars(symbolId, period(interval), from, to, limit).stream()
                    .map(bar -> toEvent(market, interval, symbol, bar, to))
                    .sorted(Comparator.comparing(OhlcEvent::openTime))
                    .toList();
            if (events.stream().filter(OhlcEvent::closed).count() >= limit
                    || lookbackSlots >= maxLookbackSlots) {
                break;
            }
            lookbackSlots = Math.min(maxLookbackSlots, lookbackSlots * 2);
        }
        return new MarketHistorySnapshot(events, events.stream().filter(OhlcEvent::closed).toList(),
                MarketActivityCalculationBasis.CLOSE_PRICE_FALLBACK);
    }

    @Override
    public List<OhlcEvent> findOhlcHistoryRange(Market market, OhlcInterval interval,
                                                Instant fromInclusive, Instant toExclusive, int limit) {
        validate(market, interval, limit);
        if (fromInclusive == null || toExclusive == null || !fromInclusive.isBefore(toExclusive)) {
            throw new IllegalArgumentException("cTrader OHLC range must be ordered");
        }
        long symbolId = Long.parseLong(market.getProviderSymbol());
        CTraderOpenApiClient.CTraderSymbol symbol = new CTraderOpenApiClient.CTraderSymbol(
                symbolId, market.getSymbol(), market.getMarketConstraints().pricePrecision(), 0, 0, 0);
        return client.trendbars(symbolId, period(interval), fromInclusive, toExclusive, limit).stream()
                .map(bar -> toEvent(market, interval, symbol, bar, toExclusive))
                .sorted(Comparator.comparing(OhlcEvent::openTime))
                .toList();
    }

    /** Says once, then after each change, which configured markets are missing, off or without a contract. */
    private void reportConfiguration(CTraderMarketNames names, List<CTraderOpenApiClient.CTraderSymbol> symbols,
                                     List<Market> markets) {
        List<String> report = CTraderConfigurationReport.of(names.symbols(), symbols, markets);
        if (report.equals(lastReport)) return;
        lastReport = report;
        report.forEach(line -> log.info("CTRADER_MARKET_CONFIGURATION {}", line));
    }

    private Optional<Market> toMarket(CTraderOpenApiClient.CTraderSymbol symbol, CTraderMarketNames names) {
        String canonical = names.symbols().get(symbol.name());
        if (canonical == null || canonical.isBlank()) return Optional.empty();
        String[] assets = canonical.split("/", 2);
        if (assets.length != 2 || assets[0].isBlank() || assets[1].isBlank()) return Optional.empty();
        if (symbol.minVolume() <= 0 || symbol.maxVolume() <= 0 || symbol.stepVolume() <= 0) {
            log.warn("CTRADER_MARKET_REJECTED_CONSTRAINTS providerSymbol={} reason=missing_volume_limits", symbol.name());
            return Optional.empty();
        }
        var reference = contractReference(symbol.name());
        if (reference.isPresent() && !canonical.equals(reference.get().canonicalInstrument())) {
            log.warn("CTRADER_MARKET_REJECTED_CONTRACT_REFERENCE providerSymbol={} reason=canonical_mapping_mismatch",
                    symbol.name());
            return Optional.empty();
        }
        return productType(symbol.name(), names, reference.orElse(null)).map(type -> Market.builder()
                .provider(MarketProvider.CTRADER).symbol(canonical)
                .providerSymbol(Long.toString(symbol.id())).baseAsset(assets[0]).quoteAsset(assets[1])
                .productType(type)
                .quantityUnit(reference.map(CTraderMarketDataProperties.ContractReference::quantityUnit)
                        .orElse(null))
                .contractMultiplier(reference.map(CTraderMarketDataProperties.ContractReference::contractMultiplier)
                        .orElse(null))
                .contractSourceId(reference.map(CTraderMarketDataProperties.ContractReference::sourceId)
                        .orElse(null))
                .contractSourceVersion(reference.map(CTraderMarketDataProperties.ContractReference::sourceVersion)
                        .orElse(null))
                .contractObservedAt(reference.map(CTraderMarketDataProperties.ContractReference::effectiveFrom)
                        .orElse(null))
                // Symbol metadata alone is not proof that an order is executable now.
                .marketState(marketStateResolver.resolve(symbol))
                .marketConstraints(MarketConstraints.builder()
                        // cTrader volumes are expressed in centi-units.
                        .minimumOrderSize(canonicalQuantity(symbol.minVolume()))
                        .maximumOrderSize(canonicalQuantity(symbol.maxVolume()))
                        .orderStepSize(canonicalQuantity(symbol.stepVolume()))
                        .quantityPrecision(quantityPrecision(
                                canonicalQuantity(symbol.minVolume()),
                                canonicalQuantity(symbol.maxVolume()),
                                canonicalQuantity(symbol.stepVolume())))
                        .tickSize(BigDecimal.ONE.movePointLeft(symbol.digits()))
                .pricePrecision(symbol.digits()).build()).build());
    }

    private BigDecimal canonicalQuantity(long providerVolume) {
        return BigDecimal.valueOf(providerVolume).movePointLeft(2);
    }

    private int quantityPrecision(BigDecimal... canonicalQuantities) {
        int precision = 0;
        for (BigDecimal quantity : canonicalQuantities) {
            precision = Math.max(precision, quantity.stripTrailingZeros().scale());
        }
        return precision;
    }

    private Optional<InstrumentProductType> productType(String providerSymbol, CTraderMarketNames names,
                                                         CTraderMarketDataProperties.ContractReference reference) {
        if (reference != null) {
            try {
                return Optional.of(InstrumentProductType.valueOf(reference.productType().trim().toUpperCase()));
            } catch (IllegalArgumentException exception) {
                log.warn("CTRADER_MARKET_REJECTED_CONTRACT_REFERENCE providerSymbol={} reason=invalid_product_type",
                        providerSymbol);
                return Optional.empty();
            }
        }
        String configured = names.productTypes().get(providerSymbol);
        // The configuration report names the markets without a product type.
        if (configured == null || configured.isBlank()) return Optional.empty();
        try {
            return Optional.of(InstrumentProductType.valueOf(configured.trim().toUpperCase()));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Invalid cTrader product type for provider symbol "
                    + providerSymbol, exception);
        }
    }

    private Optional<CTraderMarketDataProperties.ContractReference> contractReference(String providerSymbol) {
        Instant now = clock.instant();
        var matches = properties.contractReferences().stream()
                .filter(reference -> reference != null
                        && reference.accountExternalId() == properties.externalAccountId()
                        && reference.environment() == properties.environment()
                        && providerSymbol.equals(reference.providerSymbol())
                        && reference.acceptedAt(now))
                .sorted(java.util.Comparator.comparing(
                        CTraderMarketDataProperties.ContractReference::effectiveFrom,
                        java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())).reversed())
                .toList();
        if (matches.isEmpty()) return Optional.empty();
        var selected = matches.getFirst();
        if (matches.stream().skip(1).anyMatch(reference ->
                java.util.Objects.equals(reference.effectiveFrom(), selected.effectiveFrom())
                        && !reference.equals(selected))) {
            throw new IllegalStateException("Contradictory cTrader contract references for " + providerSymbol);
        }
        return Optional.of(selected);
    }

    private OhlcEvent toEvent(Market market, OhlcInterval interval, CTraderOpenApiClient.CTraderSymbol symbol,
                              CTraderOpenApiClient.CTraderTrendbar bar, Instant cutoff) {
        Instant open = Instant.ofEpochSecond(bar.timestamp());
        Instant close = open.plus(interval.getDuration());
        BigDecimal low = CTraderPriceDecoder.decode(bar.low(), symbol.digits());
        return new OhlcEvent(market.getMarketId(), MarketProvider.CTRADER, market.getSymbol(), interval, open, close,
                low.add(CTraderPriceDecoder.decode(bar.open(), symbol.digits())),
                low.add(CTraderPriceDecoder.decode(bar.high(), symbol.digits())), low,
                low.add(CTraderPriceDecoder.decode(bar.close(), symbol.digits())),
                bar.volume() > 0 ? BigDecimal.valueOf(bar.volume()) : null, null, null,
                !close.isAfter(cutoff), open, false,
                new CTraderInstrumentIdentity(symbol.id(), symbol.name(), properties.environment().name()).provenance(),
                clock.instant(), Long.toString(symbol.id()));
    }

    private String period(OhlcInterval interval) {
        return switch (interval) {
            case ONE_MINUTE -> "M1";
            case FIVE_MINUTES -> "M5";
            case FIFTEEN_MINUTES -> "M15";
            case THIRTY_MINUTES -> "M30";
            case ONE_HOUR -> "H1";
            case FOUR_HOURS -> "H4";
            case TWELVE_HOURS -> "H12";
            case ONE_DAY -> "D1";
            case ONE_WEEK -> "W1";
        };
    }

    private void validate(Market market, OhlcInterval interval, int limit) {
        if (market == null || market.getProvider() != MarketProvider.CTRADER) throw new IllegalArgumentException("cTrader market is required");
        if (interval == null || limit < 1 || limit > 720) throw new IllegalArgumentException("bounded cTrader OHLC request is required");
        if (market.getProviderSymbol() == null || !market.getProviderSymbol().matches("[1-9][0-9]*")) {
            throw new IllegalArgumentException("cTrader provider symbol must be a numeric symbol id");
        }
    }
}
