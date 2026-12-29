package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketPriceSnapshotResponse;
import com.hope.trading.market_intelligence.application.reading.MarketComparison.*;
import com.hope.trading.market_intelligence.application.reading.MarketReading.Timeframe;
import com.hope.trading.market_intelligence.application.reading.MarketReading.TimeframeStatus;
import com.hope.trading.market_intelligence.domain.trendcontext.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/** Reads several markets and says which ones are in a known situation, and why. It creates and stores nothing. */
@Service
public class MarketComparisonService {
    private static final Logger log = LoggerFactory.getLogger(MarketComparisonService.class);
    static final int MAX_MARKETS = 10;
    /** A choice to sort what to look at. It was not measured on past results. */
    static final BigDecimal NEAR_LEVEL_IN_ATR = new BigDecimal("0.5");
    /** Also a choice: the day has already covered the range of a usual day. */
    static final BigDecimal USUAL_RANGE_USED = BigDecimal.valueOf(100);
    private static final String DAY = "ONE_DAY";
    private static final String WEEK = "ONE_WEEK";
    private static final Duration TIME_LIMIT = Duration.ofSeconds(25);
    private static final Duration PRICES_LIMIT = Duration.ofSeconds(6);
    private static final Duration PRICE_TIMEOUT = Duration.ofSeconds(2);

    private final MarketReadingService readings;
    private final TrendContextProfile profile;
    private final Clock clock;
    private final Duration timeLimit;

    @Autowired
    public MarketComparisonService(MarketReadingService readings, TrendContextProfile profile, Clock clock) {
        this(readings, profile, clock, TIME_LIMIT);
    }

    MarketComparisonService(MarketReadingService readings, TrendContextProfile profile, Clock clock,
                            Duration timeLimit) {
        this.readings = readings;
        this.profile = profile;
        this.clock = clock;
        this.timeLimit = timeLimit;
    }

    private record Outcome(MarketReading reading, NotReadReason failure) { }

    public MarketComparison compare(List<UUID> requested) {
        List<UUID> marketIds = requested.stream().distinct().toList();
        if (marketIds.isEmpty() || marketIds.size() > MAX_MARKETS) {
            throw new IllegalArgumentException("Between 1 and " + MAX_MARKETS + " markets are required");
        }
        Map<UUID, Outcome> outcomes = readInTime(marketIds);
        List<Market> withSituation = new ArrayList<>();
        List<Market> withoutSituation = new ArrayList<>();
        List<NotRead> notRead = new ArrayList<>();
        for (UUID marketId : marketIds) {
            Outcome outcome = outcomes.get(marketId);
            if (outcome == null) {
                notRead.add(new NotRead(marketId, NotReadReason.TIME_LIMIT));
            } else if (outcome.failure() != null) {
                notRead.add(new NotRead(marketId, outcome.failure()));
            } else {
                Market market = market(outcome.reading());
                (market.situations().isEmpty() ? withoutSituation : withSituation).add(market);
            }
        }
        return new MarketComparison(clock.instant(), new Rules(NEAR_LEVEL_IN_ATR, USUAL_RANGE_USED, false),
                withSituation, withoutSituation, notRead);
    }

    /**
     * One market for the regular watch (Story 0280), with the same rules and without a time limit, because nobody
     * waits. The intervals are those whose candles are old or missing: nothing can be concluded from them.
     */
    public record WatchedMarket(Market market, Set<String> unusableIntervals, String biasInterval,
                                String setupInterval, NotReadReason failure) {
        public boolean trendTimeframesUnusable() {
            return unusableIntervals.contains(biasInterval) && unusableIntervals.contains(setupInterval);
        }

        /** The distance to a level is measured with the ATR of the setup timeframe. */
        public Set<String> neededIntervals(SituationType type, List<String> intervals) {
            Set<String> needed = new HashSet<>();
            intervals.forEach(interval -> needed.add(WEEK.equals(interval) ? DAY : interval));
            if (type == SituationType.NEAR_LEVEL || type == SituationType.NEAR_DAY_OR_WEEK_LEVEL) {
                needed.add(setupInterval);
            }
            return needed;
        }
    }

    public WatchedMarket readForWatch(UUID marketId) {
        String bias = interval(TrendContextRole.BIAS);
        String setup = interval(TrendContextRole.SETUP);
        Outcome outcome = read(marketId, prices(List.of(marketId)).get(marketId));
        if (outcome.failure() != null) return new WatchedMarket(null, Set.of(), bias, setup, outcome.failure());
        MarketReading reading = outcome.reading();
        Set<String> unusable = new HashSet<>();
        for (TrendContextRole role : List.of(TrendContextRole.BIAS, TrendContextRole.SETUP)) {
            Timeframe timeframe = timeframe(reading, role);
            if (timeframe == null || timeframe.status() != TimeframeStatus.AVAILABLE) unusable.add(interval(role));
            // Without the ATR, a near level cannot be recognised.
            else if (role == TrendContextRole.SETUP && timeframe.atr() == null) unusable.add(interval(role));
        }
        if (reading.dayAndWeek().status() != TimeframeStatus.AVAILABLE) unusable.add(DAY);
        return new WatchedMarket(market(reading), Set.copyOf(unusable), bias, setup, null);
    }

