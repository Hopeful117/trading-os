package com.hope.trading.market_intelligence.adapter.marketdata;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@FeignClient(name = "market-data", configuration = MarketDataFeignConfiguration.class)
public interface MarketDataClient {
    @GetMapping("/api/v1/markets")
    List<MarketResponse> findAllMarkets();

    @GetMapping("/api/v1/markets/by-ids")
    List<MarketResponse> findMarketsByIds(@RequestParam("ids") List<UUID> ids);

    @GetMapping("/api/v1/markets/{marketId}")
    MarketResponse findMarket(@PathVariable UUID marketId);

    @PostMapping("/internal/markets/prices/snapshot")
    List<MarketPriceSnapshotResponse> findPriceSnapshots(
            @RequestBody MarketPriceSnapshotRequest request
    );

    @GetMapping("/api/v1/markets/{marketId}/ohlc")
    List<OhlcResponse> findOhlc(
            @PathVariable UUID marketId,
            @RequestParam String interval,
            @RequestParam int limit
    );

    /** Closed candles only, 720 at most. The period must be over. */
    @GetMapping("/api/v1/markets/{marketId}/ohlc/range")
    List<OhlcResponse> findOhlcRange(
            @PathVariable UUID marketId,
            @RequestParam String interval,
            @RequestParam Instant fromInclusive,
            @RequestParam Instant toExclusive
    );

    @GetMapping("/api/v1/markets/{marketId}/usual-spreads")
    UsualSpreadResponse findUsualSpreads(@PathVariable UUID marketId);

    @GetMapping("/internal/v1/market-facts/{marketId}")
    MarketFactsResponse findMarketFacts(
            @PathVariable UUID marketId,
            @RequestParam OhlcInterval interval,
            @RequestParam long activityWindowMinutes,
            @RequestParam int readinessLookbackCandles,
            @RequestParam int minimumCompletedCandles,
            @RequestParam long maxObservationAgeSeconds
    );
}
