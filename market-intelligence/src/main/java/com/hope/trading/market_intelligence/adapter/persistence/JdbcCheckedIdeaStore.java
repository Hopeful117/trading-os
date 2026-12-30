package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.application.ideas.CheckedIdea;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdeaStore;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        CheckedIdea.Proposal proposal = idea.proposal();
        jdbc.update("INSERT INTO checked_trade_ideas (idea_id, owner_user_id, origin, market_id, provider, symbol,"
                        + " checked_at, ends_at, direction, entry_type, entry_price, stop_loss, targets, spread,"
                        + " usual_spread_ahead, rule_name, decided_at, facts)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                idea.ideaId(), idea.ownerId(), idea.origin().name(), idea.marketId(), idea.provider(), idea.symbol(),
                at(idea.checkedAt()), at(idea.endsAt()), idea.direction().name(), idea.entryType().name(),
                idea.entryPrice(), idea.stopLoss(),
                idea.targets().stream().map(BigDecimal::toPlainString).collect(Collectors.joining(",")),
                idea.spread(), idea.usualSpreadAhead(), proposal == null ? null : proposal.rule(),
                proposal == null ? null : at(proposal.decidedAt()),
                proposal == null ? null : proposal.facts().entrySet().stream()
                        .map(fact -> fact.getKey() + "=" + fact.getValue().toPlainString())
                        .collect(Collectors.joining(",")));
    }

    @Override
    public boolean propose(CheckedIdea idea) {
        Integer known = jdbc.queryForObject("SELECT COUNT(*) FROM checked_trade_ideas WHERE rule_name = ?"
                        + " AND market_id = ? AND decided_at = ?", Integer.class, idea.proposal().rule(),
                idea.marketId(), at(idea.proposal().decidedAt()));
        if (known != null && known > 0) return false;
        try {
            add(idea);
            return true;
        } catch (DuplicateKeyException exception) {
            return false;
        }
    }

    @Override
    public List<CheckedIdea> openProposals(String rule, UUID marketId) {
        return jdbc.query("SELECT * FROM checked_trade_ideas WHERE rule_name = ? AND market_id = ? AND outcome IS NULL"
                + " ORDER BY decided_at", (row, index) -> idea(row), rule, marketId);
    }

    @Override
    public List<CheckedIdea> proposals(String rule) {
        return jdbc.query("SELECT * FROM checked_trade_ideas WHERE rule_name = ? ORDER BY decided_at, idea_id",
                (row, index) -> idea(row), rule);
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

    @Override
    public List<CheckedIdea> find(UUID ownerId, Collection<UUID> ideaIds) {
        if (ideaIds.isEmpty()) return List.of();
        List<Object> values = new ArrayList<>(ideaIds);
        values.add(ownerId);
        return jdbc.query("SELECT * FROM checked_trade_ideas WHERE idea_id IN ("
                + String.join(",", Collections.nCopies(ideaIds.size(), "?"))
                + ") AND (owner_user_id = ? OR owner_user_id IS NULL) ORDER BY checked_at, idea_id",
                (row, index) -> idea(row), values.toArray());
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
                        instant(row, "entered_at"), instant(row, "closed_at")), proposal(row));
    }

    private static CheckedIdea.Proposal proposal(ResultSet row) throws SQLException {
        String rule = row.getString("rule_name");
        if (rule == null) return null;
        Map<String, BigDecimal> facts = new LinkedHashMap<>();
        for (String fact : row.getString("facts").split(",")) {
            int equals = fact.indexOf('=');
            facts.put(fact.substring(0, equals), new BigDecimal(fact.substring(equals + 1)));
        }
        return new CheckedIdea.Proposal(rule, instant(row, "decided_at"), facts);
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
