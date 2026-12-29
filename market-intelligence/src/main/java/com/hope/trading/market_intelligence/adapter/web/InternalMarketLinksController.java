package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.reading.LinksToMarket;
import com.hope.trading.market_intelligence.application.reading.MarketLinksService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** For Trading Core only. It receives markets, never an account or a position (Story 0282). */
@RestController
@RequestMapping("/internal/v1/market-links")
public class InternalMarketLinksController {
    private final MarketLinksService links;

    public InternalMarketLinksController(MarketLinksService links) {
        this.links = links;
    }

    @GetMapping("/{marketId}")
    public ResponseEntity<LinksToMarket> linksTo(@PathVariable UUID marketId,
                                                 @RequestParam List<UUID> otherMarketIds) {
        return ResponseEntity.ok(links.readLinksTo(marketId, otherMarketIds));
    }
}
