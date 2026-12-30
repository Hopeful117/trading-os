package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.*;
import com.hope.trading.market_intelligence.application.capability.MarketStructureExtractor;
import com.hope.trading.market_intelligence.application.reading.MarketReading.*;
import com.hope.trading.market_intelligence.domain.marketstructure.MarketStructureResult;
import com.hope.trading.market_intelligence.domain.trendcontext.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** Reads one market on demand with the engines of the scans. It creates and stores nothing. */
@Service
public class MarketReadingService {
    private static final Logger log = LoggerFactory.getLogger(MarketReadingService.class);
    /** Enough to place a stop loss and targets. The count of the other levels is returned. */
    static final int LEVELS_PER_SIDE = 5;
    private static final Duration PRICE_TIMEOUT = Duration.ofSeconds(5);
    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    private final MarketReadingCandles candles;
    private final MarketDataClient marketData;
    private final TrendContextInputMapper mapper;
    private final TrendContextEngine engine;
    private final TrendContextProfile profile;
    private final Clock clock;

    public MarketReadingService(MarketReadingCandles candles, MarketDataClient marketData,
                                TrendContextInputMapper mapper, TrendContextEngine engine,
                                TrendContextProfile profile, Clock clock) {
        this.candles = candles;
        this.marketData = marketData;
        this.mapper = mapper;
        this.engine = engine;
        this.profile = profile;
        this.clock = clock;
    }

    public MarketReading read(UUID marketId) {
        return read(marketId, price(marketId), LEVELS_PER_SIDE);
    }

    /** The same reading, without leaving out the farther levels. */
    public MarketReading readAllLevels(UUID marketId) {
        return readAllLevels(marketId, price(marketId));
    }

    /** With a price asked for in advance. Without one, the last finished candle replaces it. */
    public MarketReading readAllLevels(UUID marketId, MarketPriceSnapshotResponse price) {
        return read(marketId, price, Integer.MAX_VALUE);
    }

    /** The prices of several markets in one request. A market without a price is absent. */
    public Map<UUID, MarketPriceSnapshotResponse> prices(List<UUID> marketIds, Duration timeoutPerMarket) {
        Map<UUID, MarketPriceSnapshotResponse> prices = new HashMap<>();
        try {
            marketData.findPriceSnapshots(new MarketPriceSnapshotRequest(marketIds, null, timeoutPerMarket, null))
                    .forEach(price -> prices.put(price.marketId(), price));
        } catch (RuntimeException exception) {
            log.warn("Market reading prices unavailable markets={} errorType={}",
                    marketIds, exception.getClass().getSimpleName());
        }
        return prices;
    }

    private MarketReading read(UUID marketId, MarketPriceSnapshotResponse snapshot, int levelsPerSide) {
        if (snapshot != null && "UNKNOWN_MARKET".equals(snapshot.status())) {
            throw new MarketReadingException("MARKET_NOT_FOUND", "Unknown market " + marketId, 404);
        }
        MarketReadingCandles.Candles read = candles.read(marketId);
        Instant now = clock.instant();
        TrendContextAssessmentInput input = input(marketId, read, now);
        TrendContextAssessment assessment = engine.assess(input, structures(input));
        int decimals = decimals(input);
        ReferencePrice price = referencePrice(snapshot, input, now);
        List<Timeframe> timeframes = new ArrayList<>();
        for (TrendContextRole role : TrendContextRole.values()) {
            TrendContextRoleSeries series = input.roleSeries().get(role);
            if (series != null) {
                timeframes.add(timeframe(series, assessment.timeframes().get(role),
                        read.failed().contains(role), price.price(), decimals, levelsPerSide));
            }
        }
        return new MarketReading(marketId, input.provider(), input.symbol(), now, price, assessment.alignment(),
                assessment.contradictions().stream()
                        .map(value -> new Contradiction(value.code(), value.message())).toList(),
                timeframes, DayAndWeekCalculator.calculate(
                read.daily(), intraday(read), price, now, decimals));
    }

