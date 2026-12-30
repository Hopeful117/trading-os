package com.hope.trading.trading_core.risk.infrastructure.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.trading_core.shared.domain.model.EntryIntent;
import com.hope.trading.trading_core.risk.application.RiskEvaluationException;
import com.hope.trading.trading_core.risk.application.port.TradePlanRiskPort;
import feign.FeignException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import com.hope.trading.trading_core.config.MarketIntelligenceFeignConfiguration;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "market-intelligence", contextId = "tradePlanRiskClient",
        configuration = MarketIntelligenceFeignConfiguration.class)
interface MarketIntelligenceRiskFeignClient {
    @GetMapping("/internal/v1/trade-plans/{id}/versions/{version}/risk-validation-snapshot")
    TradePlanTransport get(@PathVariable UUID id, @PathVariable long version);

    @GetMapping("/internal/v1/trade-plans/{id}/versions/{version}/risk-preflight-snapshot")
    TradePlanTransport getPreflight(@PathVariable UUID id, @PathVariable long version);

    @PostMapping("/internal/v1/trade-plans/{id}/versions/{version}/execution-readiness")
    TradePlanTransport prepareForExecution(@PathVariable UUID id, @PathVariable long version,
                                            @RequestBody ExecutionReadinessRequest body);

    @GetMapping("/internal/v1/trade-plans/{id}/versions/{version}/execution-snapshot")
    TradePlanTransport getReady(@PathVariable UUID id, @PathVariable long version);

    @PostMapping("/internal/v1/trade-plans/{id}/versions/{version}/risk-validation-acknowledgments")
    Object acknowledge(@PathVariable UUID id, @PathVariable long version, @RequestBody Acknowledgment body);
}

record Acknowledgment(UUID evaluationId, String decision, Instant evaluatedAt) { }
record ExecutionReadinessRequest(UUID evaluationId) { }
    record TradePlanTransport(UUID tradePlanId, long tradePlanVersion, String status, String origin, Instant createdAt,
                           Context context, Execution execution, Rationale rationale) {
    record Context(UUID id, long version, Instant capturedAt, UUID ownerId, UUID tradingAccountId,
                   String accountCurrency, UUID riskBudgetSourceId, long riskBudgetSourceVersion,
                   UUID planningPreferencesId, long planningPreferencesVersion) { }
    record Execution(String instrument, String instrumentProvider, String instrumentProductType,
                     String direction, Entry entry, StopLoss stopLoss,
                     List<TakeProfit> takeProfits, PositionSizing positionSizing,
                     BigDecimal riskRewardRatio, Object expiration, Set<String> managementRules,
                     BigDecimal referencePrice, BigDecimal entryPriceLimit) {
        public Execution(String instrument, String direction, Entry entry, StopLoss stopLoss,
                         List<TakeProfit> takeProfits, PositionSizing positionSizing,
                         BigDecimal riskRewardRatio, Object expiration, Set<String> managementRules) {
            this(instrument, null, null, direction, entry, stopLoss, takeProfits, positionSizing,
                    riskRewardRatio, expiration, managementRules, null, null);
        }
    }
    record Entry(String type, BigDecimal price, Set<String> conditions) { }
    record StopLoss(BigDecimal price, String rationale) { }
    record TakeProfit(BigDecimal price, BigDecimal allocationPercent) { }
    record PositionSizing(BigDecimal quantity, BigDecimal notional,
                          BigDecimal expectedMonetaryRisk, String currency) { }
    record Rationale(List<Opportunity> opportunities) { }
    record Opportunity(UUID id, long version, UUID strategyMatchId, UUID strategyId,
                       Integer strategyVersion, UUID accountId, UUID sourceScanId,
                       UUID sourceScanMarketId, UUID analysisExecutionId, UUID marketId) { }
}

@Component
public final class MarketIntelligenceRiskClient implements TradePlanRiskPort {
    private final MarketIntelligenceRiskFeignClient client;
    private final ObjectMapper mapper;

