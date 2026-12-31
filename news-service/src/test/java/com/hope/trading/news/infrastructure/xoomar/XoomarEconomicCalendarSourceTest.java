package com.hope.trading.news.infrastructure.xoomar;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import com.hope.trading.news.application.CalendarBook;
import com.hope.trading.news.application.CalendarHistory;
import com.hope.trading.news.config.NewsProviderProperties;
import com.hope.trading.news.config.XoomarProperties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpStatus.TOO_MANY_REQUESTS;

class XoomarEconomicCalendarSourceTest {
    private final CalendarBook book = new CalendarBook(new NewsProviderProperties());
    private final CalendarHistory history = mock(CalendarHistory.class);

    @Test
    void keepsWhatItReadAndSurvivesAHistoryFailure() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://xoomar.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://xoomar.test/api/markets/calendar?from=2026-10-05&to=2026-10-12"))
                .andRespond(withSuccess("""
                        {"data": [{"id": "x1", "eventName": "CPI", "source": "bls", "forecast": 0.4,
                                   "scheduledAt": "2026-10-08T12:30:00.000Z"}]}""", MediaType.APPLICATION_JSON));
        doThrow(new IllegalStateException("database down")).when(history).save(any(), any(), anyBoolean());

        var events = new XoomarEconomicCalendarSource(builder.build(), book, history).economicEvents(FROM, TO);

