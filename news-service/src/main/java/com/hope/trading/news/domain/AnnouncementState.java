package com.hope.trading.news.domain;

import java.time.Instant;
import java.util.List;

/** Everything a calendar source says about one announcement at one read. Two equal states are the same content. */
public record AnnouncementState(
        String source,
        String externalId,
        String seriesId,
        String name,
        String agency,
        String country,
        List<String> currencies,
        String period,
        Instant scheduledAt,
        TimePrecision timePrecision,
        ImpactLevel importance,
        String previousValue,
        String revisedPreviousValue,
        String forecastValue,
        String actualValue,
        String unit,
        String multiplier
) {
    public AnnouncementState {
        currencies = currencies == null ? List.of() : List.copyOf(currencies);
        importance = importance == null ? ImpactLevel.UNKNOWN : importance;
    }

    /** {@code TENTATIVE}: a time is given but not confirmed. {@code DAY}: only the date is real. */
    public enum TimePrecision { EXACT, TENTATIVE, DAY }
}