    private String interval(TrendContextRole role) {
        return profile.roles().get(role).interval();
    }

    /**
     * One market after the other, to respect the request limit of the provider. After the time limit, the market
     * being read is finished in the background: its candles are kept, so the next call does not ask for them again.
     */
    private Map<UUID, Outcome> readInTime(List<UUID> marketIds) {
        Map<UUID, Outcome> outcomes = new ConcurrentHashMap<>();
        AtomicBoolean stopped = new AtomicBoolean();
        CountDownLatch finished = new CountDownLatch(1);
        Thread.ofVirtual().name("market-comparison").start(() -> {
            try {
                Map<UUID, MarketPriceSnapshotResponse> prices = prices(marketIds);
                for (UUID marketId : marketIds) {
                    if (stopped.get()) return;
                    outcomes.put(marketId, read(marketId, prices.get(marketId)));
                }
            } finally {
                finished.countDown();
            }
        });
        try {
            if (!finished.await(timeLimit.toMillis(), TimeUnit.MILLISECONDS)) {
                log.info("Market comparison stopped at its time limit read={} requested={}",
                        outcomes.size(), marketIds.size());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            stopped.set(true);
        }
        return Map.copyOf(outcomes);
    }

    /** One market without a quote must not delay the others: the last finished candle then gives the price. */
    private Map<UUID, MarketPriceSnapshotResponse> prices(List<UUID> marketIds) {
        CompletableFuture<Map<UUID, MarketPriceSnapshotResponse>> prices = new CompletableFuture<>();
        Thread.ofVirtual().name("market-comparison-prices").start(() -> {
            try {
                prices.complete(readings.prices(marketIds, PRICE_TIMEOUT));
            } catch (RuntimeException exception) {
                prices.completeExceptionally(exception);
            }
        });
        return prices.completeOnTimeout(Map.of(), PRICES_LIMIT.toMillis(), TimeUnit.MILLISECONDS)
                .exceptionally(failure -> Map.of()).join();
    }

    private Outcome read(UUID marketId, MarketPriceSnapshotResponse price) {
        try {
            MarketReading reading = readings.readAllLevels(marketId, price);
            // The rules need one of these two timeframes. The shortest one alone cannot say that nothing stands out.
            boolean usable = Stream.of(TrendContextRole.BIAS, TrendContextRole.SETUP)
                    .map(role -> timeframe(reading, role))
                    .anyMatch(timeframe -> timeframe != null && timeframe.candles() > 0);
            return usable ? new Outcome(reading, null) : new Outcome(null, NotReadReason.CANDLES_UNAVAILABLE);
        } catch (RuntimeException exception) {
            boolean unknown = exception instanceof MarketReadingException refusal && refusal.status() == 404;
            log.warn("Market comparison could not read market={} errorType={} message={}",
                    marketId, exception.getClass().getSimpleName(), exception.getMessage());
            return new Outcome(null, unknown ? NotReadReason.UNKNOWN_MARKET : NotReadReason.CANDLES_UNAVAILABLE);
        }
    }

    private Market market(MarketReading reading) {
        MarketReading.ReferencePrice price = reading.referencePrice();
        return new Market(reading.marketId(), reading.provider(), reading.symbol(),
                new Price(price.price(), price.source(), price.ageSeconds()),
                reading.timeframes().stream().filter(timeframe -> timeframe.direction() != null)
                        .map(timeframe -> new Trend(timeframe.interval(), timeframe.direction(), timeframe.phase()))
                        .toList(),
                situations(timeframe(reading, TrendContextRole.BIAS), timeframe(reading, TrendContextRole.SETUP),
                        price.price(), reading.dayAndWeek()),
                warnings(reading));
    }

    private Timeframe timeframe(MarketReading reading, TrendContextRole role) {
        TrendContextRoleDefinition definition = profile.roles().get(role);
        return definition == null ? null : reading.timeframes().stream()
                .filter(timeframe -> timeframe.interval().equals(definition.interval())).findFirst().orElse(null);
    }

    private static List<Situation> situations(Timeframe bias, Timeframe setup, BigDecimal price,
                                              DayAndWeek dayAndWeek) {
        List<Situation> situations = new ArrayList<>();
        BigDecimal atr = setup == null || setup.atr() == null || setup.atr().value().signum() == 0
                ? null : setup.atr().value();
        if (bias != null && setup != null && bias.direction() == setup.direction()
                && (bias.direction() == TrendDirection.UP || bias.direction() == TrendDirection.DOWN)) {
            situations.add(new Situation(setup.phase() == TrendPhase.PULLBACK
                    ? SituationType.PULLBACK_IN_TREND : SituationType.ALIGNED_TREND,
                    List.of(bias.interval(), setup.interval()), bias.direction(), null));
        }
        for (Timeframe timeframe : Arrays.asList(bias, setup)) {
            if (timeframe == null) continue;
            nearLevel(timeframe, atr).ifPresent(situations::add);
            structureBreak(timeframe, price, atr).ifPresent(situations::add);
        }
        nearDayOrWeekLevel(dayAndWeek, price, atr).ifPresent(situations::add);
        return situations;
    }

    /** The nearest high or low of the previous day or week, when the price is close enough. */
    private static Optional<Situation> nearDayOrWeekLevel(DayAndWeek dayAndWeek, BigDecimal price, BigDecimal atr) {
        if (atr == null) return Optional.empty();
        return dayAndWeek.references().stream()
                .min(Comparator.comparing((DayAndWeek.Reference value) -> value.price().subtract(price).abs())
                        .thenComparing(DayAndWeek.Reference::type))
                .filter(value -> value.price().subtract(price).abs()
                        .compareTo(atr.multiply(NEAR_LEVEL_IN_ATR)) <= 0)
                .map(value -> {
                    BigDecimal distance = value.price().subtract(price);
                    boolean day = value.type() == DayAndWeek.ReferenceType.PREVIOUS_DAY_HIGH
                            || value.type() == DayAndWeek.ReferenceType.PREVIOUS_DAY_LOW;
                    boolean high = value.type() == DayAndWeek.ReferenceType.PREVIOUS_DAY_HIGH
                            || value.type() == DayAndWeek.ReferenceType.PREVIOUS_WEEK_HIGH;
                    return new Situation(SituationType.NEAR_DAY_OR_WEEK_LEVEL, List.of(day ? DAY : WEEK), null,
                            new Level(value.price(), high ? SwingType.HIGH : SwingType.LOW, value.periodStart(),
                                    distance, inAtr(distance, atr)));
                });
    }

    /** The nearest level of the timeframe, when the price is close enough. */
    private static Optional<Situation> nearLevel(Timeframe timeframe, BigDecimal atr) {
        if (atr == null) return Optional.empty();
        return Stream.concat(timeframe.levelsAbove().stream(), timeframe.levelsBelow().stream())
                .min(Comparator.comparing((MarketReading.Level level) -> level.distance().abs())
                        .thenComparing(MarketReading.Level::at))
                .filter(level -> level.distance().abs().compareTo(atr.multiply(NEAR_LEVEL_IN_ATR)) <= 0)
                .map(level -> new Situation(SituationType.NEAR_LEVEL, List.of(timeframe.interval()), null,
                        new Level(level.price(), level.type(), level.at(), level.distance(),
                                inAtr(level.distance(), atr))));
    }

    private static Optional<Situation> structureBreak(Timeframe timeframe, BigDecimal price, BigDecimal atr) {
        MarketReading.StructureBreak found = timeframe.structureBreak();
        if (found == null || found.reclaimed() || found.level() == null) return Optional.empty();
        boolean up = found.status() == BreakStatus.CONFIRMED_BULLISH_BREAK;
        if (!up && found.status() != BreakStatus.CONFIRMED_BEARISH_BREAK) return Optional.empty();
        BigDecimal distance = found.level().subtract(price);
        return Optional.of(new Situation(SituationType.STRUCTURE_BREAK, List.of(timeframe.interval()),
                up ? TrendDirection.UP : TrendDirection.DOWN,
                new Level(found.level(), up ? SwingType.HIGH : SwingType.LOW, found.at(), distance,
                        inAtr(distance, atr))));
    }

    private static List<Warning> warnings(MarketReading reading) {
        List<Warning> warnings = new ArrayList<>();
        for (Timeframe timeframe : reading.timeframes()) {
            data(timeframe.status(), timeframe.interval()).ifPresent(warnings::add);
            if (timeframe.phase() == TrendPhase.EXTENDED) {
                warnings.add(new Warning(WarningType.EXTENDED_MOVE, timeframe.interval()));
            }
            if (timeframe.atr() != null && timeframe.atr().abnormal()) {
                warnings.add(new Warning(WarningType.ABNORMAL_ATR, timeframe.interval()));
            }
        }
        data(reading.dayAndWeek().status(), DAY).ifPresent(warnings::add);
        BigDecimal used = reading.dayAndWeek().usualRangeUsedPercent();
        if (used != null && used.compareTo(USUAL_RANGE_USED) >= 0) {
            warnings.add(new Warning(WarningType.USUAL_DAILY_RANGE_USED, DAY));
        }
        if (!reading.contradictions().isEmpty() || reading.alignment() == TrendTimeframeAlignment.CONFLICTING
                || reading.alignment() == TrendTimeframeAlignment.TRIGGER_CONTRADICTION) {
            warnings.add(new Warning(WarningType.TIMEFRAMES_DISAGREE, null));
        }
        return warnings;
    }

    private static Optional<Warning> data(TimeframeStatus status, String interval) {
        return switch (status) {
            case AVAILABLE -> Optional.empty();
            case STALE -> Optional.of(new Warning(WarningType.OLD_DATA, interval));
            default -> Optional.of(new Warning(WarningType.MISSING_DATA, interval));
        };
    }

    private static BigDecimal inAtr(BigDecimal distance, BigDecimal atr) {
        return atr == null ? null : distance.divide(atr, 2, RoundingMode.HALF_UP);
    }
}
