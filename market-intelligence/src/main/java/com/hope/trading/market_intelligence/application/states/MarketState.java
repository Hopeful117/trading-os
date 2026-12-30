package com.hope.trading.market_intelligence.application.states;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One watched market at one hour, as it was known then (Story 0311). A value that could not be read is null. A trend
 * is 1 up, -1 down and 0 without one. The announcements are those of high importance in the next 24 hours.
 */
public record MarketState(UUID marketId, String symbol, Instant hour, Instant recordedAt, BigDecimal bid,
                          BigDecimal ask, Integer trendFourHours, Integer trendOneHour, Integer announcements,
                          Integer minutesToFirstAnnouncement, Integer currenciesNotCovered) { }
