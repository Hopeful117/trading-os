package com.hope.trading.trading_core.ideaoverlap;

import com.hope.trading.trading_core.dashboard.model.OpenPositionDashboardView;
import com.hope.trading.trading_core.helper.TradeType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What an idea adds to the open positions of an account (Story 0282). It informs only, and nothing stores it. */
public record IdeaOverlap(
        Instant positionsObservedAt,
        Idea idea,
        BigDecimal linkedFrom,
        List<PositionOverlap> positions,
        List<AssetFlow> assets
) {
    public enum Direction {
        LONG, SHORT;

        /** Null when a position has no quantity: its direction is not proven. */
        public static Direction of(OpenPositionDashboardView position) {
            if (position.side() == null || position.quantity() == null || position.quantity().signum() == 0) return null;
            return position.side() == TradeType.BUY ? LONG : SHORT;
        }
    }

    public record Idea(UUID marketId, String symbol, Direction direction) { }

    public enum Result {
        SAME_MARKET_SAME_DIRECTION,
        /** The idea would reduce or offset the position. */
        SAME_MARKET_OPPOSITE_DIRECTION,
        /** Linked markets: both gain on the same move. */
        SAME_WAY,
        /** Linked markets: one gains when the other loses. */
        OPPOSITE_WAY,
        NO_STRONG_LINK,
        UNKNOWN
    }

    /**
     * The link goes from −1, opposite moves, to 1, moves together, whatever the directions. An unknown result has a
     * reason, and problemMarket names the market that could not be read, when there is one.
     */
    public record PositionOverlap(String positionId, UUID marketId, String symbol, Direction direction,
                                  Instant openedAt, Result result, BigDecimal link, Integer linkDays,
                                  String reason, String problemMarket) { }

    public enum AssetKind { CURRENCY, METAL, OTHER }

    /** What the idea does with this asset is null when the idea does not touch it. */
    public record AssetFlow(String asset, AssetKind kind, Flow idea, int positionsBuying, int positionsSelling) { }

    public enum Flow { BUYS, SELLS }
}
