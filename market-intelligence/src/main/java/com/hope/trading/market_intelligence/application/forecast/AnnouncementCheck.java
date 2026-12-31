package com.hope.trading.market_intelligence.application.forecast;

import java.time.Instant;
import java.util.List;

/**
 * The announcements inside the four hours of a forecast (Story 0319). The forecast does not include them: with one, its
 * values were much too narrow in the past. {@code UNKNOWN} never means that there is no announcement.
 *
 * @param measured the past reliability with an announcement, only for a market where it was measured
 */
public record AnnouncementCheck(Status status, List<Item> announcements, List<Item> otherHighImportance,
                                List<String> uncoveredCurrencies, Measured measured) {
    public enum Status { ANNOUNCEMENT, NONE_KNOWN, UNKNOWN }

    public enum Category { US_CPI, US_JOBS, FED, ECB, BOE, UK_CPI }

    /** {@code scheduledAt} is null when only the day is known. {@code category} is null for the other announcements. */
    public record Item(Category category, String title, Instant scheduledAt, List<String> currencies) { }

    /**
     * How often the range stayed within the value given for {@code timesOutOf100}, with such an announcement, in two
     * periods of the past, and without one (Story 0317, EUR/USD and GBP/USD together).
     */
    public record Measured(int timesOutOf100, List<Period> withAnnouncement, int withoutAnnouncement) { }

    public record Period(String from, String to, int seenOutOf100) { }

    static final Measured PAST = new Measured(80, List.of(new Period("2020-04", "2024-12", 26),
            new Period("2025-01", "2026-06", 32)), 80);

    static final AnnouncementCheck UNREADABLE =
            new AnnouncementCheck(Status.UNKNOWN, List.of(), List.of(), List.of(), null);

    public AnnouncementCheck {
        announcements = List.copyOf(announcements);
        otherHighImportance = List.copyOf(otherHighImportance);
        uncoveredCurrencies = List.copyOf(uncoveredCurrencies);
    }

    /** The categories found, without repeats, for the record of a forecast. */
    public List<Category> categories() {
        return announcements.stream().map(Item::category).distinct().sorted().toList();
    }
}
