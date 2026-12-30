package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.application.forecast.RangeForecastStore;
import com.hope.trading.market_intelligence.application.forecast.RecordedForecast;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcRangeForecastStore implements RangeForecastStore {
    private final JdbcTemplate jdbc;

    public JdbcRangeForecastStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(RecordedForecast value) {
        try {
            jdbc.update("INSERT INTO range_forecasts (forecast_id, market_id, symbol, method, starts_at, ends_at,"
                            + " recorded_at, range_10, range_50, range_80, range_90, usual_10, usual_50, usual_80,"
                            + " usual_90, status) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    value.forecastId(), value.marketId(), value.symbol(), value.method(), at(value.startsAt()),
                    at(value.endsAt()), at(value.recordedAt()), value.values().get(0), value.values().get(1),
                    value.values().get(2), value.values().get(3), value.usual().get(0), value.usual().get(1),
                    value.usual().get(2), value.usual().get(3), value.status().name());
        } catch (DuplicateKeyException alreadyRecorded) {
            // The first forecast stays.
        }
    }

    @Override
    public void addResult(RecordedForecast value) {
        jdbc.update("UPDATE range_forecasts SET status = ?, real_range = ?, verified_at = ?"
                        + " WHERE forecast_id = ? AND status = 'PENDING'",
                value.status().name(), value.realRange(), at(value.verifiedAt()), value.forecastId());
    }

    @Override
    public List<RecordedForecast> forecasts(UUID marketId, String method) {
        return jdbc.query("SELECT * FROM range_forecasts WHERE market_id = ? AND method = ? ORDER BY starts_at",
                (row, index) -> forecast(row), marketId, method);
    }

    @Override
    public void deleteBefore(Instant limit) {
        jdbc.update("DELETE FROM range_forecasts WHERE starts_at < ?", at(limit));
    }

    private static RecordedForecast forecast(ResultSet row) throws SQLException {
        return new RecordedForecast(row.getObject("forecast_id", UUID.class), row.getObject("market_id", UUID.class),
                row.getString("symbol"), row.getString("method"), instant(row, "starts_at"), instant(row, "ends_at"),
                instant(row, "recorded_at"),
                List.of(row.getBigDecimal("range_10"), row.getBigDecimal("range_50"), row.getBigDecimal("range_80"),
                        row.getBigDecimal("range_90")),
                List.of(row.getBigDecimal("usual_10"), row.getBigDecimal("usual_50"), row.getBigDecimal("usual_80"),
                        row.getBigDecimal("usual_90")),
                RecordedForecast.Status.valueOf(row.getString("status")), row.getBigDecimal("real_range"),
                instant(row, "verified_at"));
    }

    private static OffsetDateTime at(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