    /** None when a timeframe failed: the high or the low of the day could be missing. */
    private static List<OhlcResponse> intraday(MarketReadingCandles.Candles read) {
        return read.failed().isEmpty() ? read.byRole().values().stream().flatMap(List::stream).toList() : List.of();
    }

    private TrendContextAssessmentInput input(UUID marketId, MarketReadingCandles.Candles read, Instant now) {
        Map<TrendContextRole, List<OhlcResponse>> finished = new EnumMap<>(TrendContextRole.class);
        read.byRole().forEach((role, values) -> finished.put(role, values.stream()
                .filter(value -> value.closed() && !value.closeTime().isAfter(now)).toList()));
        if (finished.values().stream().allMatch(List::isEmpty)) {
            throw unavailable("No finished candle could be read for market " + marketId);
        }
        try {
            return mapper.mapAvailable(finished, profile, now, now,
                    TrendContextRoleHistoryContextContributor.RULE_VERSION);
        } catch (IllegalArgumentException exception) {
            log.warn("Market reading candles rejected market={} message={}", marketId, exception.getMessage());
            throw unavailable("The candles of market " + marketId + " are inconsistent");
        }
    }

    private static MarketReadingException unavailable(String message) {
        return new MarketReadingException("MARKET_READING_UNAVAILABLE", message, 503);
    }

    private static Map<TrendContextRole, MarketStructureResult> structures(TrendContextAssessmentInput input) {
        Map<TrendContextRole, MarketStructureResult> structures = new EnumMap<>(TrendContextRole.class);
        input.roleSeries().forEach((role, series) ->
                structures.put(role, MarketStructureExtractor.extract(input, series)));
        return structures;
    }

    private MarketPriceSnapshotResponse price(UUID marketId) {
        return prices(List.of(marketId), PRICE_TIMEOUT).get(marketId);
    }

