package com.hope.trading.news.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * One announcement of a calendar source. {@code scheduledAt} is null when the source only knows the day, and
 * {@code currencies} is empty when the source does not say which currency is concerned.
 */
public record CalendarAnnouncement(
        String source,
        String title,
        String agency,
        String country,
        String period,
        LocalDate day,
        Instant scheduledAt,
        ImpactLevel importance,
        List<String> currencies,
        String previousValue,
        String forecastValue,
        String actualValue,
        String unit
) {
    public CalendarAnnouncement {
        importance = importance == null ? ImpactLevel.UNKNOWN : importance;
        currencies = currencies == null ? List.of() : List.copyOf(currencies);
    }
}
