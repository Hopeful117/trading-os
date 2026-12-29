package com.hope.trading.news.application;

import com.hope.trading.news.application.CalendarBook.SourceStatus;
import com.hope.trading.news.config.NewsProviderProperties;
import com.hope.trading.news.domain.CalendarAnnouncement;
import com.hope.trading.news.domain.ImpactLevel;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CalendarBookTest {
    private static final Instant NOW = Instant.parse("2026-12-29T14:00:00Z");
    private static final Instant TO = NOW.plus(Duration.ofDays(2));
    private final NewsProviderProperties properties = new NewsProviderProperties();
    private final CalendarBook book = new CalendarBook(properties);

    @Test
    void tellsASourceThatWasNeverReadFromAnEmptyCalendar() {
        book.register("us");
        assertThat(book.between(NOW, TO, NOW).sources()).singleElement()
                .satisfies(source -> {
                    assertThat(source.status()).isEqualTo(SourceStatus.NOT_READ);
                    assertThat(source.coveredCurrencies()).isEmpty();
                });

        properties.setAttributions(Map.of("us", "Data: US"));
        publish("us", NOW);
        book.register("us");
        assertThat(book.between(NOW, TO, NOW).sources()).singleElement().satisfies(source -> {
            assertThat(source.status()).isEqualTo(SourceStatus.AVAILABLE);
            assertThat(source.coveredCurrencies()).containsExactly("USD");
            assertThat(source.attribution()).isEqualTo("Data: US");
        });
        assertThat(book.between(NOW, TO, NOW).announcements()).isEmpty();
    }

    @Test
    void anOldSourceCoversNothingAndTheOtherStillAnswers() {
        publish("eu", NOW.minus(Duration.ofMinutes(36)), at("ECB", "2026-12-30T13:15:00Z"));
        publish("us", NOW.minus(Duration.ofMinutes(35)), at("CPI", "2026-12-30T13:30:00Z"));

        var snapshot = book.between(NOW, TO, NOW);

        assertThat(snapshot.sources()).extracting(CalendarBook.SourceState::status)
                .containsExactly(SourceStatus.STALE, SourceStatus.AVAILABLE);
        assertThat(snapshot.sources().getFirst().coveredCurrencies()).isEmpty();
        assertThat(snapshot.sources().getFirst().readAt()).isNotNull();
        assertThat(snapshot.announcements()).extracting(CalendarAnnouncement::title).containsExactly("CPI");
    }

    @Test
    void showsAMovedAnnouncementOnceAtItsNewTime() {
        publish("us", NOW, at("CPI", "2026-12-30T13:30:00Z"));
        publish("us", NOW.plusSeconds(900), at("CPI", "2026-12-31T13:30:00Z"), at("CPI", "2026-12-31T13:30:00Z"));

        assertThat(book.between(NOW, TO, NOW.plusSeconds(900)).announcements()).singleElement()
                .extracting(CalendarAnnouncement::scheduledAt).isEqualTo(Instant.parse("2026-12-31T13:30:00Z"));
    }

    @Test
    void keepsThePeriodAskedAndTheDaysWithoutAnHour() {
        publish("us", NOW, at("later", "2026-12-31T14:00:01Z"), at("last", "2026-12-31T14:00:00Z"),
                at("before", "2026-12-29T13:59:59Z"), day("today", "2026-12-29"), day("too late", "2027-01-01"));

        assertThat(book.between(NOW, TO, NOW).announcements()).extracting(CalendarAnnouncement::title)
                .containsExactly("today", "last");
    }

    private void publish(String source, Instant readAt, CalendarAnnouncement... announcements) {
        book.publish(new CalendarRead(source, readAt, NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(8)),
                Set.of("US"), Set.of("USD"), List.of(announcements)));
    }

    private static CalendarAnnouncement at(String title, String time) {
        Instant value = Instant.parse(time);
        return announcement(title, value.atOffset(ZoneOffset.UTC).toLocalDate(), value);
    }

    private static CalendarAnnouncement day(String title, String day) {
        return announcement(title, LocalDate.parse(day), null);
    }

    private static CalendarAnnouncement announcement(String title, LocalDate day, Instant time) {
        return new CalendarAnnouncement("test", title, null, "US", null, day, time, ImpactLevel.HIGH,
                List.of("USD"), null, null, null, null);
    }
}
