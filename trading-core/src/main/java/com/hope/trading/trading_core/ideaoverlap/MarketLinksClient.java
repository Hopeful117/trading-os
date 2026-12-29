package com.hope.trading.trading_core.ideaoverlap;

import com.hope.trading.trading_core.config.MarketIntelligenceFeignConfiguration;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Sends market identifiers only, never the account or the positions. */
@FeignClient(name = "market-intelligence", contextId = "marketLinksClient",
        configuration = MarketIntelligenceFeignConfiguration.class)
public interface MarketLinksClient {
    @GetMapping("/internal/v1/market-links/{marketId}")
    LinksToMarket linksTo(@PathVariable("marketId") UUID marketId,
                          @RequestParam("otherMarketIds") List<UUID> otherMarketIds);

    record LinksToMarket(UUID marketId, BigDecimal linkedFrom, List<LinkTo> links) { }

    record LinkTo(UUID marketId, BigDecimal value, Integer days, boolean linked, String reason,
                  UUID problemMarketId) { }
}
