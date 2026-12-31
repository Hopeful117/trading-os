package com.hope.trading.news.infrastructure.biquote;

import com.hope.trading.news.application.CalendarHistory;
import com.hope.trading.news.domain.AnnouncementState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Records the biquote calendar (Story 0318). It reads the United States too, for the history only: the calendar
 * read for Claude has its own job and is not changed.
 */
@Component
@ConditionalOnProperty(prefix = "news.biquote", name = "enabled", havingValue = "true")
public class BiquoteCalendarHistoryJob {
    private static final Logger log = LoggerFactory.getLogger(BiquoteCalendarHistoryJob.class);
    private static final Map<String, String> CURRENCY_BY_COUNTRY = Map.of(
            "US", "USD", "EU", "EUR", "DE", "EUR", "FR", "EUR", "IT", "EUR", "ES", "EUR", "GB", "GBP");
    private static final Duration BEFORE = Duration.ofDays(7);
    private static final Duration AFTER = Duration.ofDays(14);
    /** A little more than the past that biquote keeps. */
    private static final Duration TAKEOVER = Duration.ofDays(100);

    private final BiquoteCalendarSource source;
    private final CalendarHistory history;

    public BiquoteCalendarHistoryJob(BiquoteCalendarSource source, CalendarHistory history) {
        this.source = source;
        this.history = history;
    }

    /** The first run waits, so that the calendar reads of the start are not delayed. */
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "${news.biquote.poll-interval:PT15M}")
    public void synchronize() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        takeOver(now);
        CURRENCY_BY_COUNTRY.forEach((country, currency) -> {
            try {
                history.save(source.states(country, currency, now.minus(BEFORE), now.plus(AFTER)), now, false);
            } catch (RuntimeException exception) {
                warn("read of " + country, exception);
            }
        });
    }

    /** Once, all countries or none, so that a partial takeover is not taken for a complete one. */
    private void takeOver(Instant now) {
        try {
            if (history.hasTakeover(BiquoteCalendarSource.SOURCE_NAME)) {
                return;
            }
            List<AnnouncementState> past = new ArrayList<>();
            CURRENCY_BY_COUNTRY.forEach((country, currency) ->
                    past.addAll(source.states(country, currency, now.minus(TAKEOVER), now)));
            history.save(past, now, true);
            log.info("biquote calendar takeover recorded announcements={}", past.size());
        } catch (RuntimeException exception) {
            warn("takeover", exception);
        }
    }

    private static void warn(String what, RuntimeException exception) {
        log.warn("biquote calendar history {} failed errorType={} message={}",
                what, exception.getClass().getSimpleName(), exception.getMessage());
    }
}