    public MarketIntelligenceRiskClient(MarketIntelligenceRiskFeignClient client, ObjectMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    @Override
    public Snapshot load(UUID tradePlanId, long version) {
        return loadTransport(() -> client.get(tradePlanId, version));
    }

    @Override
    public Snapshot loadPreflight(UUID tradePlanId, long version) {
        return loadTransport(() -> client.getPreflight(tradePlanId, version));
    }

    private Snapshot loadTransport(java.util.function.Supplier<TradePlanTransport> loader) {
        TradePlanTransport value;
        try {
            value = loader.get();
        } catch (FeignException failure) {
            if (failure.status() == 404 || failure.status() == 409 || failure.status() == 422) {
                throw new RiskEvaluationException("TRADE_PLAN_COMMAND_REJECTED",
                        "Market Intelligence rejected the exact Trade Plan version", failure.status());
            }
            throw failure;
        }
        try {
            EntryIntent entryIntent = toEntryIntent(value.execution());
            return new Snapshot(value.tradePlanId(), value.tradePlanVersion(), value.status(), value.origin(), value.createdAt(),
                     value.context().id(), value.context().version(), value.context().capturedAt(),
                     value.context().ownerId(), value.context().tradingAccountId(), value.context().accountCurrency(),
                     value.context().riskBudgetSourceId(), value.context().riskBudgetSourceVersion(),
                     value.context().planningPreferencesId(), value.context().planningPreferencesVersion(),
                    value.execution().instrument(), value.execution().instrumentProvider(),
                    parseProductType(value.execution().instrumentProductType()), value.execution().direction(), entryIntent,
                     value.execution().stopLoss() == null ? null : value.execution().stopLoss().price(), firstTakeProfit(value),
                     value.execution().positionSizing().quantity(),
                    value.execution().positionSizing().notional(),
                    value.execution().positionSizing().expectedMonetaryRisk(),
                    value.execution().riskRewardRatio(), value.execution().positionSizing().currency(), mapper.writeValueAsString(value),
                    provenance(value));
        } catch (Exception failure) {
            throw new IllegalStateException("Trade Plan snapshot cannot be preserved", failure);
        }
    }

    @Override
    public Snapshot prepareForExecution(UUID tradePlanId, long acceptedVersion, UUID evaluationId) {
        return loadTransport(() -> client.prepareForExecution(tradePlanId, acceptedVersion,
                new ExecutionReadinessRequest(evaluationId)));
    }

    @Override
    public Snapshot loadReady(UUID tradePlanId, long version) {
        return loadTransport(client.getReady(tradePlanId, version));
    }

    @Override
    public void acknowledge(UUID tradePlanId, long version, UUID evaluationId,
                            String decision, Instant evaluatedAt) {
        client.acknowledge(tradePlanId, version, new Acknowledgment(evaluationId, decision, evaluatedAt));
    }

    private Snapshot loadTransport(TradePlanTransport value) {
        try {
            EntryIntent entryIntent = toEntryIntent(value.execution());
            return new Snapshot(value.tradePlanId(), value.tradePlanVersion(), value.status(), value.origin(), value.createdAt(),
                    value.context().id(), value.context().version(), value.context().capturedAt(),
                    value.context().ownerId(), value.context().tradingAccountId(), value.context().accountCurrency(),
                    value.context().riskBudgetSourceId(), value.context().riskBudgetSourceVersion(),
                    value.context().planningPreferencesId(), value.context().planningPreferencesVersion(),
                    value.execution().instrument(), value.execution().instrumentProvider(),
                    parseProductType(value.execution().instrumentProductType()), value.execution().direction(), entryIntent,
                     value.execution().stopLoss() == null ? null : value.execution().stopLoss().price(), firstTakeProfit(value),
                    value.execution().positionSizing().quantity(),
                    value.execution().positionSizing().notional(), value.execution().positionSizing().expectedMonetaryRisk(),
                    value.execution().riskRewardRatio(), value.execution().positionSizing().currency(), mapper.writeValueAsString(value),
                    provenance(value));
        } catch (Exception failure) {
            throw new IllegalStateException("Trade Plan snapshot cannot be preserved", failure);
        }
    }

    private static EntryIntent toEntryIntent(TradePlanTransport.Execution execution) {
        TradePlanTransport.Entry entry = execution.entry();
        EntryIntent.OrderType orderType = switch (entry.type()) {
            case "MARKET" -> EntryIntent.OrderType.MARKET;
            case "LIMIT" -> EntryIntent.OrderType.LIMIT;
            case "STOP" -> EntryIntent.OrderType.STOP;
            default -> throw new IllegalArgumentException("Unknown entry type: " + entry.type());
        };
        return new EntryIntent(orderType, entry.price(), execution.referencePrice(),
                execution.entryPriceLimit());
    }

    private static com.hope.trading.trading_core.shared.domain.model.InstrumentProductType parseProductType(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return com.hope.trading.trading_core.shared.domain.model.InstrumentProductType.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("Unknown instrument product type", invalid);
        }
    }

    private BigDecimal firstTakeProfit(TradePlanTransport value) {
        if (value.execution().takeProfits() == null || value.execution().takeProfits().isEmpty()) {
            return null;
        }
        return value.execution().takeProfits().get(0).price();
    }

    private static List<com.hope.trading.trading_core.shared.domain.model.TradePlanProvenance> provenance(
            TradePlanTransport value) {
        if (value.rationale() == null || value.rationale().opportunities() == null) return List.of();
                return value.rationale().opportunities().stream()
                        .map(item -> new com.hope.trading.trading_core.shared.domain.model.TradePlanProvenance(
                        item.id(), item.version(), item.strategyMatchId(), item.strategyId(), item.strategyVersion(),
                        item.accountId(), item.sourceScanId(), item.sourceScanMarketId(),
                        item.analysisExecutionId(), item.marketId()))
                .toList();
    }
}
