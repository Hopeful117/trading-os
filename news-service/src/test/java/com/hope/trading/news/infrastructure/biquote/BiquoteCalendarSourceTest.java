package com.hope.trading.news.infrastructure.biquote;

import com.hope.trading.news.application.CalendarBook;
import com.hope.trading.news.application.CalendarBook.SourceStatus;
import com.hope.trading.news.application.CalendarRead;
import com.hope.trading.news.config.BiquoteProperties;
import com.hope.trading.news.config.NewsProviderProperties;
import com.hope.trading.news.domain.ImpactLevel;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** The answers follow the public documentation of biquote. No real answer was available when they were written. */
class BiquoteCalendarSourceTest {
    private static final Instant NOW = Instant.parse("2027-02-03T09:00:00Z");
    private static final Instant FROM = Instant.parse("2027-02-01T09:00:00Z");
    private static final Instant TO = Instant.parse("2027-02-11T09:00:00Z");
    private static final String DECISION = """
            {"id": "a:1", "eventId": "a:2", "time": "2027-02-04T13:15:00Z", "period": "2027-02-01T00:00:00Z",
             "countryCode": "EU", "currency": "EUR", "name": "ECB Interest Rate Decision", "importance": "high",
             "type": "indicator", "unit": "percent", "multiplier": "none", "digits": 2, "actual": null,
             "forecast": 2.15, "previous": 2.0, "revisedPrevious": null, "timeMode": "%s", "source": "biquote"}""";

    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://biquote.test");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder)
            .ignoreExpectOrder(true).build();

    @Test
    void readsTheEuroAreaAndTheUnitedKingdom() {
        countries("EU", "DE", "GB", "US");
        releases("EU", "[" + DECISION.formatted("exact") + "," + DECISION.formatted("tentative") + "]");
        releases("DE", "[]");
        releases("GB", "[]");

        CalendarRead read = read();

        assertThat(read.countries()).containsExactlyInAnyOrder("EU", "DE", "GB");
        assertThat(read.coveredCurrencies()).containsExactlyInAnyOrder("EUR", "GBP");
        assertThat(read.announcements()).hasSize(2);
        var decision = read.announcements().getFirst();
        assertThat(decision.scheduledAt()).isEqualTo("2027-02-04T13:15:00Z");
        assertThat(decision.importance()).isEqualTo(ImpactLevel.HIGH);
        assertThat(decision.currencies()).containsExactly("EUR");
        assertThat(decision.forecastValue()).isEqualTo("2.15");
        assertThat(decision.actualValue()).isNull();
        assertThat(decision.unit()).isEqualTo("percent");
        assertThat(decision.period()).isEqualTo("2027-02");
        assertThat(read.announcements().getLast().scheduledAt()).isNull();
        assertThat(read.announcements().getLast().day()).isEqualTo("2027-02-04");
    }

    @Test
    void doesNotCoverTheEuroWithoutTheEuroAreaItself() {
        countries("DE", "GB");
        releases("DE", "[]");
        releases("GB", "[]");

        assertThat(read().coveredCurrencies()).containsExactly("GBP");
    }

    @Test
    void refusesAPartOfACalendar() {
        countries("GB");
        releases("GB", "[" + String.join(",", Collections.nCopies(500, DECISION.formatted("exact"))) + "]");
        assertThatThrownBy(this::read).hasMessageContaining("longer than one answer");

        server.reset();
        countries("GB");
        server.expect(requestTo(url("GB"))).andRespond(withServerError());
        assertThatThrownBy(this::read).isInstanceOf(RuntimeException.class);

        server.reset();
        countries("US");
        assertThatThrownBy(this::read).hasMessageContaining("none of the expected countries");
    }

    @Test
    void keepsTheLastReadAfterAFailure() {
        CalendarBook book = new CalendarBook(new NewsProviderProperties());
        BiquoteCalendarSource source = mock(BiquoteCalendarSource.class);
        BiquoteCalendarJob job = new BiquoteCalendarJob(source, book);
        Instant now = Instant.now();
        assertThat(status(book, now)).isEqualTo(SourceStatus.NOT_READ);

        when(source.read(any(), any(), any()))
                .thenReturn(new CalendarRead("biquote", now, now, now, Set.of("GB"), Set.of("GBP"), List.of()))
                .thenThrow(new IllegalStateException("down"));
        job.synchronize();
        job.synchronize();

        assertThat(status(book, now)).isEqualTo(SourceStatus.AVAILABLE);
        assertThat(status(book, now.plusSeconds(3600))).isEqualTo(SourceStatus.STALE);
    }

    @Test
    void doesNotChangeTheSharedClient() {
        RestClient.Builder shared = RestClient.builder().baseUrl("https://other.test");
        MockRestServiceServer other = MockRestServiceServer.bindTo(shared).build();
        new BiquoteCalendarSource(shared, new BiquoteProperties());

        other.expect(requestTo("https://other.test/x")).andRespond(withSuccess("ok", MediaType.TEXT_PLAIN));
        assertThat(shared.build().get().uri("/x").retrieve().body(String.class)).isEqualTo("ok");
    }

    private static SourceStatus status(CalendarBook book, Instant now) {
        return book.between(now, now, now).sources().getFirst().status();
    }

    private CalendarRead read() {
        return new BiquoteCalendarSource(builder.build()).read(FROM, TO, NOW);
    }

    private void countries(String... codes) {
        String body = Stream.of(codes).map(code -> "{\"code\": \"" + code + "\", \"name\": \"x\"}")
                .collect(Collectors.joining(",", "[", "]"));
        server.expect(requestTo("https://biquote.test/api/calendar/countries"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private void releases(String country, String body) {
        server.expect(requestTo(url(country))).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private static String url(String country) {
        return "https://biquote.test/api/calendar?from=2027-02-01T09:00:00Z&to=2027-02-11T09:00:00Z&countries="
                + country + "&limit=500";
    }
}
