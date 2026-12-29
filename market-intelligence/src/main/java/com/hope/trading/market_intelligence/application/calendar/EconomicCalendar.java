package com.hope.trading.market_intelligence.application.calendar;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The known announcements for some markets. No announcement never means no risk: read {@code sources} and the
 * uncovered currencies of each market first.
 */
public record EconomicCalendar(
        Instant calculatedAt,
        Instant from,
        Instant to,
        List<Source> sources,
        List<Market> markets,
        List<Announcement> announcements,
        int lowImportanceNotListed,
        List<Announcement> withoutKnownCurrency,
        List<UUID> unknownMarkets
) {
    /** Countries and currencies are empty when the source is old or was not read: nothing is then covered. */
    public record Source(String name, String status, Instant readAt, Instant readUntil, List<String> countries,
                         List<String> coveredCurrencies, String attribution) { }

    /** Gold and indices are not currencies, so they are in neither list. */
    public record Market(UUID marketId, String symbol, List<String> currencies, List<String> uncoveredCurrencies,
                         NextAnnouncement nextHighImportance) { }

    /** {@code minutesFromNow} is null when only the day is known. */
    public record NextAnnouncement(String title, LocalDate day, Instant scheduledAt, Long minutesFromNow) { }

    /** {@code minutesFromNow} is negative after the announcement. */
    public record Announcement(String title, String agency, String country, String period, LocalDate day,
                               Instant scheduledAt, Long minutesFromNow, String importance, List<String> currencies,
                               List<String> markets, String previousValue, String forecastValue, String actualValue,
                               String unit, String source) { }
}
