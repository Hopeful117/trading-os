package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.ideas.IdeaProducer;
import com.hope.trading.market_intelligence.application.ideas.ProposedIdeas;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The ideas of Market Intelligence, for the trader and for an authenticated agent (Story 0302). Public prices only. */
@RestController
@RequestMapping("/api/v1/intelligence")
public class ProposedIdeaController {
    private final IdeaProducer ideas;

    public ProposedIdeaController(IdeaProducer ideas) {
        this.ideas = ideas;
    }

    @GetMapping("/trade-ideas")
    public ResponseEntity<ProposedIdeas> read(Authentication authentication) {
        MarketReadingController.requireActor(authentication);
        return ResponseEntity.ok(ideas.read());
    }
}
