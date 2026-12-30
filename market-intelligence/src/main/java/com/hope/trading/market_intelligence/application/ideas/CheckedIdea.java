package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One idea as it was checked (Story 0297). It never changes. Its result is written once, after it ends. Without a
 * spread, there was no live price at the check. An idea of Market Intelligence has a proposal and no owner (Story 0298).
 */
public record CheckedIdea(UUID ideaId, UUID ownerId, Origin origin, UUID marketId, String provider, String symbol,
                          Instant checkedAt, Instant endsAt, TradeDirection direction, EntryType entryType,
                          BigDecimal entryPrice, BigDecimal stopLoss, List<BigDecimal> targets, BigDecimal spread,
                          BigDecimal usualSpreadAhead, Result result, Proposal proposal) {
    /** Who had the idea. */
    public enum Origin { TRADER, CLAUDE, MARKET_INTELLIGENCE }

    public enum Outcome { STOP, FIRST_TARGET, CLOSED_AFTER_TIME, ENTRY_NOT_REACHED, NOT_MEASURABLE }

    public enum Reason { NO_LIVE_PRICE, MISSING_CANDLES, CANDLES_UNAVAILABLE }

    /** In R: 1 is the amount risked. Only an idea with an entry and an end has a value. */
    public record Result(Outcome outcome, Reason reason, BigDecimal r, Instant enteredAt, Instant closedAt) {
        static Result notMeasurable(Reason reason) {
            return new Result(Outcome.NOT_MEASURABLE, reason, null, null, null);
        }
    }

    /** The rule that gave the idea, the end of the last candle it used, and the numbers it saw. */
    public record Proposal(String rule, Instant decidedAt, Map<String, BigDecimal> facts) { }

    public CheckedIdea {
        targets = List.copyOf(targets);
        if ((origin == Origin.MARKET_INTELLIGENCE) != (proposal != null) || (ownerId == null) != (proposal != null)) {
            throw new IllegalArgumentException("Only an idea of Market Intelligence has a proposal and no owner");
        }
    }
}
