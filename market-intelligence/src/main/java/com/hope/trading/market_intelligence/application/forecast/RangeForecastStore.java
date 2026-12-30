package com.hope.trading.market_intelligence.application.forecast;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface RangeForecastStore {
    /** Keeps the first forecast of a market for a start. A second one changes nothing. */
    void record(RecordedForecast forecast);

    /** Adds the result to a pending forecast. A forecast with a result never changes. */
    void addResult(RecordedForecast forecast);

    /** From the oldest to the newest, with one method. */
    List<RecordedForecast> forecasts(UUID marketId, String method);

    void deleteBefore(Instant limit);
}
