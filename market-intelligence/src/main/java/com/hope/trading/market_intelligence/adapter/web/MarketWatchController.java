package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.watch.MarketWatch;
import com.hope.trading.market_intelligence.application.watch.MarketWatchQuery;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** What appeared on the watched markets, for the trader and for an authenticated agent (Story 0280). */
@RestController
@RequestMapping("/api/v1/intelligence")
public class MarketWatchController {
    private final MarketWatchQuery watch;

    public MarketWatchController(MarketWatchQuery watch) {
        this.watch = watch;
    }

    @GetMapping("/market-watch")
    public ResponseEntity<MarketWatch> read(Authentication authentication,
                                            @RequestParam(required = false) Instant since) {
        MarketReadingController.requireActor(authentication);
        return ResponseEntity.ok(watch.read(since));
    }
}
