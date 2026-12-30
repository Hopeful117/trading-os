package com.hope.trading.market_intelligence.application.forecast;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One forecast, kept before its result is known. Only the status, the real range and its time are added later. */
public record RecordedForecast(
        UUID forecastId, UUID marketId, String symbol, String method, Instant startsAt, Instant endsAt,
        Instant recordedAt, List<BigDecimal> values, List<BigDecimal> usual, Status status, BigDecimal realRange,
        Instant verifiedAt
) {
    public enum Status {
        PENDING, VERIFIED,
        /** A candle is missing in the four hours, for example on a holiday. */
        NOT_VERIFIABLE
    }

    public RecordedForecast {
        values = List.copyOf(values);
        usual = List.copyOf(usual);
    }

    RecordedForecast verified(BigDecimal range, Instant now) {
        return with(Status.VERIFIED, range, now);
    }

    RecordedForecast notVerifiable(Instant now) {
        return with(Status.NOT_VERIFIABLE, null, now);
    }

    private RecordedForecast with(Status newStatus, BigDecimal range, Instant now) {
        return new RecordedForecast(forecastId, marketId, symbol, method, startsAt, endsAt, recordedAt, values, usual,
                newStatus, range, now);
    }
}
