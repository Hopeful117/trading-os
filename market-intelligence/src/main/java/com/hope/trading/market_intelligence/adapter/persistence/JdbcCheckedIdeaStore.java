package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.application.ideas.CheckedIdea;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdeaStore;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
public class JdbcCheckedIdeaStore implements CheckedIdeaStore {
    private final JdbcTemplate jdbc;

    public JdbcCheckedIdeaStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(CheckedIdea idea) {
        jdbc.update("INSERT INTO checked_trade_ideas (idea_id, owner_user_id, origin, market_id, provider, symbol,"
                        + " checked_at, ends_at, direction, entry_type, entry_price, stop_loss, targets, spread,"
                        + " usual_spread_ahead) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                idea.ideaId(), idea.ownerId(), idea.origin().name(), idea.marketId(), idea.provider(), idea.symbol(),
                at(idea.checkedAt()), at(idea.endsAt()), idea.direction().name(), idea.entryType().name(),
                idea.entryPrice(), idea.stopLoss(),
                idea.targets().stream().map(BigDecimal::toPlainString).collect(Collectors.joining(",")),
                idea.spread(), idea.usualSpreadAhead());
    }

    @Override
    public List<CheckedIdea> waiting(Instant endedBy, int limit) {
        return jdbc.query("SELECT * FROM checked_trade_ideas WHERE outcome IS NULL AND ends_at <= ?"
                + " ORDER BY ends_at, idea_id LIMIT ?", (row, index) -> idea(row), at(endedBy), limit);
    }

    @Override
    public void finish(UUID ideaId, CheckedIdea.Result result, Instant measuredAt) {
        jdbc.update("UPDATE checked_trade_ideas SET outcome = ?, reason = ?, result_r = ?, entered_at = ?,"
                        + " closed_at = ?, measured_at = ? WHERE idea_id = ? AND outcome IS NULL",
                result.outcome().name(), result.reason() == null ? null : result.reason().name(), result.r(),
                at(result.enteredAt()), at(result.closedAt()), at(measuredAt), ideaId);
    }

    @Override
    public List<CheckedIdea> of(UUID ownerId, Instant since) {
        return jdbc.query("SELECT * FROM checked_trade_ideas WHERE owner_user_id = ? AND checked_at >= ?"
                + " ORDER BY checked_at, idea_id", (row, index) -> idea(row), ownerId, at(since));
    }

    private static CheckedIdea idea(ResultSet row) throws SQLException {
        String outcome = row.getString("outcome");
        String reason = row.getString("reason");
        return new CheckedIdea(row.getObject("idea_id", UUID.class), row.getObject("owner_user_id", UUID.class),
                CheckedIdea.Origin.valueOf(row.getString("origin")), row.getObject("market_id", UUID.class),
                row.getString("provider"), row.getString("symbol"), instant(row, "checked_at"),
                instant(row, "ends_at"), TradeDirection.valueOf(row.getString("direction")),
                EntryType.valueOf(row.getString("entry_type")), plain(row.getBigDecimal("entry_price")),
                plain(row.getBigDecimal("stop_loss")),
                Arrays.stream(row.getString("targets").split(",")).map(BigDecimal::new).toList(),
                plain(row.getBigDecimal("spread")), plain(row.getBigDecimal("usual_spread_ahead")),
                outcome == null ? null : new CheckedIdea.Result(CheckedIdea.Outcome.valueOf(outcome),
                        reason == null ? null : CheckedIdea.Reason.valueOf(reason), plain(row.getBigDecimal("result_r")),
                        instant(row, "entered_at"), instant(row, "closed_at")));
    }

    /** The database adds zeros. */
    private static BigDecimal plain(BigDecimal value) {
        if (value == null) return null;
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    private static OffsetDateTime at(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
