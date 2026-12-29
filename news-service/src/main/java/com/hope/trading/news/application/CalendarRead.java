package com.hope.trading.news.application;

import com.hope.trading.news.domain.CalendarAnnouncement;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/** One complete read of a calendar source, for the period between {@code from} and {@code to}. */
public record CalendarRead(String source, Instant readAt, Instant from, Instant to, Set<String> countries,
                           Set<String> coveredCurrencies, List<CalendarAnnouncement> announcements) {
    public CalendarRead {
        countries = Set.copyOf(countries);
        coveredCurrencies = Set.copyOf(coveredCurrencies);
        announcements = announcements.stream().distinct().toList();
    }
}
