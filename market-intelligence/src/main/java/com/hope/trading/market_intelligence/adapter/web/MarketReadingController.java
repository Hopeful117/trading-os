package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.reading.MarketReading;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.reading.MarketReadingService;
import com.hope.trading.market_intelligence.security.MiAgentPrincipal;
import com.hope.trading.market_intelligence.security.MiUserPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Public market data only, for the trader and for an authenticated agent (Story 0274). */
@RestController
@RequestMapping("/api/v1/intelligence/market-readings")
public class MarketReadingController {
    private final MarketReadingService readings;

    public MarketReadingController(MarketReadingService readings) {
        this.readings = readings;
    }

    @GetMapping("/{marketId}")
    public ResponseEntity<MarketReading> read(Authentication authentication, @PathVariable UUID marketId) {
        Object principal = authentication == null ? null : authentication.getPrincipal();
        if (!(principal instanceof MiUserPrincipal) && !(principal instanceof MiAgentPrincipal)) {
            throw new MarketReadingException(
                    "AUTHENTICATION_REQUIRED", "Authenticated actor context is required", 401);
        }
        return ResponseEntity.ok(readings.read(marketId));
    }
}
