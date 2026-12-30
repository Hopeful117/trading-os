package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.application.reading.MarketComparison.SituationType;
import com.hope.trading.market_intelligence.application.watch.MarketWatchStore;
import com.hope.trading.market_intelligence.application.watch.WatchReading;
import com.hope.trading.market_intelligence.application.watch.WatchedSituation;
import com.hope.trading.market_intelligence.domain.trendcontext.SwingType;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendDirection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

@Repository
public class JdbcMarketWatchStore implements MarketWatchStore {
    private final JdbcTemplate jdbc;

    public JdbcMarketWatchStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public List<WatchedSituation> openOrSeenSince(UUID marketId, Instant since) {
        return jdbc.query("SELECT * FROM market_watch_situations"
                + " WHERE market_id = ? AND (ended_at IS NULL OR last_seen_at >= ?)"
                + " ORDER BY appeared_at, identity", (row, index) -> situation(row), marketId, at(since));
    }

    @Override
    @Transactional(readOnly = true)
    public List<WatchReading> readings(String provider, String symbol, Instant since) {
        return jdbc.query("SELECT * FROM market_watch_readings WHERE provider = ? AND symbol = ? AND read_at >= ?"
                + " ORDER BY read_at", (row, index) -> reading(row), provider, symbol, at(since));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WatchReading> lastReading(String provider, String symbol, boolean full) {
        List<WatchReading> found = full
                ? jdbc.query("SELECT * FROM market_watch_readings WHERE provider = ? AND symbol = ?"
                        + " AND problem IS NULL ORDER BY read_at DESC LIMIT 1",
                        (row, index) -> reading(row), provider, symbol)
                : jdbc.query("SELECT * FROM market_watch_readings WHERE provider = ? AND symbol = ?"
                        + " ORDER BY read_at DESC LIMIT 1", (row, index) -> reading(row), provider, symbol);
        return found.stream().findFirst();
    }

    @Override
    @Transactional
    public void save(String provider, WatchReading reading, List<WatchedSituation> situations) {
        for (WatchedSituation value : situations) {
            int updated = jdbc.update("UPDATE market_watch_situations SET last_seen_at = ?, ended_at = ?"
                    + " WHERE situation_id = ?", at(value.lastSeenAt()), at(value.endedAt()), value.situationId());
            if (updated == 0) {
                jdbc.update("INSERT INTO market_watch_situations (situation_id, market_id, identity, situation_type,"
                                + " intervals, direction, level_price, level_type, level_at, price, starting_point,"
                                + " absent_at, appeared_at, last_seen_at, ended_at)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        value.situationId(), value.marketId(), value.identity(), value.type().name(),
                        String.join(",", value.intervals()), name(value.direction()), value.levelPrice(),
                        name(value.levelType()), at(value.levelAt()), value.price(), value.startingPoint(),
                        at(value.absentAt()), at(value.appearedAt()), at(value.lastSeenAt()), at(value.endedAt()));
            }
        }
        jdbc.update("INSERT INTO market_watch_readings (reading_id, provider, symbol, market_id, read_at, problem,"
                        + " unusable_intervals) VALUES (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), provider, reading.symbol(), reading.marketId(), at(reading.readAt()),
                name(reading.problem()), String.join(",", new TreeSet<>(reading.unusableIntervals())));
    }

    @Override
    @Transactional
    public void deleteBefore(Instant limit) {
        jdbc.update("DELETE FROM market_watch_situations WHERE last_seen_at < ?", at(limit));
        jdbc.update("DELETE FROM market_watch_readings WHERE read_at < ?", at(limit));
    }

    private static WatchedSituation situation(ResultSet row) throws SQLException {
        return new WatchedSituation(row.getObject("situation_id", UUID.class), row.getObject("market_id", UUID.class),
                row.getString("identity"), SituationType.valueOf(row.getString("situation_type")),
                list(row.getString("intervals")), value(TrendDirection.class, row.getString("direction")),
                row.getBigDecimal("level_price"), value(SwingType.class, row.getString("level_type")),
                instant(row, "level_at"), row.getBigDecimal("price"), row.getBoolean("starting_point"),
                instant(row, "absent_at"), instant(row, "appeared_at"), instant(row, "last_seen_at"),
                instant(row, "ended_at"));
    }

    private static WatchReading reading(ResultSet row) throws SQLException {
        return new WatchReading(row.getString("symbol"), row.getObject("market_id", UUID.class),
                instant(row, "read_at"), value(WatchReading.Problem.class, row.getString("problem")),
                Set.copyOf(list(row.getString("unusable_intervals"))));
    }

    private static List<String> list(String text) {
        return text.isEmpty() ? List.of() : List.of(text.split(","));
    }

    private static <E extends Enum<E>> E value(Class<E> type, String name) {
        return name == null ? null : Enum.valueOf(type, name);
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static OffsetDateTime at(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
