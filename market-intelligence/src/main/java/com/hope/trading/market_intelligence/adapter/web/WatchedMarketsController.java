package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.ideas.IdeaRule;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.watch.WatchedMarkets;
import com.hope.trading.market_intelligence.application.watch.WatchedMarketsService;
import com.hope.trading.market_intelligence.application.watch.WatchedMarketsService.WatchedMarketView;
import com.hope.trading.market_intelligence.config.MarketWatchProperties;
import com.hope.trading.market_intelligence.security.MiUserPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** The list of the watched markets, for the trader only: an agent never changes the watch (ADR-118). */
@RestController
@RequestMapping("/api/v1/intelligence/market-watch/markets")
public class WatchedMarketsController {
    private static final Logger log = LoggerFactory.getLogger(WatchedMarketsController.class);

    /** The ideas of Market Intelligence exist only on some of the watched markets. */
    public record WatchedMarketList(String provider, int maximum, long readingEveryMinutes, List<String> ideaMarkets,
                                    List<WatchedMarketView> markets) { }

    private final WatchedMarketsService service;
    private final WatchedMarkets watched;
    private final List<String> ideaMarkets;

    public WatchedMarketsController(WatchedMarketsService service, WatchedMarkets watched, List<IdeaRule> rules) {
        this.service = service;
        this.watched = watched;
        this.ideaMarkets = rules.stream().flatMap(rule -> rule.markets().stream()).distinct().sorted().toList();
    }

    @GetMapping
    public ResponseEntity<WatchedMarketList> list(Authentication authentication) {
        requireTrader(authentication);
        return ResponseEntity.ok(answer());
    }

    @PutMapping("/{marketId}")
    public ResponseEntity<WatchedMarketList> add(Authentication authentication, @PathVariable UUID marketId) {
        UUID trader = requireTrader(authentication);
        service.add(marketId);
        log.info("Watched market added marketId={} userId={}", marketId, trader);
        return ResponseEntity.ok(answer());
    }

    /** By name, because a watched market can be absent from the catalogue. */
    @DeleteMapping
    public ResponseEntity<WatchedMarketList> remove(Authentication authentication, @RequestParam String symbol) {
        UUID trader = requireTrader(authentication);
        service.remove(symbol);
        log.info("Watched market removed userId={}", trader);
        return ResponseEntity.ok(answer());
    }

    private WatchedMarketList answer() {
        return new WatchedMarketList(watched.provider(), MarketWatchProperties.MAX_MARKETS,
                watched.interval().toMinutes(), ideaMarkets, service.list());
    }

    private static UUID requireTrader(Authentication authentication) {
        MarketReadingController.requireActor(authentication);
        if (authentication.getPrincipal() instanceof MiUserPrincipal user) return user.userId();
        throw new MarketReadingException("WATCH_CHANGE_RESERVED_TO_TRADER", "Only the trader can change the watch", 403);
    }
}
