package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One idea as it was checked (Story 0297). It never changes. Its result is written once, after it ends. Without a
 * spread, there was no live price at the check.
 */
public record CheckedIdea(UUID ideaId, UUID ownerId, Origin origin, UUID marketId, String provider, String symbol,
                          Instant checkedAt, Instant endsAt, TradeDirection direction, EntryType entryType,
                          BigDecimal entryPrice, BigDecimal stopLoss, List<BigDecimal> targets, BigDecimal spread,
                          BigDecimal usualSpreadAhead, Result result) {
    /** Who had the idea. */
    public enum Origin { TRADER, CLAUDE }

    public enum Outcome { STOP, FIRST_TARGET, CLOSED_AFTER_TIME, ENTRY_NOT_REACHED, NOT_MEASURABLE }

    public enum Reason { NO_LIVE_PRICE, MISSING_CANDLES, CANDLES_UNAVAILABLE }

    /** In R: 1 is the amount risked. Only an idea with an entry and an end has a value. */
    public record Result(Outcome outcome, Reason reason, BigDecimal r, Instant enteredAt, Instant closedAt) {
        static Result notMeasurable(Reason reason) {
            return new Result(Outcome.NOT_MEASURABLE, reason, null, null, null);
        }
    }

    public CheckedIdea {
        targets = List.copyOf(targets);
    }
}
