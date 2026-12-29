package com.hope.trading.news.application;

import com.hope.trading.news.domain.EconomicEvent;
import com.hope.trading.news.domain.NewsAvailability;

import java.time.Instant;
import java.util.List;
import java.util.Set;

public interface EconomicCalendarSourcePort {
    List<EconomicEvent> economicEvents(Instant from, Instant to);

    default NewsAvailability availability() {
        return NewsAvailability.AVAILABLE;
    }

    /**
     * Currencies whose announcements the calendar publishes. The absence of an
     * event says nothing about a currency that is not in this set.
     */
    default Set<String> coveredCurrencies() {
        return Set.of();
    }
}
