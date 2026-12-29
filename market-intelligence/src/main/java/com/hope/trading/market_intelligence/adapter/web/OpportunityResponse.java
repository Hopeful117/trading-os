package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.domain.opportunity.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

public record OpportunityResponse(
        UUID id, long version, String status, String instrument, String direction,
        String scenario, String timeframe, String type, String origin, BigDecimal score,
        String scoreSemantics,
        String explanation, Set<UUID> observationIds, Set<UUID> aiAnalysisIds,
        Instant evaluatedAt, Instant validFrom, Instant validUntil, Instant createdAt,
           UUID strategyMatchId, UUID marketId, UUID accountId, UUID sourceScanId,
           UUID sourceScanMarketId, UUID analysisExecutionId, MarketThesisReference marketThesis,
           OpportunitySetupResponse setup, MarketThesisResponse thesis,
           OpportunityRankingResponse ranking, OpportunityStrategyResponse strategy
) {
    static OpportunityResponse from(TradingOpportunity value) {
        return from(value, null, null);
    }

    static OpportunityResponse from(TradingOpportunity value, MarketThesisResponse thesis) {
        return from(value, thesis, null);
    }

    static OpportunityResponse from(TradingOpportunity value, MarketThesisResponse thesis,
                                     OpportunityRankingResponse ranking) {
        // The strategy was not read here: null, not UNKNOWN.
        return from(value, thesis, ranking, null);
    }

    static OpportunityResponse from(TradingOpportunity value, MarketThesisResponse thesis,
                                     OpportunityRankingResponse ranking,
                                     OpportunityStrategyResponse strategy) {
        return new OpportunityResponse(
                value.id().value(), value.version().value(), value.status().name(),
                value.instrument(), value.direction().name(), value.scenario(),
                value.timeframe(), value.type().name(), value.origin().name(),
                value.score().value(), OpportunityScore.SEMANTICS, value.explanation(),
                value.observations().stream().map(ObservationReference::observationId)
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()),
                value.aiAnalyses().stream().map(AiAnalysisReference::analysisId)
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()),
                value.evaluatedAt(), value.validFrom(), value.validUntil().orElse(null),
                  value.createdAt(), value.strategyMatchId().orElse(null), value.marketId().orElse(null),
                   value.accountId().orElse(null), value.sourceScanId().orElse(null),
                value.sourceScanMarketId().orElse(null), value.analysisExecutionId().orElse(null),
                value.marketThesis().orElse(null),
                    OpportunitySetupResponse.from(value.setup().orElse(null)).orElse(null), thesis, ranking,
                strategy);
    }
}
