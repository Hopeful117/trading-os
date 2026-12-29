package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.reading.MarketReading;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.reading.MarketReadingService;
import com.hope.trading.market_intelligence.application.reading.TradeIdea;
import com.hope.trading.market_intelligence.application.reading.TradeIdeaCheck;
import com.hope.trading.market_intelligence.application.reading.TradeIdeaService;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import com.hope.trading.market_intelligence.security.MiAgentPrincipal;
import com.hope.trading.market_intelligence.security.MiUserPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Public market data only, for the trader and for an authenticated agent (Stories 0274 and 0275). */
@RestController
@RequestMapping("/api/v1/intelligence/market-readings")
public class MarketReadingController {
    private final MarketReadingService readings;
    private final TradeIdeaService ideas;

    public MarketReadingController(MarketReadingService readings, TradeIdeaService ideas) {
        this.readings = readings;
        this.ideas = ideas;
    }

    @GetMapping("/{marketId}")
    public ResponseEntity<MarketReading> read(Authentication authentication, @PathVariable UUID marketId) {
        requireActor(authentication);
        return ResponseEntity.ok(readings.read(marketId));
    }

    /** Compares the prices of an idea with the market. It creates no plan (Story 0275). */
    @GetMapping("/{marketId}/trade-idea")
    public ResponseEntity<TradeIdeaCheck> checkIdea(
            Authentication authentication, @PathVariable UUID marketId,
            @RequestParam TradeDirection direction, @RequestParam EntryType entryType,
            @RequestParam(required = false) BigDecimal entryPrice, @RequestParam BigDecimal stopLoss,
            @RequestParam List<BigDecimal> targets) {
        requireActor(authentication);
        return ResponseEntity.ok(ideas.check(
                new TradeIdea(marketId, direction, entryType, entryPrice, stopLoss, targets)));
    }

    private static void requireActor(Authentication authentication) {
        Object principal = authentication == null ? null : authentication.getPrincipal();
        if (!(principal instanceof MiUserPrincipal) && !(principal instanceof MiAgentPrincipal)) {
            throw new MarketReadingException(
                    "AUTHENTICATION_REQUIRED", "Authenticated actor context is required", 401);
        }
    }
}
