package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.domain.tradeplan.*;
import com.hope.trading.market_intelligence.application.tradeplan.TradePlanOriginContext;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

public record TradePlanResponse(
        UUID id, long version, Long previousVersion, String status,
        String origin, UUID authorId,
        UUID planningContextId, long planningContextVersion, Instant contextCapturedAt,
         String instrument, String instrumentProvider, String instrumentProductType,
         String direction, String entryType, BigDecimal entryPrice,
        BigDecimal stopLoss, List<BigDecimal> takeProfits, BigDecimal quantity,
        BigDecimal notional, BigDecimal monetaryRisk, BigDecimal riskReward,
        Instant expiresAt, String thesis, Set<UUID> opportunityIds,
         Set<UUID> observationIds, Set<UUID> aiAnalysisIds,
         Set<String> confirmationConditions, Set<String> invalidationConditions,
          Set<String> managementRules,
          Set<com.hope.trading.market_intelligence.domain.opportunity.MarketThesisReference> marketTheses,
          Instant createdAt, java.util.UUID tradingAccountId,
         java.util.UUID decisionActorId, Instant decisionAt,
         TradePlanOriginContextResponse originContext, BigDecimal entryPriceLimit,
         BigDecimal referencePrice
) {
    static TradePlanResponse from(TradePlan plan, TradePlanningContext context) {
        return from(plan, context, null);
    }

    static TradePlanResponse from(
            TradePlan plan, TradePlanningContext context,
            TradePlanOriginContext originContext) {
        ExecutionParameters execution = plan.execution();
        TradingRationale rationale = plan.rationale();
        return new TradePlanResponse(
                plan.id().value(), plan.version().value(),
                plan.previousVersion().map(TradePlanVersion::value).orElse(null),
                 plan.status().name(), plan.origin().name(), plan.authorId().orElse(null),
                 plan.planningContext().id(),
                plan.planningContext().version(), plan.planningContext().capturedAt(),
                 execution.instrument(), execution.instrumentProvider(), execution.instrumentProductType(),
                 execution.direction().name(),
                execution.entry().type().name(), execution.entry().price(),
                execution.stopLoss() == null ? null : execution.stopLoss().price(),
                execution.takeProfits().stream().map(TakeProfit::price).toList(),
                execution.positionSizing().quantity(), execution.positionSizing().notional(),
                execution.positionSizing().expectedMonetaryRisk(),
                execution.riskReward() == null ? null : execution.riskReward().ratio(), execution.expiration().expiresAt(),
                rationale.thesis(),
                rationale.opportunities().stream().map(item -> item.id().value())
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()),
                rationale.observations().stream().map(item -> item.observationId())
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()),
                rationale.aiAnalyses().stream().map(item -> item.analysisId())
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()),
                 rationale.confirmationConditions(), rationale.invalidationConditions(),
                  execution.managementRules(), rationale.marketTheses(), plan.createdAt(),
                  context.tradingAccountId(), plan.decisionActorId().orElse(null),
                   plan.decisionAt().orElse(null), TradePlanOriginContextResponse.from(originContext),
                   execution.entryPriceLimit(), execution.referencePrice());
    }
}
