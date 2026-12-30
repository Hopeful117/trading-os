package com.hope.trading.market_intelligence.application.tradeplan;

import com.hope.trading.market_intelligence.domain.tradeplan.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

public record ManualTradePlanningRequest(
        UUID planningContextId,
        long contextVersion,
        UUID actorId,
        UUID tradingAccountId,
        String instrument,
        TradeDirection direction,
        EntryStrategy entry,
        StopLoss stopLoss,
        List<TakeProfit> takeProfits,
        PositionSizing positionSizing,
        BigDecimal referencePrice,
        Instant expiresAt,
        String expirationPolicy,
        String thesis,
        Set<String> confirmationConditions,
        Set<String> invalidationConditions,
        Set<String> managementRules,
        String instrumentProvider,
        String instrumentProductType,
        BigDecimal entryPriceLimit
) {
    public ManualTradePlanningRequest(
            UUID planningContextId, long contextVersion, UUID actorId, UUID tradingAccountId,
            String instrument, TradeDirection direction, EntryStrategy entry, StopLoss stopLoss,
            List<TakeProfit> takeProfits, PositionSizing positionSizing, BigDecimal referencePrice,
            Instant expiresAt, String expirationPolicy, String thesis, Set<String> confirmationConditions,
            Set<String> invalidationConditions, Set<String> managementRules,
            String instrumentProvider, String instrumentProductType) {
        this(planningContextId, contextVersion, actorId, tradingAccountId, instrument, direction, entry,
                stopLoss, takeProfits, positionSizing, referencePrice, expiresAt, expirationPolicy, thesis,
                confirmationConditions, invalidationConditions, managementRules, instrumentProvider,
                instrumentProductType, null);
    }

    public ManualTradePlanningRequest(
            UUID planningContextId, long contextVersion, UUID actorId, UUID tradingAccountId,
            String instrument, TradeDirection direction, EntryStrategy entry, StopLoss stopLoss,
            List<TakeProfit> takeProfits, PositionSizing positionSizing, BigDecimal referencePrice,
            Instant expiresAt, String expirationPolicy, String thesis, Set<String> confirmationConditions,
            Set<String> invalidationConditions, Set<String> managementRules) {
        this(planningContextId, contextVersion, actorId, tradingAccountId, instrument, direction, entry,
                stopLoss, takeProfits, positionSizing, referencePrice, expiresAt, expirationPolicy, thesis,
                confirmationConditions, invalidationConditions, managementRules, null, null, null);
    }
    public ManualTradePlanningRequest {
        Objects.requireNonNull(planningContextId);
        if (contextVersion < 1) throw new IllegalArgumentException("Context version starts at 1");
        Objects.requireNonNull(actorId);
        Objects.requireNonNull(tradingAccountId);
        instrument = Objects.requireNonNull(instrument).trim();
        if (instrument.isEmpty()) throw new IllegalArgumentException("instrument is required");
        Objects.requireNonNull(direction);
        Objects.requireNonNull(entry);
        takeProfits = List.copyOf(takeProfits == null ? List.of() : takeProfits);
        Objects.requireNonNull(positionSizing);
        if (Objects.requireNonNull(referencePrice).signum() <= 0) {
            throw new IllegalArgumentException("referencePrice must be positive");
        }
        Objects.requireNonNull(expiresAt);
        expirationPolicy = required(expirationPolicy, "expirationPolicy");
        thesis = required(thesis, "thesis");
        confirmationConditions = Set.copyOf(confirmationConditions);
        invalidationConditions = Set.copyOf(invalidationConditions);
        managementRules = Set.copyOf(managementRules == null ? Set.of() : managementRules);
        instrumentProvider = instrumentProvider == null ? null : instrumentProvider.trim();
        instrumentProductType = instrumentProductType == null ? null : instrumentProductType.trim();
        if (confirmationConditions.isEmpty() || invalidationConditions.isEmpty()) {
            throw new IllegalArgumentException("Confirmation and invalidation rules are required");
        }
    }

    private static String required(String value, String field) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty()) throw new IllegalArgumentException(field + " is required");
        return normalized;
    }
}