        assertThat(events).hasSize(1);
        verify(history).save(argThat(states -> states.size() == 1 && states.getFirst().externalId().equals("x1")
                && states.getFirst().forecastValue().equals("0.4")), any(), eq(false));
    }

    @Test
    void givesItsLastReadToTheCalendarOfClaude() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://xoomar.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://xoomar.test/api/markets/calendar?from=2026-10-05&to=2026-10-12"))
                .andRespond(withSuccess("""
                        {"data": [
                          {"eventName": "CPI", "source": "bls", "importance": "high", "periodLabel": "September 2026",
                           "scheduledAt": "2026-10-08T12:30:00.000Z", "previous": 0.3, "unit": "% m/m"},
                          {"eventName": "Survey", "source": "unknown", "scheduledAt": "2026-10-09"}
                        ]}""", MediaType.APPLICATION_JSON));
        new XoomarEconomicCalendarSource(builder.build(), book, history).economicEvents(FROM, TO);

        var snapshot = book.between(FROM, TO, Instant.now());
        assertThat(snapshot.sources()).singleElement().satisfies(source -> {
            assertThat(source.status()).isEqualTo(CalendarBook.SourceStatus.AVAILABLE);
            assertThat(source.coveredCurrencies()).containsExactly("USD");
        });
        assertThat(snapshot.announcements()).hasSize(2);
        var cpi = snapshot.announcements().getFirst();
        assertThat(cpi.scheduledAt()).isEqualTo("2026-10-08T12:30:00Z");
        assertThat(cpi.period()).isEqualTo("September 2026");
        assertThat(cpi.agency()).isEqualTo("bls");
        assertThat(cpi.previousValue()).isEqualTo("0.3");
        assertThat(cpi.currencies()).containsExactly("USD");
        var dayOnly = snapshot.announcements().getLast();
        assertThat(dayOnly.scheduledAt()).isNull();
        assertThat(dayOnly.day()).isEqualTo("2026-10-09");
        assertThat(dayOnly.currencies()).isEmpty();
    }

    @Test
    void buildsTheConfiguredProviderClient() {
        XoomarProperties properties = new XoomarProperties();

        assertThat(new XoomarEconomicCalendarSource(RestClient.builder(), properties, book, history)).isNotNull();
    }

    private static final Instant FROM = Instant.parse("2026-10-05T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-10-12T00:00:00Z");

    @Test
    void mapsUpcomingAndReleasedEventsWithoutLosingSourceValues() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://xoomar.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();
        server.expect(requestTo("https://xoomar.test/api/markets/calendar?from=2026-10-05&to=2026-10-12"))
                .andRespond(withSuccess("""
                        {
                          "updatedAt": "2026-10-05T10:00:00Z",
                          "data": [
                            {
                              "id": "xoomar:1",
                              "eventName": "CPI",
                              "source": "BLS",
                              "sector": "inflation",
                              "currency": "USD",
                              "importance": "high",
                              "scheduledAt": "2026-10-08T12:30:00Z",
                              "unit": "%",
                              "previous": "3.5%",
                              "forecast": null,
                              "actual": null
                            },
                            {
                              "id": null,
                              "eventId": "xoomar:2",
                              "eventName": "FOMC Rate Decision",
                              "type": "event",
                              "currency": "USD",
                              "importance": "medium",
                              "scheduledAt": "2026-10-09T18:00:00Z",
                              "unit": "percent",
                              "previous": 5.25,
                              "forecast": 5.00,
                              "actual": 5.00
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        XoomarEconomicCalendarSource source = new XoomarEconomicCalendarSource(client, book, history);

        var events = source.economicEvents(FROM, TO);

        assertThat(events).hasSize(2);
        assertThat(events.getFirst().sourceName()).isEqualTo("xoomar");
        assertThat(events.getFirst().source()).isEqualTo("BLS");
        assertThat(events.getFirst().sourceEventId()).isEqualTo("xoomar:1");
        assertThat(events.getFirst().scheduledAt()).isEqualTo(Instant.parse("2026-10-08T12:30:00Z"));
        assertThat(events.getFirst().category()).isEqualTo("inflation");
        assertThat(events.getFirst().impact()).hasToString("HIGH");
        assertThat(events.getFirst().status()).hasToString("SCHEDULED");
        assertThat(events.getFirst().previousValue()).isEqualTo("3.5%");
        assertThat(events.getFirst().unit()).isEqualTo("%");
        assertThat(events.getFirst().consensusValue()).isNull();
        assertThat(events.get(1).category()).isEqualTo("event");
        assertThat(events.get(1).sourceEventId()).isEqualTo("xoomar:2");
        assertThat(events.get(1).status()).hasToString("RELEASED");
        assertThat(events.get(1).previousValue()).isEqualTo("5.25");
        assertThat(events.get(1).actualValue()).isEqualTo("5.0");
        assertThat(events.get(1).unit()).isEqualTo("percent");
        assertThat(events.get(1).sourceUpdatedAt()).isEqualTo(Instant.parse("2026-10-05T10:00:00Z"));
    }

    @Test
    void derivesStableFallbackIdentityWhenProviderOmitsEventIdentifiers() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://xoomar.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();
        String payload = """
                {
                  "data": [{
                    "eventName": "PPI",
                    "source": "bls",
                    "periodLabel": "September 2026",
                    "scheduledAt": "2026-10-08T12:30:00Z",
                    "importance": "high"
                  }]
                }
                """;
        server.expect(requestTo("https://xoomar.test/api/markets/calendar?from=2026-10-05&to=2026-10-12"))
                .andRespond(withSuccess(payload, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://xoomar.test/api/markets/calendar?from=2026-10-05&to=2026-10-12"))
                .andRespond(withSuccess(payload, MediaType.APPLICATION_JSON));

        XoomarEconomicCalendarSource source = new XoomarEconomicCalendarSource(client, book, history);

        String firstIdentity = source.economicEvents(FROM, TO).getFirst().sourceEventId();
        String secondIdentity = source.economicEvents(FROM, TO).getFirst().sourceEventId();

        assertThat(firstIdentity).isEqualTo(secondIdentity);
        assertThat(firstIdentity).startsWith("fallback:");
    }

    @Test
    void keepsFallbackIdentitiesDistinctForDifferentProviderDimensions() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://xoomar.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();
        server.expect(requestTo("https://xoomar.test/api/markets/calendar?from=2026-10-05&to=2026-10-12"))
                .andRespond(withSuccess("""
                        {"data": [
                          {"eventName":"CPI","source":"bls","countryCode":"US","currency":"USD","scheduledAt":"2026-10-08T12:30:00Z"},
                          {"eventName":"CPI","source":"bls","countryCode":"CA","currency":"CAD","scheduledAt":"2026-10-08T12:30:00Z"}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        var events = new XoomarEconomicCalendarSource(client, book, history).economicEvents(FROM, TO);

        assertThat(events).hasSize(2);
        assertThat(events.get(0).sourceEventId()).isNotEqualTo(events.get(1).sourceEventId());
        assertThat(events.get(0).sourceEventId()).hasSize(73);
    }

    @Test
    void classifiesRateLimitAsProviderFailure() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://xoomar.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();
        server.expect(requestTo("https://xoomar.test/api/markets/calendar?from=2026-10-05&to=2026-10-12"))
                .andRespond(withStatus(TOO_MANY_REQUESTS));

        XoomarEconomicCalendarSource source = new XoomarEconomicCalendarSource(client, book, history);

        assertThatThrownBy(() -> source.economicEvents(FROM, TO))
                .isInstanceOf(XoomarEconomicCalendarSourceException.class)
                .hasMessageContaining("429");
    }

    @Test
    void skipsMalformedRecordsAndMapsUnknownImportance() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://xoomar.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();
        server.expect(requestTo("https://xoomar.test/api/markets/calendar?from=2026-10-05&to=2026-10-12"))
                .andRespond(withSuccess("""
                        {"data": [
                          {"id":"valid","eventName":"Unknown event","importance":"critical","scheduledAt":"2026-10-10T00:00:00Z"},
                          {"id":"invalid","eventName":"Broken event","importance":"low","scheduledAt":"not-a-date"}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        var events = new XoomarEconomicCalendarSource(client, book, history).economicEvents(FROM, TO);

        assertThat(events).hasSize(1);
        assertThat(events.getFirst().impact()).hasToString("UNKNOWN");
    }

    @Test
    void rejectsAnUnboundedCalendarWindowBeforeCallingProvider() {
        RestClient client = RestClient.builder().baseUrl("https://xoomar.test").build();
        Instant to = FROM.plusSeconds(32L * 86400L);
        XoomarEconomicCalendarSource source = new XoomarEconomicCalendarSource(client, book, history);

        assertThatThrownBy(() -> source.economicEvents(FROM, to))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("31 days");
    }

    @Test
    void classifiesServerErrorsAsProviderFailure() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://xoomar.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();
        server.expect(requestTo("https://xoomar.test/api/markets/calendar?from=2026-10-05&to=2026-10-12"))
                .andRespond(withServerError());
        XoomarEconomicCalendarSource source = new XoomarEconomicCalendarSource(client, book, history);

        assertThatThrownBy(() -> source.economicEvents(FROM, TO))
                .isInstanceOf(XoomarEconomicCalendarSourceException.class)
                .hasMessageContaining("500");
    }

    @Test
    void givesTheDollarOnlyToReleasesOfKnownAmericanAgencies() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://xoomar.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://xoomar.test/api/markets/calendar?from=2026-10-05&to=2026-10-12"))
                .andRespond(withSuccess("""
                        {"updatedAt": "2026-10-05T10:00:00Z", "data": [
                          {"id": "a", "eventName": "CPI", "source": "bls", "importance": "high",
                           "scheduledAt": "2026-10-08T12:30:00Z"},
                          {"id": "b", "eventName": "Other", "source": "unknown", "importance": "high",
                           "scheduledAt": "2026-10-08T12:30:00Z"}]}
                        """, MediaType.APPLICATION_JSON));
        XoomarEconomicCalendarSource source = new XoomarEconomicCalendarSource(builder.build(), book, history);

        var events = source.economicEvents(FROM, TO);

        assertThat(source.coveredCurrencies()).containsExactly("USD");
        assertThat(events.get(0).currencies()).containsExactly("USD");
        assertThat(events.get(1).currencies()).isEmpty();
    }
}
