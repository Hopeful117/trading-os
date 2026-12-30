package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.ideas.CheckedIdeaService;
import com.hope.trading.market_intelligence.application.ideas.IdeaRecord;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** For Trading Core only. It receives no account, plan or result of a trade (Story 0313, ADR-119). */
@RestController
@RequestMapping("/internal/v1/ideas")
public class InternalIdeaController {
    private final CheckedIdeaService ideas;

    public InternalIdeaController(CheckedIdeaService ideas) {
        this.ideas = ideas;
    }

    /** An idea of another trader is left out, like an unknown one. */
    @GetMapping
    public ResponseEntity<List<IdeaRecord>> find(@RequestParam UUID ownerId, @RequestParam List<UUID> ideaIds) {
        return ResponseEntity.ok(ideas.find(ownerId, ideaIds));
    }

    @GetMapping("/checked")
    public ResponseEntity<List<IdeaRecord>> between(@RequestParam UUID ownerId, @RequestParam Instant from,
                                                    @RequestParam Instant until) {
        return ResponseEntity.ok(ideas.between(ownerId, from, until));
    }
}
