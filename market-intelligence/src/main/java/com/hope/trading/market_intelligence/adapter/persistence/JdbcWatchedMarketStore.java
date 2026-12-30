package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.application.watch.WatchedMarketStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Repository
public class JdbcWatchedMarketStore implements WatchedMarketStore {
    private final JdbcTemplate jdbc;

    public JdbcWatchedMarketStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public List<WatchedMarketEntry> list(String provider) {
        return jdbc.query("SELECT symbol, added_at FROM market_watch_markets WHERE provider = ?"
                + " ORDER BY added_at, symbol", (row, index) -> new WatchedMarketEntry(row.getString("symbol"),
                row.getObject("added_at", OffsetDateTime.class).toInstant()), provider);
    }

    @Override
    @Transactional
    public void create(String provider, List<String> symbols, Instant now) {
        if (createList(provider, now)) symbols.forEach(symbol -> insert(provider, symbol, now));
    }

    @Override
    @Transactional
    public boolean add(String provider, String symbol, int maximum, Instant now) {
        createList(provider, now);
        // One change at a time, so that two requests cannot go over the maximum together.
        jdbc.queryForObject("SELECT provider FROM market_watch_lists WHERE provider = ? FOR UPDATE", String.class,
                provider);
        List<String> symbols = jdbc.queryForList("SELECT symbol FROM market_watch_markets WHERE provider = ?",
                String.class, provider);
        if (symbols.contains(symbol)) return true;
        if (symbols.size() >= maximum) return false;
        insert(provider, symbol, now);
        return true;
    }

    @Override
    @Transactional
    public void remove(String provider, String symbol) {
        jdbc.update("DELETE FROM market_watch_markets WHERE provider = ? AND symbol = ?", provider, symbol);
    }

    private boolean createList(String provider, Instant now) {
        return jdbc.update("INSERT INTO market_watch_lists (provider, created_at) VALUES (?, ?)"
                + " ON CONFLICT DO NOTHING", provider, at(now)) == 1;
    }

    private void insert(String provider, String symbol, Instant now) {
        jdbc.update("INSERT INTO market_watch_markets (provider, symbol, added_at) VALUES (?, ?, ?)", provider, symbol,
                at(now));
    }

    private static OffsetDateTime at(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
