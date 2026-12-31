package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.application.forecast.AnnouncementCheck;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastStore;
import com.hope.trading.market_intelligence.application.forecast.RecordedForecast;
import com.hope.trading.market_intelligence.application.forecast.RecordedForecast.Touch;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.stream.Collectors;
import java.util.Arrays;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class JdbcRangeForecastStore implements RangeForecastStore {
    private final JdbcTemplate jdbc;

    public JdbcRangeForecastStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void record(RecordedForecast value) {
        int added = jdbc.update("INSERT INTO range_forecasts (forecast_id, market_id, symbol, method, starts_at, ends_at,"
                        + " recorded_at, range_10, range_50, range_80, range_90, usual_10, usual_50, usual_80,"
                        + " usual_90, status, announcement_status, announcement_categories, widened_10, widened_50,"
                        + " widened_80, widened_90)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                value.forecastId(), value.marketId(), value.symbol(), value.method(), at(value.startsAt()),
                at(value.endsAt()), at(value.recordedAt()), value.values().get(0), value.values().get(1),
                value.values().get(2), value.values().get(3), value.usual().get(0), value.usual().get(1),
                value.usual().get(2), value.usual().get(3), value.status().name(),
                value.announcementStatus() == null ? null : value.announcementStatus().name(),
                value.announcementCategories().stream().map(Enum::name).collect(Collectors.joining(",")),
                widened(value, 0), widened(value, 1), widened(value, 2), widened(value, 3));
        // The first forecast stays.
        if (added == 0) return;
        value.touches().forEach(touch -> jdbc.update("INSERT INTO touch_forecasts (forecast_id, tenths_of_atr, distance,"
                        + " chance, usual_chance) VALUES (?, ?, ?, ?, ?)", value.forecastId(), touch.tenthsOfAtr(),
                touch.distance(), touch.chance(), touch.usualChance()));
    }

    @Override
    @Transactional
    public void addResult(RecordedForecast value) {
        int changed = jdbc.update("UPDATE range_forecasts SET status = ?, real_range = ?, verified_at = ?"
                        + " WHERE forecast_id = ? AND status = 'PENDING'",
                value.status().name(), value.realRange(), at(value.verifiedAt()), value.forecastId());
        if (changed == 0) return;
        value.touches().forEach(touch -> jdbc.update(
                "UPDATE touch_forecasts SET touched_up = ?, touched_down = ? WHERE forecast_id = ? AND tenths_of_atr = ?",
                touch.up(), touch.down(), value.forecastId(), touch.tenthsOfAtr()));
    }

    @Override
    public List<RecordedForecast> forecasts(UUID marketId, String method) {
        Map<UUID, List<Touch>> touches = new HashMap<>();
        jdbc.query("SELECT t.* FROM touch_forecasts t JOIN range_forecasts f ON f.forecast_id = t.forecast_id"
                        + " WHERE f.market_id = ? AND f.method = ? ORDER BY t.tenths_of_atr",
                (RowCallbackHandler) row -> touches.computeIfAbsent(row.getObject("forecast_id", UUID.class),
                        key -> new ArrayList<>()).add(new Touch(row.getInt("tenths_of_atr"), row.getBigDecimal("distance"),
                        row.getInt("chance"), row.getInt("usual_chance"), row.getObject("touched_up", Boolean.class),
                        row.getObject("touched_down", Boolean.class))), marketId, method);
        return jdbc.query("SELECT * FROM range_forecasts WHERE market_id = ? AND method = ? ORDER BY starts_at",
                (row, index) -> forecast(row, touches), marketId, method);
    }

    @Override
    public void deleteBefore(Instant limit) {
        jdbc.update("DELETE FROM range_forecasts WHERE starts_at < ?", at(limit));
    }

    private static RecordedForecast forecast(ResultSet row, Map<UUID, List<Touch>> touches) throws SQLException {
        return new RecordedForecast(row.getObject("forecast_id", UUID.class), row.getObject("market_id", UUID.class),
                row.getString("symbol"), row.getString("method"), instant(row, "starts_at"), instant(row, "ends_at"),
                instant(row, "recorded_at"),
                List.of(row.getBigDecimal("range_10"), row.getBigDecimal("range_50"), row.getBigDecimal("range_80"),
                        row.getBigDecimal("range_90")),
                List.of(row.getBigDecimal("usual_10"), row.getBigDecimal("usual_50"), row.getBigDecimal("usual_80"),
                        row.getBigDecimal("usual_90")),
                RecordedForecast.Status.valueOf(row.getString("status")), row.getBigDecimal("real_range"),
                instant(row, "verified_at"),
                touches.getOrDefault(row.getObject("forecast_id", UUID.class), List.of()),
                announcementStatus(row.getString("announcement_status")),
                categories(row.getString("announcement_categories")), widened(row));
    }

    private static BigDecimal widened(RecordedForecast value, int level) {
        return value.widened().isEmpty() ? null : value.widened().get(level);
    }

    private static List<BigDecimal> widened(ResultSet row) throws SQLException {
        BigDecimal first = row.getBigDecimal("widened_10");
        return first == null ? List.of() : List.of(first, row.getBigDecimal("widened_50"),
                row.getBigDecimal("widened_80"), row.getBigDecimal("widened_90"));
    }

    private static AnnouncementCheck.Status announcementStatus(String value) {
        return value == null ? null : AnnouncementCheck.Status.valueOf(value);
    }

    private static List<AnnouncementCheck.Category> categories(String value) {
        return value == null || value.isEmpty() ? List.of()
                : Arrays.stream(value.split(",")).map(AnnouncementCheck.Category::valueOf).toList();
    }

    private static OffsetDateTime at(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
