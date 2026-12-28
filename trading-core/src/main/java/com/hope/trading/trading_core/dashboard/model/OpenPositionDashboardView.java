package com.hope.trading.trading_core.dashboard.model;

import com.hope.trading.trading_core.helper.TradeType;

import com.hope.trading.trading_core.shared.domain.model.ContractResolutionIssue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record OpenPositionDashboardView(
        String positionId,
        UUID accountId,
        UUID marketId,
        String symbol,
        TradeType side,
        BigDecimal quantity,
        BigDecimal entryPrice,
        BigDecimal currentPrice,
        BigDecimal stopLoss,
        BigDecimal takeProfit,
        BigDecimal unrealizedPnl,
        BigDecimal unrealizedPnlPercentage,
        BigDecimal brokerUnrealizedPnl,
        BigDecimal riskAmount,
        BigDecimal riskPercentage,
        BigDecimal exposure,
        PositionProtectionStatus protectionStatus,
        boolean marketTradable,
        Instant openedAt,
        Instant priceOccurredAt,
        Instant calculatedAt,
        PositionSource source,
        PositionValuationStatus valuationStatus,
        String quoteAsset,
        /* Broker holding the position when it is identified, otherwise null. */
        String provider,
        /* When the broker reported the position, for positions read from a stored snapshot. */
        Instant observedAt,
        /* Why the financial contract is not established, or null. Risk is refused while it is set. */
        ContractResolutionIssue contractIssue
) {
    public OpenPositionDashboardView withContractIssue(ContractResolutionIssue issue) {
        return new OpenPositionDashboardView(positionId, accountId, marketId, symbol, side, quantity, entryPrice,
                currentPrice, stopLoss, takeProfit, unrealizedPnl, unrealizedPnlPercentage, brokerUnrealizedPnl,
                riskAmount, riskPercentage, exposure, protectionStatus, marketTradable, openedAt, priceOccurredAt,
                calculatedAt, source, valuationStatus, quoteAsset, provider, observedAt, issue);
    }

    public OpenPositionDashboardView(
            String positionId, UUID accountId, UUID marketId, String symbol, TradeType side,
            BigDecimal quantity, BigDecimal entryPrice, BigDecimal currentPrice, BigDecimal stopLoss,
            BigDecimal takeProfit, BigDecimal unrealizedPnl, BigDecimal unrealizedPnlPercentage,
            BigDecimal brokerUnrealizedPnl, BigDecimal riskAmount, BigDecimal riskPercentage,
            BigDecimal exposure, PositionProtectionStatus protectionStatus, boolean marketTradable,
            Instant openedAt, Instant priceOccurredAt, Instant calculatedAt, PositionSource source,
            PositionValuationStatus valuationStatus, String quoteAsset
    ) {
        this(positionId, accountId, marketId, symbol, side, quantity, entryPrice, currentPrice, stopLoss,
                takeProfit, unrealizedPnl, unrealizedPnlPercentage, brokerUnrealizedPnl, riskAmount,
                riskPercentage, exposure, protectionStatus, marketTradable, openedAt, priceOccurredAt,
                calculatedAt, source, valuationStatus, quoteAsset, null, null, null);
    }
}
