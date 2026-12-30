package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.forecast.RangeForecast;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** How far a market can move in the next four hours, for the trader and for an authenticated agent (Story 0291). */
@RestController
@RequestMapping("/api/v1/intelligence")
public class RangeForecastController {
    private final RangeForecastService forecasts;

    public RangeForecastController(RangeForecastService forecasts) {
        this.forecasts = forecasts;
    }

    @GetMapping("/range-forecasts/{marketId}")
    public ResponseEntity<RangeForecast> read(Authentication authentication, @PathVariable UUID marketId) {
        MarketReadingController.requireActor(authentication);
        return ResponseEntity.ok(forecasts.read(marketId));
    }
}
