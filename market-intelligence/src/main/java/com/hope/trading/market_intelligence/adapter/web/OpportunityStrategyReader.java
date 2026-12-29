package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.domain.opportunity.TradingOpportunity;
import com.hope.trading.market_intelligence.strategy.application.StrategyDefinitionRepository;
import com.hope.trading.market_intelligence.strategy.application.StrategyMatchRepository;
import com.hope.trading.market_intelligence.strategy.domain.StrategyId;
import com.hope.trading.market_intelligence.strategy.domain.StrategyMatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reads the exact strategy version of each opportunity, without blocking the opportunities themselves. */
@Component
public class OpportunityStrategyReader {
    private static final Logger log = LoggerFactory.getLogger(OpportunityStrategyReader.class);
    private final StrategyMatchRepository matches;
    private final StrategyDefinitionRepository definitions;

    public OpportunityStrategyReader(StrategyMatchRepository matches,
                                     StrategyDefinitionRepository definitions) {
        this.matches = matches;
        this.definitions = definitions;
    }

    /** Strategies by strategy match identifier. A match that cannot be read is absent. */
    Map<UUID, OpportunityStrategyResponse> read(Collection<TradingOpportunity> opportunities) {
        List<UUID> matchIds = opportunities.stream()
                .flatMap(value -> value.strategyMatchId().stream()).distinct().toList();
        if (matchIds.isEmpty()) return Map.of();
        try {
            Map<StrategyVersion, OpportunityStrategyResponse> versions = new HashMap<>();
            Map<UUID, OpportunityStrategyResponse> result = new HashMap<>();
            for (StrategyMatch match : matches.findByIds(matchIds)) {
                result.put(match.matchId(), versions.computeIfAbsent(
                        new StrategyVersion(match.strategyId(), match.strategyVersion()),
                        version -> definitions.find(version.id(), version.version())
                                .map(OpportunityStrategyResponse::from)
                                .orElseGet(() -> OpportunityStrategyResponse.unknown(match))));
            }
            return result;
        } catch (RuntimeException exception) {
            log.warn("Strategy of opportunities is unavailable errorType={}",
                    exception.getClass().getSimpleName());
            return Map.of();
        }
    }

    private record StrategyVersion(StrategyId id, int version) {
    }
}
