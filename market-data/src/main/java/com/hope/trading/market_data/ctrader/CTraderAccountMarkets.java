package com.hope.trading.market_data.ctrader;

import com.hope.trading.market_data.ctrader.CTraderAddedMarkets.AddedMarket;
import com.hope.trading.market_data.ctrader.CTraderOpenApiClient.CTraderListedMarket;
import com.hope.trading.market_data.helper.InstrumentProductType;
import com.hope.trading.market_data.helper.MarketProvider;
import com.hope.trading.market_data.model.Market;
import com.hope.trading.market_data.service.MarketSynchronization;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The markets of the cTrader account that Trading OS does not read yet, and their addition by the trader
 * (Story 0310, ADR-118). An added market can only be read: it never receives a contract here.
 */
@Service
@Slf4j
@ConditionalOnProperty(name = "ctrader.market-data.enabled", havingValue = "true")
public class CTraderAccountMarkets {
    public record AvailableMarket(String providerName, String symbol, String description) { }

    private final CTraderOpenApiClient client;
    private final CTraderMarketData marketData;
    private final CTraderAddedMarkets added;
    private final MarketSynchronization synchronization;
    private final Clock clock;

    public CTraderAccountMarkets(CTraderOpenApiClient client, CTraderMarketData marketData, CTraderAddedMarkets added,
                                 MarketSynchronization synchronization, Clock clock) {
        this.client = client;
        this.marketData = marketData;
        this.added = added;
        this.synchronization = synchronization;
        this.clock = clock;
    }

    public List<AvailableMarket> available() {
        CTraderMarketNames names = marketData.names();
        return listed().stream().filter(CTraderListedMarket::enabled)
                .flatMap(market -> symbol(market).filter(symbol -> !names.isOn(market.name(), symbol))
                        .map(symbol -> new AvailableMarket(market.name(), symbol, market.description())).stream())
                .sorted(Comparator.comparing(AvailableMarket::symbol).thenComparing(AvailableMarket::providerName))
                .toList();
    }

    /** Adds the market and reads the catalogue at once. When one of the two fails, nothing is kept. */
    public Market add(String providerName, InstrumentProductType productType) {
        if (productType != InstrumentProductType.CFD && productType != InstrumentProductType.SPOT) {
            throw new CTraderMarketRefusedException(422, "CTRADER_PRODUCT_TYPE_REQUIRED", "CFD or SPOT is required");
        }
        CTraderListedMarket listed = listed().stream()
                .filter(market -> market.enabled() && market.name().equals(providerName)).findFirst()
                .orElseThrow(() -> new CTraderMarketRefusedException(404, "CTRADER_MARKET_NOT_FOUND",
                        "The account has no market with this name"));
        String symbol = symbol(listed).orElseThrow(CTraderAccountMarkets::notUsable);
        AddedMarket market = new AddedMarket(listed.name(), symbol, productType);
        if (marketData.names().isOn(listed.name(), symbol) || !added.add(market, clock.instant())) {
            throw new CTraderMarketRefusedException(409, "CTRADER_MARKET_ALREADY_KNOWN",
                    "Trading OS already has a market with this name");
        }
        boolean kept = false;
        try {
            Market result = answered(() -> synchronization.synchronizeMarkets(MarketProvider.CTRADER)).stream()
                    .filter(value -> symbol.equals(value.getSymbol()) && value.getProductType() == productType)
                    .findFirst().orElseThrow(CTraderAccountMarkets::notUsable);
            kept = true;
            log.info("CTRADER_MARKET_ADDED market={} providerSymbol={} productType={}", symbol, listed.name(),
                    productType);
            return result;
        } finally {
            if (!kept) added.delete(market);
        }
    }

    /** From the two assets of the account, never from the text of the name. "US100.cash" gives "US100". */
    private static Optional<String> symbol(CTraderListedMarket market) {
        if (market.baseAsset() == null || market.quoteAsset() == null) return Optional.empty();
        String base = market.baseAsset().trim().toUpperCase(Locale.ROOT).split("\\.", 2)[0];
        String symbol = base + "/" + market.quoteAsset().trim().toUpperCase(Locale.ROOT);
        return symbol.matches("[A-Z0-9]+/[A-Z]{3}") ? Optional.of(symbol) : Optional.empty();
    }

    private List<CTraderListedMarket> listed() {
        return answered(client::listedMarkets);
    }

    private static <T> T answered(Supplier<T> request) {
        try {
            return request.get();
        } catch (RuntimeException exception) {
            log.warn("CTRADER_ACCOUNT_MARKETS_UNAVAILABLE errorType={}", exception.getClass().getSimpleName());
            throw new CTraderMarketRefusedException(503, "CTRADER_MARKETS_UNAVAILABLE",
                    "The markets of the account cannot be read");
        }
    }

    private static CTraderMarketRefusedException notUsable() {
        return new CTraderMarketRefusedException(422, "CTRADER_MARKET_NOT_USABLE",
                "The account does not give what Trading OS needs for this market");
    }
}
