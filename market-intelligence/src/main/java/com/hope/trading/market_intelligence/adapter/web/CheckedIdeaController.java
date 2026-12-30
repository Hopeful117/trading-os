package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.ideas.CheckedIdeaService;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdeas;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** The ideas of the trader and of their agent, never those of another trader (Story 0297). */
@RestController
@RequestMapping("/api/v1/intelligence")
public class CheckedIdeaController {
    private final CheckedIdeaService ideas;

    public CheckedIdeaController(CheckedIdeaService ideas) {
        this.ideas = ideas;
    }

    @GetMapping("/checked-ideas")
    public ResponseEntity<CheckedIdeas> read(Authentication authentication,
                                             @RequestParam(required = false) Instant since) {
        return ResponseEntity.ok(ideas.read(MarketReadingController.traderOf(authentication), since));
    }
}
