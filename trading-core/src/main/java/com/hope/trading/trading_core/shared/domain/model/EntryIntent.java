package com.hope.trading.trading_core.shared.domain.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Explicit representation of how the planned market entry should be submitted.
 *
 * Part of the immutable Trade Plan evaluated by the Risk Domain.
 * Translated into ExecutionParameters by the Execution Domain.
 * Shared between Risk and Execution domains.
 *
 * @see ADR-032 — Represent Trade Plan Entry Intent Explicitly
 */
public record EntryIntent(OrderType orderType, BigDecimal price, BigDecimal referencePrice,
                          BigDecimal entryPriceLimit) {
    public EntryIntent(OrderType orderType, BigDecimal price, BigDecimal referencePrice) {
        this(orderType, price, referencePrice, null);
    }

    public EntryIntent(OrderType orderType, BigDecimal price) {
        this(orderType, price, null);
    }

    public EntryIntent {
        Objects.requireNonNull(orderType, "orderType");
        if (orderType == OrderType.LIMIT) {
            if (price == null || price.signum() <= 0) {
                throw new IllegalArgumentException("LIMIT entry intent requires a positive price");
            }
        }
        if (referencePrice != null && referencePrice.signum() <= 0) {
            throw new IllegalArgumentException("reference price must be positive");
        }
        if (entryPriceLimit != null && (orderType != OrderType.MARKET || entryPriceLimit.signum() <= 0)) {
            throw new IllegalArgumentException("only a MARKET entry intent can have a positive price limit");
        }
    }

    public enum OrderType { MARKET, LIMIT, STOP }
}
