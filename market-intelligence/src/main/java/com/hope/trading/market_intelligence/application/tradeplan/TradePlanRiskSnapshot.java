package com.hope.trading.market_intelligence.application.tradeplan;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public record TradePlanRiskSnapshot(
        UUID tradePlanId, long tradePlanVersion, String status, String origin, Instant createdAt,
        Context context, Execution execution, Rationale rationale
) {
    public record Context(
            UUID id, long version, Instant capturedAt, UUID ownerId, UUID tradingAccountId,
            String accountCurrency, UUID riskBudgetSourceId, long riskBudgetSourceVersion,
            UUID planningPreferencesId, long planningPreferencesVersion
    ) { }

    public record Execution(
            String instrument, String instrumentProvider, String instrumentProductType,
            String direction, Entry entry, StopLoss stopLoss,
             List<TakeProfit> takeProfits, PositionSizing positionSizing,
             BigDecimal riskRewardRatio, Expiration expiration, Set<String> managementRules,
             BigDecimal referencePrice, BigDecimal entryPriceLimit
    ) { }

    public record Entry(String type, BigDecimal price, Set<String> conditions) { }

    public record StopLoss(BigDecimal price, String rationale) { }

    public record TakeProfit(BigDecimal price, BigDecimal allocationPercent) { }

    public record PositionSizing(
            BigDecimal quantity, BigDecimal notional, BigDecimal expectedMonetaryRisk,
            String currency
    ) { }

    public record Expiration(Instant expiresAt, String policy) { }

    public record Rationale(
            Set<Opportunity> opportunities, Set<UUID> observationIds,
            Set<UUID> aiAnalysisIds, String thesis, Set<String> confirmationConditions,
            Set<String> invalidationConditions,
            Set<com.hope.trading.market_intelligence.domain.opportunity.MarketThesisReference> marketTheses
    ) { }

    public record Opportunity(UUID id, long version, UUID strategyMatchId,
                              UUID strategyId, Integer strategyVersion, UUID accountId,
                              UUID sourceScanId, UUID sourceScanMarketId,
                              UUID analysisExecutionId, UUID marketId) { }
}
