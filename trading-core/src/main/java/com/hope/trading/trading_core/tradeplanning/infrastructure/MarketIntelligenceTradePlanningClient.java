package com.hope.trading.trading_core.tradeplanning.infrastructure;

import org.springframework.cloud.openfeign.FeignClient;
import com.hope.trading.trading_core.config.MarketIntelligenceFeignConfiguration;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;

@FeignClient(name = "market-intelligence", contextId = "analysisTradePlanningClient",
        configuration = MarketIntelligenceFeignConfiguration.class)
public interface MarketIntelligenceTradePlanningClient {
    @PostMapping("/internal/v1/intelligence/analyses/{analysisExecutionId}/trade-plans")
    Response generate(
            @PathVariable UUID analysisExecutionId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody Request request);

    @PostMapping("/internal/v1/intelligence/opportunities/{opportunityId}/trade-plans")
    Response generateFromOpportunity(
             @PathVariable UUID opportunityId,
             @RequestHeader("Idempotency-Key") String idempotencyKey,
             @RequestBody Request request);

    @GetMapping("/internal/v1/intelligence/opportunities/{opportunityId}/versions/{version}")
    OpportunityAuthorityResponse authority(@PathVariable UUID opportunityId, @PathVariable long version);

    @PostMapping("/internal/v1/intelligence/trade-plans/manual")
    PlanTransport createManual(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody ManualRequest request);

    @PostMapping("/internal/v1/trade-plans/{planId}/versions/{version}/decisions")
    PlanTransport decide(
            @PathVariable UUID planId,
            @PathVariable long version,
            @RequestBody DecisionRequest request);

    @GetMapping("/internal/v1/trade-plans/{planId}/versions/{version}")
    PlanTransport load(
             @PathVariable UUID planId,
             @PathVariable long version);

    default PlanTransport load(UUID planId, long version, UUID ignoredCompatibilityActor) {
        return load(planId, version);
    }

    record Request(UUID actorId, UUID accountId, long opportunityVersion, Context context) {
        public Request(UUID actorId, UUID accountId, Context context) {
            this(actorId, accountId, 1, context);
        }
    }
    record OpportunityAuthorityResponse(UUID opportunityId, long opportunityVersion, UUID accountId,
                                        UUID marketId, String instrument, String direction,
                                        UUID thesisId, long thesisVersion, String thesisState,
                                        UUID thesisMarketId, String thesisInstrument,
                                        Instant thesisValidFrom, Instant thesisValidUntil,
                                        Instant thesisSourceCutoff, Instant thesisEvaluatedAt) { }
    record ManualRequest(UUID actorId, UUID accountId, Context context,
                          String instrument, String direction, String entryType,
                          String instrumentProvider, String instrumentProductType,
                          BigDecimal entryPrice, BigDecimal referencePrice, BigDecimal stopLoss,
                         String stopRationale, java.util.List<TakeProfit> takeProfits,
                         BigDecimal quantity, BigDecimal notional, BigDecimal monetaryRisk,
                         Instant expiresAt, String expirationPolicy, String thesis,
                         java.util.Set<String> confirmationConditions,
                         java.util.Set<String> invalidationConditions,
                         java.util.Set<String> managementRules, BigDecimal entryPriceLimit) { }
    record TakeProfit(BigDecimal price, BigDecimal allocationPercent) { }
    record Context(UUID id, long version, Instant capturedAt, UUID ownerId,
                   UUID tradingAccountId, String accountCurrency,
                   RiskBudget riskBudget, Preferences preferences) { }
    record RiskBudget(BigDecimal amount, String currency, UUID sourceId,
                      long sourceVersion) { }
    record Preferences(UUID id, long version, String entryType, String stopStrategy,
                       BigDecimal stopDistancePercent, String targetStrategy,
                       BigDecimal targetRiskMultiple, String horizon, Duration validity) { }
    record Response(UUID tradePlanId, long tradePlanVersion, boolean reused) {
        public Response(UUID tradePlanId, long tradePlanVersion) {
            this(tradePlanId, tradePlanVersion, false);
        }
    }
    record DecisionRequest(UUID actorId, String decision) { }
    record PlanTransport(UUID id, long version, Long previousVersion, String status,
                         String origin, UUID authorId,
                         UUID planningContextId, long planningContextVersion,
                          Instant contextCapturedAt, String instrument, String direction,
                          String instrumentProvider, String instrumentProductType,
                          String entryType, BigDecimal entryPrice, BigDecimal stopLoss,
                         java.util.List<BigDecimal> takeProfits, BigDecimal quantity,
                         BigDecimal notional, BigDecimal monetaryRisk, BigDecimal riskReward,
                         Instant expiresAt, String thesis, java.util.Set<UUID> opportunityIds,
                         java.util.Set<UUID> observationIds, java.util.Set<UUID> aiAnalysisIds,
                          java.util.Set<String> confirmationConditions,
                           java.util.Set<String> invalidationConditions,
                           java.util.Set<String> managementRules, Instant createdAt, UUID tradingAccountId,
                           OriginContextTransport originContext, BigDecimal entryPriceLimit,
                           BigDecimal referencePrice) {
        public PlanTransport(UUID id, long version, Long previousVersion, String status,
                             String origin, UUID authorId, UUID planningContextId,
                             long planningContextVersion, Instant contextCapturedAt,
                             String instrument, String direction, String entryType,
                             BigDecimal entryPrice, BigDecimal stopLoss,
                             java.util.List<BigDecimal> takeProfits, BigDecimal quantity,
                             BigDecimal notional, BigDecimal monetaryRisk, BigDecimal riskReward,
                             Instant expiresAt, String thesis, java.util.Set<UUID> opportunityIds,
                             java.util.Set<UUID> observationIds, java.util.Set<UUID> aiAnalysisIds,
                             java.util.Set<String> confirmationConditions,
                             java.util.Set<String> invalidationConditions,
                             java.util.Set<String> managementRules, Instant createdAt,
                             UUID tradingAccountId) {
            this(id, version, previousVersion, status, origin, authorId, planningContextId,
                    planningContextVersion, contextCapturedAt, instrument, direction, entryType,
                    null, null, entryPrice, stopLoss, takeProfits, quantity, notional,
                    monetaryRisk, riskReward, expiresAt, thesis, opportunityIds, observationIds,
                    aiAnalysisIds, confirmationConditions, invalidationConditions, managementRules,
                    createdAt, tradingAccountId, null, null, null);
        }
    }

    record OriginContextTransport(
            String originType,
            UUID accountId,
            UUID opportunityId,
            Long opportunityVersion,
            UUID marketId,
            UUID sourceScanId,
            String currentOpportunityStatus,
            Instant currentValidFrom,
            Instant currentValidUntil,
            boolean returnAvailable,
            String unavailableReason
    ) { }
}