    /** The most recent of the received price and the last finished candle. */
    private static ReferencePrice referencePrice(MarketPriceSnapshotResponse snapshot,
                                                 TrendContextAssessmentInput input, Instant now) {
        TrendContextCandle last = input.roleSeries().values().stream()
                .flatMap(series -> series.calculationReadyCandles().stream())
                .max(Comparator.comparing(TrendContextCandle::closeTime)
                        .thenComparing(TrendContextCandle::openTime))
                .orElseThrow(() -> unavailable("No usable candle for market " + input.marketId()));
        if (snapshot != null && snapshot.occurredAt() != null
                && snapshot.occurredAt().isAfter(last.closeTime())) {
            boolean quoted = positive(snapshot.bid()) && positive(snapshot.ask());
            if (positive(snapshot.lastPrice())) {
                return new ReferencePrice(snapshot.lastPrice(), PriceSource.LAST_TRADE,
                        snapshot.bid(), snapshot.ask(), snapshot.occurredAt(), age(snapshot.occurredAt(), now));
            }
            if (quoted) {
                return new ReferencePrice(snapshot.bid().add(snapshot.ask()).divide(TWO, MathContext.DECIMAL64),
                        PriceSource.MIDDLE_OF_BID_AND_ASK, snapshot.bid(), snapshot.ask(),
                        snapshot.occurredAt(), age(snapshot.occurredAt(), now));
            }
        }
        return new ReferencePrice(last.close(), PriceSource.LAST_CLOSED_CANDLE, null, null,
                last.closeTime(), age(last.closeTime(), now));
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private static long age(Instant observedAt, Instant now) {
        return Math.max(0, Duration.between(observedAt, now).toSeconds());
    }

    private Timeframe timeframe(TrendContextRoleSeries series, TrendContextTimeframeAssessment assessment,
                                boolean failed, BigDecimal price, int decimals, int levelsPerSide) {
        int count = series.calculationReadyCandleCount();
        if (count == 0 || assessment == null) {
            return new Timeframe(series.interval(), failed ? TimeframeStatus.UNAVAILABLE : TimeframeStatus.MISSING,
                    count, null, null, null, null, null, null, null, null, null, List.of(), List.of(), 0);
        }
        BigDecimal atr = assessment.atr().available() && assessment.atr().current().signum() > 0
                ? assessment.atr().current() : null;
        List<Level> levels = assessment.levels().stream()
                .map(level -> new Level(level.type(), level.price(), level.pivotTime(), level.protectedLevel(),
                        level.price().subtract(price), inAtr(level.price().subtract(price), atr)))
                .sorted(Comparator.comparing((Level level) -> level.distance().abs())
                        .thenComparing(Level::at)).toList();
        List<Level> above = nearest(levels.stream().filter(level -> level.distance().signum() >= 0).toList(), levelsPerSide);
        List<Level> below = nearest(levels.stream().filter(level -> level.distance().signum() < 0).toList(), levelsPerSide);
        return new Timeframe(series.interval(), status(series, assessment), count,
                series.calculationReadyCandles().getLast().closeTime(),
                assessment.direction(), assessment.regime(), assessment.phase(),
                assessment.highRelation(), assessment.lowRelation(),
                average(assessment.ema(), price, atr, decimals),
                atr == null ? null : new Atr(assessment.atr().period(), round(atr, decimals),
                        assessment.atr().ratio().setScale(2, RoundingMode.HALF_UP), assessment.atr().abnormal()),
                structureBreak(assessment.structuralBreak(), series.calculationReadyCandles()), above, below,
                levels.size() - above.size() - below.size());
    }

    private TimeframeStatus status(TrendContextRoleSeries series, TrendContextTimeframeAssessment assessment) {
        if (!assessment.fresh()) return TimeframeStatus.STALE;
        return series.calculationReadyCandleCount() < profile.roles().get(series.role()).minimumEligibleCandles()
                ? TimeframeStatus.INSUFFICIENT_HISTORY : TimeframeStatus.AVAILABLE;
    }

    /** The protected level is always kept, even when nearer levels exist. */
    private static List<Level> nearest(List<Level> sorted, int count) {
        List<Level> kept = new ArrayList<>(sorted.stream().limit(count).toList());
        sorted.stream().skip(count).filter(Level::protectedLevel).forEach(kept::add);
        return List.copyOf(kept);
    }

    private static Average average(TrendEmaEvidence ema, BigDecimal price, BigDecimal atr, int decimals) {
        if (!ema.available()) return null;
        BigDecimal distance = price.subtract(ema.current());
        PricePosition position = distance.signum() > 0 ? PricePosition.ABOVE
                : distance.signum() < 0 ? PricePosition.BELOW : PricePosition.AT;
        return new Average(ema.period(), round(ema.current(), decimals), position, round(distance, decimals),
                inAtr(distance, atr), ema.slopeClassification());
    }

    /**
     * The engine looks for a return in the first candles after the break only, to judge the trend. For the trader,
     * a break is taken back as soon as any later candle closes on the other side of the level, or on it.
     */
    static StructureBreak structureBreak(StructuralBreak value, List<TrendContextCandle> candles) {
        if (value.status() == BreakStatus.NONE) return null;
        Instant at = value.candle() == null ? null : value.candle().closeTime();
        return new StructureBreak(value.status(), value.level(), at,
                value.reclaimCandle() != null || takenBack(value, at, candles));
    }

    private static boolean takenBack(StructuralBreak value, Instant at, List<TrendContextCandle> candles) {
        int brokenSide = switch (value.status()) {
            case CONFIRMED_BULLISH_BREAK -> 1;
            case CONFIRMED_BEARISH_BREAK -> -1;
            default -> 0;
        };
        return brokenSide != 0 && at != null && candles.stream().anyMatch(candle ->
                candle.closeTime().isAfter(at) && candle.close().compareTo(value.level()) != brokenSide);
    }

    private static BigDecimal inAtr(BigDecimal distance, BigDecimal atr) {
        return atr == null ? null : distance.divide(atr, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal round(BigDecimal value, int decimals) {
        return value.setScale(decimals, RoundingMode.HALF_UP);
    }

    /** Calculated values keep one decimal more than the prices of the market. */
    private static int decimals(TrendContextAssessmentInput input) {
        return 1 + input.roleSeries().values().stream()
                .flatMap(series -> series.calculationReadyCandles().stream())
                .mapToInt(candle -> Math.max(0, candle.close().stripTrailingZeros().scale())).max().orElse(0);
    }
}
