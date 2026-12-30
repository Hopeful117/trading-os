package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Origin;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Outcome;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Reason;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One kept idea and what happened next, for the review of the trades (Story 0313). Without a result, it is waiting. */
public record IdeaRecord(UUID ideaId, Origin origin, UUID marketId, String symbol, TradeDirection direction,
                         Instant checkedAt, Instant endsAt, BigDecimal entryPrice, BigDecimal stopLoss,
                         BigDecimal firstTarget, boolean revised, Outcome outcome, Reason reason, BigDecimal r) {
    static IdeaRecord of(CheckedIdea idea, boolean revised) {
        CheckedIdea.Result result = idea.result();
        return new IdeaRecord(idea.ideaId(), idea.origin(), idea.marketId(), idea.symbol(), idea.direction(),
                idea.checkedAt(), idea.endsAt(), idea.entryPrice(), idea.stopLoss(), idea.targets().getFirst(), revised,
                result == null ? null : result.outcome(), result == null ? null : result.reason(),
                result == null ? null : result.r());
    }
}
