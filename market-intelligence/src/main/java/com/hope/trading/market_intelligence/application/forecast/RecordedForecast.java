package com.hope.trading.market_intelligence.application.forecast;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One forecast, kept before its result is known. Only the status, the real range and its time are added later. */
public record RecordedForecast(
        UUID forecastId, UUID marketId, String symbol, String method, Instant startsAt, Instant endsAt,
        Instant recordedAt, List<BigDecimal> values, List<BigDecimal> usual, Status status, BigDecimal realRange,
        Instant verifiedAt, List<Touch> touches,
        AnnouncementCheck.Status announcementStatus, List<AnnouncementCheck.Category> announcementCategories,
        /* The values of RANGE_4H_V2, under check and never shown (Story 0320). Empty when there are none. */
        List<BigDecimal> widened
) {
    /**
     * The chance out of 100 to move this far, up or down, and what happened (Story 0293). The distance is a number of
     * tenths of the ATR. The two results are null until the forecast is verified.
     */
    public record Touch(int tenthsOfAtr, BigDecimal distance, int chance, int usualChance, Boolean up, Boolean down) { }

    public enum Status {
        PENDING, VERIFIED,
        /** A candle is missing in the four hours, for example on a holiday. */
        NOT_VERIFIABLE
    }

    public RecordedForecast {
        values = List.copyOf(values);
        usual = List.copyOf(usual);
        touches = List.copyOf(touches);
        announcementCategories = List.copyOf(announcementCategories);
        widened = List.copyOf(widened);
    }

    RecordedForecast verified(BigDecimal range, List<Touch> results, Instant now) {
        return with(Status.VERIFIED, range, results, now);
    }

    RecordedForecast notVerifiable(Instant now) {
        return with(Status.NOT_VERIFIABLE, null, touches, now);
    }

    private RecordedForecast with(Status newStatus, BigDecimal range, List<Touch> results, Instant now) {
        return new RecordedForecast(forecastId, marketId, symbol, method, startsAt, endsAt, recordedAt, values, usual,
                newStatus, range, now, results, announcementStatus, announcementCategories, widened);
    }
}
