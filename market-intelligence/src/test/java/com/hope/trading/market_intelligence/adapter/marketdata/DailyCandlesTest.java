package com.hope.trading.market_intelligence.adapter.marketdata;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class DailyCandlesTest {
    private static final Instant NOW = Instant.parse("2027-01-13T22:00:30Z");
    private final UUID market = UUID.randomUUID();
    private final LiveOhlcEvidenceSource source = mock(LiveOhlcEvidenceSource.class);
    private final Clock clock = mock(Clock.class);
    private final DailyCandles daily = new DailyCandles(source, clock);

    @Test
    void givesOnlyTheFinishedDaysInOrder() {
        when(clock.instant()).thenReturn(NOW);
        answers(candle("2027-01-13T22:00:00Z", false), candle("2027-01-12T22:00:00Z", true),
                candle("2027-01-11T22:00:00Z", true));
        assertThat(daily.finished(market)).extracting(OhlcResponse::openTime)
                .containsExactly(Instant.parse("2027-01-11T22:00:00Z"), Instant.parse("2027-01-12T22:00:00Z"));
    }

    @Test
    void asksAgainOnlyAfterTheNextHour() {
        answers(candle("2027-01-11T22:00:00Z", true));
        // Just after the hour, a new candle may not be published yet.
        for (String time : List.of("2027-01-13T22:00:30Z", "2027-01-13T22:00:59Z", "2027-01-13T22:01:00Z",
                "2027-01-13T23:00:59Z", "2027-01-13T23:01:00Z")) {
            when(clock.instant()).thenReturn(Instant.parse(time));
            daily.finished(market);
        }
        verify(source, times(3)).acquire(eq(market), eq("ONE_DAY"), eq(DailyCandles.CANDLES), any());
    }

    @Test
    void doesNotKeepAFailureOrAnEmptyAnswer() {
        when(clock.instant()).thenReturn(NOW);
        when(source.acquire(any(), any(), anyInt(), any())).thenThrow(new IllegalStateException("down"));
        assertThatThrownBy(() -> daily.finished(market)).isInstanceOf(IllegalStateException.class);
        answers();
        assertThat(daily.finished(market)).isEmpty();
        answers(candle("2027-01-11T22:00:00Z", true));
        assertThat(daily.finished(market)).hasSize(1);
    }

    private void answers(OhlcResponse... candles) {
        doReturn(new OhlcEvidenceSource.OhlcEvidenceBatch(List.of(candles), "fingerprint", null, candles.length))
                .when(source).acquire(any(), any(), anyInt(), any());
    }

    private OhlcResponse candle(String open, boolean closed) {
        Instant start = Instant.parse(open);
        return new OhlcResponse(market, "CTRADER", "EUR/USD", "ONE_DAY", start, start.plus(Duration.ofDays(1)),
                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, null, null, null, closed, start);
    }
}
