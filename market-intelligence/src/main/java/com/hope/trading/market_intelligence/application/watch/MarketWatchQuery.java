package com.hope.trading.market_intelligence.application.watch;

import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.watch.MarketWatch.*;
import com.hope.trading.market_intelligence.config.MarketWatchProperties;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** Reads what the watch kept. It never starts a reading of the markets. */
@Service
public class MarketWatchQuery {
    static final int MAX_NEW = 50;
    static final int MAX_PERIODS = 10;
    /** A reading that is being kept right now belongs to the next question. */
    static final Duration MARGIN = Duration.ofSeconds(5);
    private static final Duration DEFAULT_PERIOD = Duration.ofHours(24);

    private final MarketWatchStore store;
    private final MarketWatchProperties properties;
    private final Clock clock;

    public MarketWatchQuery(MarketWatchStore store, MarketWatchProperties properties, Clock clock) {
        this.store = store;
        this.properties = properties;
        this.clock = clock;
    }

    public MarketWatch read(Instant since) {
        Instant now = clock.instant();
        Instant until = now.minus(MARGIN);
        if (since != null && since.isAfter(now)) {
            throw new MarketReadingException("WATCH_START_IN_THE_FUTURE", "The start of the period is in the future", 422);
        }
        Instant oldest = until.minus(MarketWatchService.RETENTION);
        Instant from = since == null ? until.minus(DEFAULT_PERIOD) : since.isBefore(oldest) ? oldest : since;
        List<Market> markets = new ArrayList<>();
        List<Situation> appeared = new ArrayList<>();
        List<Situation> present = new ArrayList<>();
        for (String symbol : properties.markets()) {
            // The readings before the period say if it starts with a hole.
            List<WatchReading> readings = store.readings(properties.provider(), symbol, oldest);
            UUID marketId = readings.stream().map(WatchReading::marketId).filter(Objects::nonNull)
                    .reduce((older, newer) -> newer).orElse(null);
            markets.add(market(symbol, marketId, readings, from, until));
            if (marketId == null) continue;
            for (WatchedSituation value : store.openOrSeenSince(marketId, from)) {
                if (value.appearedAt().isAfter(until)) continue;
                if (!value.startingPoint() && value.appearedAt().isAfter(from)) {
                    appeared.add(situation(symbol, value));
                } else if (value.endedAt() == null) {
                    present.add(situation(symbol, value));
                }
            }
        }
        appeared.sort(Comparator.comparing(Situation::appearedAt).reversed());
        List<Situation> kept = appeared.stream().limit(MAX_NEW).toList();
        return new MarketWatch(properties.enabled(), from, until,
                new Rules(properties.interval().toMinutes(), MarketWatchService.RETURN_PAUSE.toHours(), false),
                markets, kept, appeared.size() - kept.size(), present);
    }

    private Market market(String symbol, UUID marketId, List<WatchReading> readings, Instant from, Instant until) {
        // One reading left out is already a hole. The half interval covers the time that a reading takes.
        Duration limit = properties.interval().multipliedBy(3).dividedBy(2);
        List<Instant> full = readings.stream().filter(reading -> reading.problem() == null)
                .map(WatchReading::readAt).toList();
        List<Instant> marks = new ArrayList<>(full);
        marks.add(until);
        List<NotWatched> periods = new ArrayList<>();
        Instant previous = null;
        for (Instant mark : marks) {
            boolean hole = previous == null || Duration.between(previous, mark).compareTo(limit) > 0;
            Instant start = previous == null || previous.isBefore(from) ? from : previous;
            if (hole && mark.isAfter(start)) periods.add(notWatched(readings, start, mark));
            previous = mark;
        }
        int leftOut = Math.max(0, periods.size() - MAX_PERIODS);
        return new Market(marketId, symbol, full.isEmpty() ? null : full.getLast(),
                List.copyOf(periods.subList(leftOut, periods.size())), leftOut);
    }

    private static NotWatched notWatched(List<WatchReading> readings, Instant from, Instant until) {
        Set<WatchReading.Problem> reasons = EnumSet.noneOf(WatchReading.Problem.class);
        Set<String> timeframes = new TreeSet<>();
        readings.stream().filter(reading -> reading.problem() != null && !reading.readAt().isBefore(from)
                && !reading.readAt().isAfter(until)).forEach(reading -> {
            reasons.add(reading.problem());
            timeframes.addAll(reading.unusableIntervals());
        });
        return new NotWatched(from, until, reasons, timeframes);
    }

    private static Situation situation(String symbol, WatchedSituation value) {
        return new Situation(value.marketId(), symbol, value.type(), value.intervals(), value.direction(),
                plain(value.levelPrice()), value.levelType(), value.levelAt(), plain(value.price()),
                value.absentAt(), value.appearedAt(), value.lastSeenAt(), value.endedAt());
    }

    /** The database adds zeros. */
    private static BigDecimal plain(BigDecimal value) {
        if (value == null) return null;
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
