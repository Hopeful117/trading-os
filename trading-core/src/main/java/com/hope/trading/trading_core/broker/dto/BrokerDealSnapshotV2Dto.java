package com.hope.trading.trading_core.broker.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record BrokerDealSnapshotV2Dto(String providerTradeReference, String providerPositionReference,
                                      String instrument, String settlementAsset, String side,
                                      BigDecimal quantity, BigDecimal price,
                                      BigDecimal fee, BigDecimal swap, BigDecimal realizedPnl,
                                      Instant closedAt, boolean closingPosition,
                                      /* Order this deal filled, or null when the broker does not prove a fill. */
                                      String filledOrderReference,
                                      /* Account balance just after this deal closed a position, or null. */
                                      BigDecimal balanceAfter) {
    public BrokerDealSnapshotV2Dto(String providerTradeReference, String providerPositionReference,
                                   String instrument, String settlementAsset, String side,
                                   BigDecimal quantity, BigDecimal price, BigDecimal fee, BigDecimal swap,
                                   BigDecimal realizedPnl, Instant closedAt, boolean closingPosition,
                                   String filledOrderReference) {
        this(providerTradeReference, providerPositionReference, instrument, settlementAsset, side, quantity,
                price, fee, swap, realizedPnl, closedAt, closingPosition, filledOrderReference, null);
    }

    public BrokerDealSnapshotV2Dto(String providerTradeReference, String providerPositionReference,
                                   String instrument, String settlementAsset, String side,
                                   BigDecimal quantity, BigDecimal price, BigDecimal fee, BigDecimal swap,
                                   BigDecimal realizedPnl, Instant closedAt, boolean closingPosition) {
        this(providerTradeReference, providerPositionReference, instrument, settlementAsset, side, quantity,
                price, fee, swap, realizedPnl, closedAt, closingPosition, null, null);
    }

    public BrokerDealSnapshotV2Dto(String providerTradeReference, String instrument,
                                   String settlementAsset, String side, BigDecimal quantity,
                                   BigDecimal price, BigDecimal fee, BigDecimal swap,
                                   BigDecimal realizedPnl, Instant closedAt) {
        this(providerTradeReference, null, instrument, settlementAsset, side, quantity,
                price, fee, swap, realizedPnl, closedAt, realizedPnl != null || swap != null);
    }
}
