package com.hope.trading.market_data.controller;

import com.hope.trading.market_data.dto.MarketResponse;
import com.hope.trading.market_data.helper.MarketMapper;
import com.hope.trading.market_data.model.*;
import com.hope.trading.market_data.service.MarketHistoryService;
import com.hope.trading.market_data.service.MarketService;
import com.hope.trading.market_data.service.MarketSubscriptionService;
import com.hope.trading.market_data.service.MarketSynchronization;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/markets")
@RequiredArgsConstructor
public class MarketController {

    private static final int MAX_RANGE_CANDLES = 720;

    private final MarketSynchronization marketSynchronization;
    private final MarketService marketService;
    private final MarketMapper marketMapper;
    private final MarketSubscriptionService marketSubscriptionService;
    private final MarketHistoryService marketHistoryService;


    @GetMapping
    public ResponseEntity <List<MarketResponse>> findAll(
            @RequestParam(required = false) String instrument) {
        List<Market> markets = marketService.findAll().stream()
                .filter(market -> instrument == null
                        || market.getSymbol().equalsIgnoreCase(instrument)
                        || (market.getProviderSymbol() != null
                        && market.getProviderSymbol().equalsIgnoreCase(instrument)))
                .toList();
        Map<String, Set<String>> providerSymbolsByIdentity = markets.stream()
                .collect(Collectors.groupingBy(this::identityKey,
                        Collectors.mapping(Market::getProviderSymbol, Collectors.toSet())));
        return ResponseEntity.ok(markets.stream()
                .map(market -> marketMapper.toDto(market,
                        providerSymbolsByIdentity.get(identityKey(market)).size() == 1
                                && market.getProviderSymbol() != null
                                && !market.getProviderSymbol().isBlank()))
                .toList());
    }

    private String identityKey(Market market) {
        return String.valueOf(market.getProvider()) + "|"
                + String.valueOf(market.getSymbol()) + "|"
                + String.valueOf(market.getProductType());
    }


    @GetMapping("/{marketId}")
    public ResponseEntity <MarketResponse> findById(
            @PathVariable UUID marketId
    ) {

        Market market = marketService.findById(marketId)
                .orElseThrow(() ->
                        new RuntimeException("Market not found")
                );

        return ResponseEntity.ok( marketMapper.toDto(market));
    }

    @GetMapping("/by-ids")
    public ResponseEntity<List<MarketResponse>> findByIds(@RequestParam Set<UUID> ids) {
        List<Market> markets = marketService.findByIds(ids);
        Map<String, Set<String>> providerSymbolsByIdentity = markets.stream()
                .collect(Collectors.groupingBy(this::identityKey,
                        Collectors.mapping(Market::getProviderSymbol, Collectors.toSet())));
        return ResponseEntity.ok(markets.stream()
                .map(market -> marketMapper.toDto(market,
                        providerSymbolsByIdentity.get(identityKey(market)).size() == 1
                                && market.getProviderSymbol() != null
                                && !market.getProviderSymbol().isBlank()))
                .toList());
    }

    @PostMapping("/synchronize")
    public ResponseEntity<Void> synchronize() {

        marketSynchronization.synchronizeMarkets();

        return ResponseEntity.ok().build();
    }

    @PostMapping("/{marketId}/subscriptions")
    public ResponseEntity<Void> subscribe(
            @PathVariable UUID marketId,
            @RequestBody MarketStreamRequest request
    ) {
        marketSubscriptionService.subscribe(
                marketId,
                request
        );

        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{marketId}/subscriptions")
    public ResponseEntity<Void> unsubscribe(
            @PathVariable UUID marketId,
            @RequestBody MarketStreamRequest request
    ) {
        marketSubscriptionService.unsubscribe(
                marketId,
                request
        );

        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{marketId}/ohlc")
    public ResponseEntity<List<OhlcEvent>> findOhlcHistory(
            @PathVariable UUID marketId,
            @RequestParam OhlcInterval interval,
            @RequestParam(defaultValue = "200") int limit
    ) {
        return ResponseEntity.ok(
                marketHistoryService.findOhlcHistory(
                        marketId,
                        interval,
                        limit
                )
        );
    }

    /**
     * Closed candles that open between two dates, read from the provider and not stored.
     * One request covers at most {@value #MAX_RANGE_CANDLES} candle durations: a longer period takes several requests.
     */
    @GetMapping("/{marketId}/ohlc/range")
    public ResponseEntity<List<OhlcEvent>> findOhlcHistoryRange(
            @PathVariable UUID marketId,
            @RequestParam OhlcInterval interval,
            @RequestParam Instant fromInclusive,
            @RequestParam Instant toExclusive
    ) {
        if (!fromInclusive.isBefore(toExclusive) || toExclusive.isAfter(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The period must start before it ends, and end in the past");
        }
        if (Duration.between(fromInclusive, toExclusive)
                .compareTo(interval.getDuration().multipliedBy(MAX_RANGE_CANDLES)) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The period must not exceed " + MAX_RANGE_CANDLES + " candles");
        }
        return ResponseEntity.ok(marketHistoryService
                .findOhlcHistoryRange(marketId, interval, fromInclusive, toExclusive, MAX_RANGE_CANDLES).stream()
                .filter(OhlcEvent::closed)
                .toList());
    }

}
