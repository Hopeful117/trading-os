package com.hope.trading.market_intelligence.domain.tradeplan;

import java.util.*;
import java.math.BigDecimal;

public record ExecutionParameters(
        String instrument, TradeDirection direction, EntryStrategy entry,
        StopLoss stopLoss, List<TakeProfit> takeProfits, PositionSizing positionSizing,
        RiskReward riskReward, PlanExpiration expiration, Set<String> managementRules,
        String instrumentProvider, String instrumentProductType, BigDecimal referencePrice,
        BigDecimal entryPriceLimit
) {
    public ExecutionParameters(String instrument, TradeDirection direction, EntryStrategy entry,
                               StopLoss stopLoss, List<TakeProfit> takeProfits, PositionSizing positionSizing,
                               RiskReward riskReward, PlanExpiration expiration, Set<String> managementRules) {
        this(instrument, direction, entry, stopLoss, takeProfits, positionSizing, riskReward,
                expiration, managementRules, null, null, null, null);
    }
    public ExecutionParameters(String instrument, TradeDirection direction, EntryStrategy entry,
                               StopLoss stopLoss, List<TakeProfit> takeProfits, PositionSizing positionSizing,
                               RiskReward riskReward, PlanExpiration expiration, Set<String> managementRules,
                               String instrumentProvider, String instrumentProductType) {
        this(instrument, direction, entry, stopLoss, takeProfits, positionSizing, riskReward,
                expiration, managementRules, instrumentProvider, instrumentProductType, null, null);
    }
    public ExecutionParameters(String instrument, TradeDirection direction, EntryStrategy entry,
                               StopLoss stopLoss, List<TakeProfit> takeProfits, PositionSizing positionSizing,
                               RiskReward riskReward, PlanExpiration expiration, Set<String> managementRules,
                               String instrumentProvider, String instrumentProductType, BigDecimal referencePrice) {
        this(instrument, direction, entry, stopLoss, takeProfits, positionSizing, riskReward,
                expiration, managementRules, instrumentProvider, instrumentProductType, referencePrice, null);
    }
    public ExecutionParameters {
        instrument = Objects.requireNonNull(instrument).trim();
        if (instrument.isEmpty()) throw new IllegalArgumentException("instrument is required");
        Objects.requireNonNull(direction); Objects.requireNonNull(entry);
        Objects.requireNonNull(positionSizing); Objects.requireNonNull(expiration);
        takeProfits = List.copyOf(takeProfits == null ? List.of() : takeProfits);
        managementRules = Set.copyOf(managementRules);
        validateCoherence(direction, entry, stopLoss, takeProfits);
        validateEntryPriceLimit(direction, entry, takeProfits, referencePrice, entryPriceLimit);
    }

    /** The last acceptable price of an entry at market (ADR-116): never better than the reference price. */
    private static void validateEntryPriceLimit(
            TradeDirection direction, EntryStrategy entry, List<TakeProfit> takeProfits,
            BigDecimal referencePrice, BigDecimal limit) {
        if (limit == null) return;
        int gain = direction == TradeDirection.LONG ? 1 : -1;
        boolean coherent = entry.type() == EntryType.MARKET && limit.signum() > 0 && referencePrice != null
                && limit.compareTo(referencePrice) * gain >= 0
                && takeProfits.stream().allMatch(target -> target.price().compareTo(limit) * gain > 0);
        if (!coherent) throw new IllegalArgumentException("Contradictory entry price limit");
    }

    private static void validateCoherence(
            TradeDirection direction, EntryStrategy entry, StopLoss stopLoss,
            List<TakeProfit> takeProfits) {
        if (stopLoss == null) return;
        var entryPrice = entry.price();
        if (entryPrice == null) return;
        for (TakeProfit target : takeProfits) {
            boolean coherent = direction == TradeDirection.LONG
                    ? stopLoss.price().compareTo(entryPrice) < 0
                        && target.price().compareTo(entryPrice) > 0
                    : stopLoss.price().compareTo(entryPrice) > 0
                        && target.price().compareTo(entryPrice) < 0;
            if (!coherent) throw new IllegalArgumentException("Contradictory execution prices");
        }
    }
}
