package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Result;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The ideas of Market Intelligence, the newest first, with what happened next (Story 0302). */
public record ProposedIdeas(Instant readAt, List<Rule> rules, CheckedIdeas.Rules measuredWith) {
    /** Only the human engineer can change this, never a result. */
    public enum Proof { NOT_PROVEN }

    /** Why the last look at a market gave an idea or not. */
    public enum Answer {
        IDEA, NO_SIGNAL, IDEA_STILL_OPEN, DAILY_PAUSE, WEEK_ENDS_SOON, OLD_CANDLES, MISSING_CANDLES, NOT_ENOUGH_CANDLES,
        NO_LIVE_PRICE, UNKNOWN_MARKET, UNAVAILABLE, NOT_LOOKED_YET, NOT_WATCHED
    }

    /** pastTest is about old prices, and real about the ideas given live. */
    public record Rule(String name, Proof proof, BigDecimal stopInAtr, BigDecimal targetInR, IdeaRule.PastTest pastTest,
                       CheckedIdeas.Summary real, List<Look> lastLooks, List<Idea> open, List<Idea> finished,
                       int olderIdeasLeftOut) { }

    public record Look(String symbol, UUID marketId, Instant lookedAt, Answer answer, Next next) { }

    /**
     * Announced before it happens (Story 0307): an idea only exists if the candle of one hour that ends at
     * candleClosesAt closes above buyAbove or below sellBelow.
     */
    public record Next(Instant candleClosesAt, BigDecimal buyAbove, BigDecimal sellBelow) { }

    /** Market order at the price of proposedAt. Prices have moved since then. */
    public record Idea(UUID ideaId, UUID marketId, String symbol, Instant proposedAt, Instant endsAt,
                       TradeDirection direction, BigDecimal entryPrice, BigDecimal stopLoss, BigDecimal target,
                       BigDecimal spread, Map<String, BigDecimal> facts, Map<String, BigDecimal> context, Result result) { }
}
