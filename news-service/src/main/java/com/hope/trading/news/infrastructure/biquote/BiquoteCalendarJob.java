package com.hope.trading.news.infrastructure.biquote;

import com.hope.trading.news.application.CalendarBook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Component
@ConditionalOnProperty(prefix = "news.biquote", name = "enabled", havingValue = "true")
public class BiquoteCalendarJob {
    private static final Logger log = LoggerFactory.getLogger(BiquoteCalendarJob.class);
    private static final Duration BEFORE = Duration.ofDays(2);
    /** One day more than the longest question, because the read can be up to 35 minutes old. */
    private static final Duration AFTER = Duration.ofDays(8);

    private final BiquoteCalendarSource source;
    private final CalendarBook book;

    public BiquoteCalendarJob(BiquoteCalendarSource source, CalendarBook book) {
        this.source = source;
        this.book = book;
        book.register(BiquoteCalendarSource.SOURCE_NAME);
    }

    /** After a failure, the last read stays until it is too old, and the answer then says so. */
    @Scheduled(fixedDelayString = "${news.biquote.poll-interval:PT15M}")
    public void synchronize() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        try {
            book.publish(source.read(now.minus(BEFORE), now.plus(AFTER), now));
        } catch (RuntimeException exception) {
            log.warn("biquote calendar read failed errorType={} message={}",
                    exception.getClass().getSimpleName(), exception.getMessage());
        }
    }
}
