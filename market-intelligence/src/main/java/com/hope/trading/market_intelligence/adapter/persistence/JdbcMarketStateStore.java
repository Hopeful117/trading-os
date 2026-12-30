package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.application.states.MarketState;
import com.hope.trading.market_intelligence.application.states.MarketStateStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcMarketStateStore implements MarketStateStore {
    private final JdbcTemplate jdbc;

    public JdbcMarketStateStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(MarketState state) {
        jdbc.update("INSERT INTO market_hourly_states (market_id, observed_hour, symbol, recorded_at, bid, ask,"
                        + " trend_four_hours, trend_one_hour, announcements, minutes_to_announcement,"
                        + " currencies_not_covered) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                state.marketId(), at(state.hour()), state.symbol(), at(state.recordedAt()), state.bid(),
                state.ask(), state.trendFourHours(), state.trendOneHour(), state.announcements(),
                state.minutesToFirstAnnouncement(), state.currenciesNotCovered());
    }

    @Override
    public List<MarketState> of(UUID marketId, Instant since) {
        return jdbc.query("SELECT * FROM market_hourly_states WHERE market_id = ? AND observed_hour >= ?"
                + " ORDER BY observed_hour", (row, index) -> state(row), marketId, at(since));
    }

    private static MarketState state(ResultSet row) throws SQLException {
        return new MarketState(row.getObject("market_id", UUID.class), row.getString("symbol"),
                instant(row, "observed_hour"), instant(row, "recorded_at"), plain(row.getBigDecimal("bid")),
                plain(row.getBigDecimal("ask")), row.getObject("trend_four_hours", Integer.class),
                row.getObject("trend_one_hour", Integer.class), row.getObject("announcements", Integer.class),
                row.getObject("minutes_to_announcement", Integer.class),
                row.getObject("currencies_not_covered", Integer.class));
    }

    private static BigDecimal plain(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros();
    }

    private static OffsetDateTime at(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }
}
