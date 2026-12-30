package com.hope.trading.market_data.repository;

import com.hope.trading.market_data.model.HourlySpread;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class HourlySpreadRepository {
    private final JdbcTemplate jdbc;

    public HourlySpreadRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The other providers are left out: their prices are not those of the account. */
    public List<UUID> cTraderMarkets() {
        return jdbc.queryForList("SELECT market_id FROM markets WHERE provider = 'CTRADER' ORDER BY market_id", UUID.class);
    }

    public Optional<Instant> lastHour(UUID marketId) {
        return moment("SELECT MAX(hour_start) FROM hourly_spreads WHERE market_id = ?", marketId);
    }

    public Optional<Instant> firstPriceFrom(UUID marketId, Instant from) {
        return moment("SELECT MIN(effective_at) FROM price_observations WHERE market_id = ? AND effective_at >= ?",
                marketId, time(from));
    }

    public List<HourlySpread.Quote> quotes(UUID marketId, Instant from, Instant to) {
        return jdbc.query("""
                        SELECT effective_at, bid, ask FROM price_observations
                        WHERE market_id = ? AND effective_at >= ? AND effective_at < ?
                        ORDER BY effective_at, captured_at, observation_id
                        """,
                (row, number) -> new HourlySpread.Quote(instant(row, 1), row.getBigDecimal(2), row.getBigDecimal(3)),
                marketId, time(from), time(to));
    }

    public void save(UUID marketId, HourlySpread spread) {
        jdbc.update("""
                        INSERT INTO hourly_spreads (market_id, hour_start, average_spread, maximum_spread, measured_minutes)
                        VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                        """, marketId, time(spread.hourStart()), spread.average(), spread.maximum(),
                spread.measuredMinutes());
    }

    public List<HourlySpread> since(UUID marketId, Instant from) {
        return jdbc.query("""
                        SELECT hour_start, average_spread, maximum_spread, measured_minutes FROM hourly_spreads
                        WHERE market_id = ? AND hour_start >= ? ORDER BY hour_start
                        """,
                (row, number) -> new HourlySpread(instant(row, 1), row.getBigDecimal(2), row.getBigDecimal(3),
                        row.getInt(4)), marketId, time(from));
    }

    private Optional<Instant> moment(String sql, Object... values) {
        return Optional.ofNullable(jdbc.queryForObject(sql, OffsetDateTime.class, values)).map(OffsetDateTime::toInstant);
    }

    private static Instant instant(ResultSet row, int column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }

    private static OffsetDateTime time(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }
}
