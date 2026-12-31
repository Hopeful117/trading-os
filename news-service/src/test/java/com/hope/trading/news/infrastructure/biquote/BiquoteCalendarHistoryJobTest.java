package com.hope.trading.news.infrastructure.biquote;

import com.hope.trading.news.application.CalendarHistory;
import com.hope.trading.news.domain.AnnouncementState;
import com.hope.trading.news.domain.AnnouncementState.TimePrecision;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BiquoteCalendarHistoryJobTest {
    private final BiquoteCalendarSource source = mock(BiquoteCalendarSource.class);
    private final CalendarHistory history = mock(CalendarHistory.class);
    private final BiquoteCalendarHistoryJob job = new BiquoteCalendarHistoryJob(source, history);

    @Test
    void takesOverThePastThenRecordsEveryCountry() {
        job.synchronize();

        verify(history).save(anyList(), any(), eq(true));
        verify(history, times(7)).save(anyList(), any(), eq(false));
        verify(source, times(2)).states(eq("US"), eq("USD"), any(), any());
    }

    @Test
    void takesOverOnlyOnce() {
        when(history.hasTakeover("biquote")).thenReturn(true);

        job.synchronize();

        verify(history, never()).save(anyList(), any(), eq(true));
    }

    @Test
    void recordsNoPartialTakeoverButTheCountriesThatAnswer() {
        when(source.states(anyString(), anyString(), any(), any())).thenReturn(List.of());
        when(source.states(eq("FR"), anyString(), any(), any())).thenThrow(new IllegalStateException("down"));

        job.synchronize();

        verify(history, never()).save(anyList(), any(), eq(true));
        verify(history, times(6)).save(anyList(), any(), eq(false));
    }

    @Test
    void readsEveryFieldInSlicesThatFitOneAnswer() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://biquote.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String release = """
                [{"id": "a:1", "eventId": "a:2", "time": "2027-02-15T00:00:00Z", "name": "CPI", "importance": "high",
                  "unit": "percent", "multiplier": "none", "forecast": 2.1, "previous": 2.0,
                  "revisedPrevious": 1.9, "actual": null, "timeMode": "tentative"},
                 {"name": "Without time"}]""";
        for (String window : List.of("from=2027-02-01T00:00:00Z&to=2027-02-15T00:00:00Z",
                "from=2027-02-15T00:00:00Z&to=2027-02-22T00:00:00Z")) {
            server.expect(requestTo("https://biquote.test/api/calendar?" + window + "&countries=US&limit=500"))
                    .andRespond(withSuccess(release, MediaType.APPLICATION_JSON));
        }

        List<AnnouncementState> states = new BiquoteCalendarSource(builder.build()).states("US", "USD",
                Instant.parse("2027-02-01T00:00:00Z"), Instant.parse("2027-02-22T00:00:00Z"));

        server.verify();
        assertThat(states).singleElement().satisfies(state -> {
            assertThat(state.externalId()).isEqualTo("a:1");
            assertThat(state.seriesId()).isEqualTo("a:2");
            assertThat(state.currencies()).containsExactly("USD");
            assertThat(state.timePrecision()).isEqualTo(TimePrecision.TENTATIVE);
            assertThat(state.forecastValue()).isEqualTo("2.1");
            assertThat(state.revisedPreviousValue()).isEqualTo("1.9");
            assertThat(state.actualValue()).isNull();
        });
    }
}
