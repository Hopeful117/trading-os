package com.hope.trading.trading_core.dashboard.model;

import com.hope.trading.trading_core.helper.TradeType;
import com.hope.trading.trading_core.model.Trade;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A closed trade of an account. The result excludes fees. */
public record ClosedTradeView(UUID tradeId, String symbol, TradeType side, BigDecimal quantity,
                              BigDecimal entryPrice, BigDecimal exitPrice, BigDecimal grossPnl,
                              String currency, Instant openedAt, Instant closedAt) {
    public static ClosedTradeView from(Trade trade, String currency) {
        return new ClosedTradeView(trade.getTradeId(), trade.getSymbol(), trade.getType(), trade.getQuantity(),
                trade.getEntryPrice(), trade.getExitPrice(), trade.getPnl(), currency, trade.getOpenedAt(),
                trade.getClosedAt());
    }
}
