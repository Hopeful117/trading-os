package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.application.forecast.RecordedForecast;
import com.hope.trading.market_intelligence.application.forecast.RecordedForecast.Status;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class JdbcRangeForecastStoreTest {
    private static final Instant START = Instant.parse("2027-02-10T12:00:00Z");

    @Autowired
    private JdbcRangeForecastStore store;

    @Test
    void keepsTheFirstForecastAndItsFirstResult() {
        UUID market = UUID.randomUUID();
        RecordedForecast first = forecast(market, START, START.plusSeconds(180), "1", Status.PENDING, null);
        store.record(first);
        store.record(forecast(market, START, START.plusSeconds(200), "5", Status.PENDING, null));
        assertThat(store.forecasts(market, "M")).singleElement().satisfies(value -> {
            assertThat(value.forecastId()).isEqualTo(first.forecastId());
            assertThat(value.values().getFirst()).isEqualByComparingTo("1");
            assertThat(value.recordedAt()).isEqualTo(first.recordedAt());
        });
        assertThat(store.forecasts(market, "OTHER")).isEmpty();

        store.addResult(result(first, "0.00120"));
        store.addResult(result(first, "9"));
        assertThat(store.forecasts(market, "M")).singleElement().satisfies(value -> {
            assertThat(value.status()).isEqualTo(Status.VERIFIED);
            assertThat(value.realRange()).isEqualByComparingTo("0.0012");
        });
    }

    @Test
    void refusesAForecastMadeAfterItsEnd() {
        assertThatThrownBy(() -> store.record(forecast(UUID.randomUUID(), START, START.plus(Duration.ofHours(4)), "1",
                Status.PENDING, null))).isInstanceOf(RuntimeException.class);
    }

    @Test
    void deletesOnlyWhatIsOld() {
        UUID market = UUID.randomUUID();
        Instant old = Instant.parse("2020-01-01T00:00:00Z");
        store.record(forecast(market, old, old, "1", Status.PENDING, null));
        store.record(forecast(market, old.plusSeconds(3600), old.plusSeconds(3600), "1", Status.PENDING, null));
        store.deleteBefore(old.plusSeconds(3600));
        assertThat(store.forecasts(market, "M")).hasSize(1);
    }

    private static RecordedForecast result(RecordedForecast value, String range) {
        return new RecordedForecast(value.forecastId(), value.marketId(), value.symbol(), value.method(), value.startsAt(),
                value.endsAt(), value.recordedAt(), value.values(), value.usual(), Status.VERIFIED,
                new BigDecimal(range), value.endsAt());
    }

    private static RecordedForecast forecast(UUID market, Instant start, Instant recorded, String value, Status status,
                                             BigDecimal range) {
        List<BigDecimal> values = java.util.Collections.nCopies(4, new BigDecimal(value));
        return new RecordedForecast(UUID.randomUUID(), market, "EUR/USD", "M", start, start.plus(Duration.ofHours(4)),
                recorded, values, values, status, range, null);
    }
}
