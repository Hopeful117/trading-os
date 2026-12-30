package com.hope.trading.trading_core.tradereview;

import com.hope.trading.trading_core.config.MarketIntelligenceFeignConfiguration;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Reads the kept ideas. It sends no account, plan, quantity or amount of money (ADR-119). */
@FeignClient(name = "market-intelligence", contextId = "ideaClient",
        configuration = MarketIntelligenceFeignConfiguration.class)
public interface IdeaClient {
    /** The ideas of this trader and those of Market Intelligence. Any other identifier is left out. */
    @GetMapping("/internal/v1/ideas")
    List<Idea> find(@RequestParam("ownerId") UUID ownerId, @RequestParam("ideaIds") Collection<UUID> ideaIds);

    /** The ideas checked by this trader. The dates are in the ISO format. */
    @GetMapping("/internal/v1/ideas/checked")
    List<Idea> checkedBetween(@RequestParam("ownerId") UUID ownerId, @RequestParam("from") String from,
                              @RequestParam("until") String until);

    /** The result is in R, where 1 R is the amount risked. Without an outcome, the idea is still waiting. */
    record Idea(UUID ideaId, String origin, UUID marketId, String symbol, String direction, Instant checkedAt,
                Instant endsAt, BigDecimal entryPrice, BigDecimal stopLoss, BigDecimal firstTarget, boolean revised,
                String outcome, String reason, BigDecimal r) { }
}
