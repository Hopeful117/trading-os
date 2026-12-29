package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** The prices the trader has in mind before a plan exists. Only a limit order has an entry price. */
public record TradeIdea(UUID marketId, TradeDirection direction, EntryType entryType, BigDecimal entryPrice,
                        BigDecimal stopLoss, List<BigDecimal> targets) {
    private static final int MAX_TARGETS = 5;

    public TradeIdea {
        targets = List.copyOf(targets);
        if (entryType != EntryType.MARKET && entryType != EntryType.LIMIT) {
            throw new IllegalArgumentException("The entry type must be MARKET or LIMIT");
        }
        if (targets.isEmpty() || targets.size() > MAX_TARGETS) {
            throw new IllegalArgumentException("Between 1 and " + MAX_TARGETS + " targets are required");
        }
        if (stopLoss.signum() <= 0 || (entryPrice != null && entryPrice.signum() <= 0)
                || targets.stream().anyMatch(target -> target.signum() <= 0)) {
            throw new IllegalArgumentException("Prices must be positive");
        }
        if (entryType == EntryType.LIMIT && entryPrice == null) {
            throw new MarketReadingException("ENTRY_PRICE_REQUIRED", "A limit order needs an entry price", 422);
        }
        if (entryType == EntryType.MARKET && entryPrice != null) {
            throw new MarketReadingException(
                    "MARKET_ENTRY_PRICE_FORBIDDEN", "A market order has no entry price", 422);
        }
    }
}
