package com.hope.trading.trading_core.tradereview;

import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.tradereview.IdeaClient.Idea;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What the closed trades of one account really gave, next to the ideas behind them (Story 0313). It is a reading: it
 * never enters a risk decision and is no evidence for a strategy. A missing fact is absent, never zero.
 *
 * @param ideasRead false when Market Intelligence did not answer: the ideas are then absent, but not unknown for ever
 * @param ideasWithoutTrade the ideas of the trader on every account, because an idea has no account
 */
public record TradeReview(Instant from, Instant until, String currency, ExecutionMode executionMode, Totals totals,
                          List<ReviewedTrade> trades, boolean ideasRead, List<IdeaWithoutTrade> ideasWithoutTrade) {

    /** The totals only cover the trades that have the value. Without enough trades, the average is absent. */
    public record Totals(int trades, int withNetResult, BigDecimal netResult, int withResultInR, BigDecimal resultInR,
                         BigDecimal averageInR, int tradesForAnAverage) { }

    public enum CostsProblem {
        /** The broker did not give every deal of the position, often because it is too old. */
        DEALS_MISSING,
        /** The market is not in the currency of the account, and the broker can take a conversion fee. */
        CONVERSION_FEE_UNKNOWN
    }

    public enum RiskProblem {
        /** No plan of Trading OS is attached to the trade. */
        NO_PLAN,
        /** Several orders opened the same position, so one planned risk does not cover it. */
        SEVERAL_ORDERS,
        PLANNED_RISK_MISSING
    }

    /** The fee is a positive cost. The swap is negative when it costs money. */
    public record ReviewedTrade(UUID tradeId, String symbol, String direction, BigDecimal quantity, Instant openedAt,
                                Instant closedAt, BigDecimal entryPrice, BigDecimal exitPrice, BigDecimal grossResult,
                                BigDecimal fee, BigDecimal swap, BigDecimal netResult, CostsProblem costsProblem,
                                UUID planId, Long planVersion, BigDecimal plannedRisk, BigDecimal resultInR,
                                RiskProblem riskProblem, UUID ideaId, Idea idea, Difference difference) { }

    /** In R, from the result of the idea to the one of the trade. The three parts add up to it exactly. */
    public record Difference(BigDecimal total, BigDecimal entryPrice, BigDecimal costs, BigDecimal rest) { }

    public enum Fate { NO_PLAN, PLAN_WITHOUT_ORDER, ORDER_WITHOUT_TRADE }

    public record IdeaWithoutTrade(Idea idea, Fate fate, UUID planId, Long planVersion) { }
}
