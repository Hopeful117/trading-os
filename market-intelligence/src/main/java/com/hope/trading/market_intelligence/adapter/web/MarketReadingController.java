package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.ideas.CheckedIdea;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdeaService;
import com.hope.trading.market_intelligence.application.reading.MarketComparison;
import com.hope.trading.market_intelligence.application.reading.MarketComparisonService;
import com.hope.trading.market_intelligence.application.reading.MarketLinks;
import com.hope.trading.market_intelligence.application.reading.MarketLinksService;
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

/** Public market data only, for the trader and for an authenticated agent (Stories 0274 to 0276, and 0281). */
@RestController
@RequestMapping("/api/v1/intelligence")
public class MarketReadingController {
    private final MarketReadingService readings;
    private final TradeIdeaService ideas;
    private final MarketComparisonService comparisons;
    private final MarketLinksService links;
    private final CheckedIdeaService checkedIdeas;

    public MarketReadingController(MarketReadingService readings, TradeIdeaService ideas,
                                   MarketComparisonService comparisons, MarketLinksService links,
                                   CheckedIdeaService checkedIdeas) {
        this.readings = readings;
        this.ideas = ideas;
        this.comparisons = comparisons;
        this.links = links;
        this.checkedIdeas = checkedIdeas;
    }

    @GetMapping("/market-readings/{marketId}")
    public ResponseEntity<MarketReading> read(Authentication authentication, @PathVariable UUID marketId) {
        requireActor(authentication);
        return ResponseEntity.ok(readings.read(marketId));
    }

    /**
     * Compares the prices of an idea with the market. It creates no plan (Story 0275).
     * With an origin, the idea is kept, to know later what happened next (Story 0297). Its identifier can then be
     * given to the plan (Story 0313).
     */
    @GetMapping("/market-readings/{marketId}/trade-idea")
    public ResponseEntity<KeptIdeaCheck> checkIdea(
            Authentication authentication, @PathVariable UUID marketId,
            @RequestParam TradeDirection direction, @RequestParam EntryType entryType,
            @RequestParam(required = false) BigDecimal entryPrice, @RequestParam BigDecimal stopLoss,
            @RequestParam List<BigDecimal> targets,
            @RequestParam(required = false) CheckedIdea.Origin origin) {
        UUID trader = traderOf(authentication);
        if (origin == CheckedIdea.Origin.MARKET_INTELLIGENCE) {
            throw new MarketReadingException("IDEA_ORIGIN_RESERVED", "Only the service gives this origin", 422);
        }
        TradeIdea idea = new TradeIdea(marketId, direction, entryType, entryPrice, stopLoss, targets);
        TradeIdeaCheck check = ideas.check(idea);
        UUID ideaId = origin == null ? null : checkedIdeas.keep(trader, origin, idea, check);
        return ResponseEntity.ok(new KeptIdeaCheck(ideaId, check));
    }

    /** Says which markets are in a known situation, and why. It creates no scan and no opportunity (Story 0276). */
    @GetMapping("/market-comparison")
    public ResponseEntity<MarketComparison> compare(Authentication authentication,
                                                    @RequestParam List<UUID> marketIds) {
        requireActor(authentication);
        return ResponseEntity.ok(comparisons.compare(marketIds));
    }

    /** Says which currency leads and which markets move together (Story 0281). */
    @GetMapping("/market-links")
    public ResponseEntity<MarketLinks> links(Authentication authentication, @RequestParam List<UUID> marketIds) {
        requireActor(authentication);
        return ResponseEntity.ok(links.read(marketIds));
    }

    static void requireActor(Authentication authentication) {
        traderOf(authentication);
    }

    /** The trader, or the owner of the agent. */
    static UUID traderOf(Authentication authentication) {
        Object principal = authentication == null ? null : authentication.getPrincipal();
        if (principal instanceof MiUserPrincipal user) return user.userId();
        if (principal instanceof MiAgentPrincipal agent) return agent.ownerUserId();
        throw new MarketReadingException("AUTHENTICATION_REQUIRED", "Authenticated actor context is required", 401);
    }
}
