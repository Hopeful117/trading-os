package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.adapter.marketdata.LiveOhlcEvidenceSource;
import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import com.hope.trading.market_intelligence.application.forecast.RangeForecast.*;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import feign.FeignException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/** Gives the forecast of one market with its verified results (Story 0291). It never enters a risk decision. */
@Service
public class RangeForecastService {
    private static final Logger log = LoggerFactory.getLogger(RangeForecastService.class);
    static final int NEEDED_TO_CONCLUDE = 100;
    private static final String INTERVAL = "ONE_HOUR";
    private static final Duration HOUR = Duration.ofHours(1);
    /** The provider can publish the last candle a little late. */
    private static final Duration PUBLICATION_DELAY = Duration.ofMinutes(5);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final LiveOhlcEvidenceSource source;
    private final RangeForecastStore store;
    private final Clock clock;
    private final Map<UUID, History> kept = new ConcurrentHashMap<>();

    public RangeForecastService(LiveOhlcEvidenceSource source, RangeForecastStore store, Clock clock) {
        this.source = source;
        this.store = store;
        this.clock = clock;
    }

    /** The finished candles of one hour, from the oldest to the newest. */
    record History(String provider, String symbol, int decimals, List<Candle> candles) {
        Instant end() {
            return candles.getLast().openTime().plus(HOUR);
        }
    }

    /** The values rounded as they are shown and kept. */
    record Calculated(RangeForecastCalculator.Result result, BigDecimal atr, List<BigDecimal> values,
                      List<BigDecimal> usual) { }

    public RangeForecast read(UUID marketId) {
        History history = history(marketId);
        Calculated calculated = calculate(history);
        List<Level> levels = IntStream.range(0, calculated.values().size()).mapToObj(index -> new Level(
                RangeForecastCalculator.LEVELS.get(index), calculated.values().get(index),
                BigDecimal.valueOf(calculated.result().values()[index] / calculated.result().atr())
                        .setScale(2, RoundingMode.HALF_UP),
                calculated.usual().get(index))).toList();
        int median = RangeForecastCalculator.LEVELS.indexOf(50);
        int againstUsual = (int) Math.round(
                100 * calculated.result().values()[median] / calculated.result().usual()[median]);
        return new RangeForecast(marketId, history.provider(), history.symbol(), calculated.result().startsAt(),
                calculated.result().endsAt(), RangeForecastCalculator.METHOD, calculated.atr(), levels, againstUsual,
                calculated.result().windows(), new Limits(false, false, false),
                trackRecord(store.forecasts(marketId, RangeForecastCalculator.METHOD)));
    }

    Calculated calculate(History history) {
        if (Duration.between(history.end(), clock.instant()).compareTo(HOUR.plus(PUBLICATION_DELAY)) >= 0) {
            throw new MarketReadingException("FORECAST_OLD_CANDLES", "The last finished candle is too old", 409);
        }
        try {
            RangeForecastCalculator.Result result = RangeForecastCalculator.forecast(history.candles());
            return new Calculated(result, round(result.atr(), history), rounded(result.values(), history),
                    rounded(result.usual(), history));
        } catch (RangeForecastCalculator.Refused refused) {
            throw switch (refused.reason()) {
                case NOT_ENOUGH_CANDLES -> new MarketReadingException("FORECAST_NOT_ENOUGH_CANDLES",
                        "The history of this market is too short", 409);
                case MARKET_CLOSES -> new MarketReadingException("FORECAST_MARKET_CLOSES",
                        "The market closes within the next four hours", 409);
            };
        }
    }

    /** Kept until the next candle, so that several questions ask the provider once per hour. */
    History history(UUID marketId) {
        Instant now = clock.instant();
        kept.values().removeIf(value -> !now.isBefore(value.end().plus(HOUR)));
        History current = kept.get(marketId);
        if (current != null) return current;
        List<OhlcResponse> read;
        try {
            read = source.acquire(marketId, INTERVAL, RangeForecastCalculator.CANDLES, now).observations();
        } catch (FeignException.NotFound exception) {
            throw new MarketReadingException("MARKET_NOT_FOUND", "Unknown market " + marketId, 404);
        } catch (RuntimeException exception) {
            log.warn("Range forecast candles unavailable market={} errorType={}",
                    marketId, exception.getClass().getSimpleName());
            throw new MarketReadingException("MARKET_READING_UNAVAILABLE",
                    "The candles of market " + marketId + " could not be read", 503);
        }
        NavigableMap<Instant, OhlcResponse> finished = new TreeMap<>();
        read.stream().filter(value -> value.closed() && !value.synthetic() && !value.closeTime().isAfter(now))
                .forEach(value -> finished.put(value.openTime(), value));
        if (finished.isEmpty()) {
            throw new MarketReadingException("FORECAST_NOT_ENOUGH_CANDLES", "No finished candle", 409);
        }
        OhlcResponse last = finished.lastEntry().getValue();
        int decimals = finished.values().stream().flatMap(value -> java.util.stream.Stream.of(value.high(), value.low()))
                .mapToInt(value -> Math.max(0, value.stripTrailingZeros().scale())).max().orElse(0);
        History history = new History(last.provider(), last.symbol(), decimals, finished.values().stream()
                .map(value -> new Candle(value.openTime(), value.high().doubleValue(), value.low().doubleValue(),
                        value.close().doubleValue())).toList());
        if (now.isBefore(history.end().plus(HOUR))) kept.put(marketId, history);
        return history;
    }

    /** Verifies the forecasts that are over. One missing candle in the four hours is enough to leave it out. */
    List<RecordedForecast> results(UUID marketId, History history) {
        Map<Instant, Candle> candles = new HashMap<>();
        history.candles().forEach(candle -> candles.put(candle.openTime(), candle));
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        List<RecordedForecast> results = new ArrayList<>();
        for (RecordedForecast forecast : store.forecasts(marketId, RangeForecastCalculator.METHOD)) {
            // Before a later candle arrives, a missing one can still be published.
            if (forecast.status() != RecordedForecast.Status.PENDING || history.end().isBefore(forecast.endsAt())) continue;
            Double range = RangeForecastCalculator.range(candles, forecast.startsAt());
            results.add(range == null ? forecast.notVerifiable(now) : forecast.verified(round(range, history), now));
        }
        return results;
    }

    static TrackRecord trackRecord(List<RecordedForecast> forecasts) {
        List<RecordedForecast> verified = forecasts.stream()
                .filter(value -> value.status() == RecordedForecast.Status.VERIFIED).toList();
        int notVerifiable = (int) forecasts.stream()
                .filter(value -> value.status() == RecordedForecast.Status.NOT_VERIFIABLE).count();
        if (verified.isEmpty()) {
            return new TrackRecord(TrackStatus.NOT_VERIFIED_YET, 0, NEEDED_TO_CONCLUDE, notVerifiable, null, List.of(), null);
        }
        List<Seen> seen = IntStream.range(0, RangeForecastCalculator.LEVELS.size()).mapToObj(index -> new Seen(
                RangeForecastCalculator.LEVELS.get(index), percent(verified.stream()
                .filter(value -> value.realRange().compareTo(value.values().get(index)) <= 0).count(), verified.size())))
                .toList();
        double loss = verified.stream().mapToDouble(value -> loss(value.values(), value)).sum();
        double usual = verified.stream().mapToDouble(value -> loss(value.usual(), value)).sum();
        boolean enough = verified.size() >= NEEDED_TO_CONCLUDE && usual > 0;
        return new TrackRecord(!enough ? TrackStatus.NOT_VERIFIED_YET
                : loss < usual ? TrackStatus.BETTER_THAN_USUAL_RANGE : TrackStatus.NOT_BETTER_THAN_USUAL_RANGE,
                verified.size(), NEEDED_TO_CONCLUDE, notVerifiable, verified.getFirst().startsAt(), seen,
                enough ? BigDecimal.valueOf(100 * (1 - loss / usual)).setScale(1, RoundingMode.HALF_UP) : null);
    }

    private static double loss(List<BigDecimal> values, RecordedForecast forecast) {
        return RangeForecastCalculator.loss(values.stream().mapToDouble(BigDecimal::doubleValue).toArray(),
                forecast.realRange().doubleValue());
    }

    private static BigDecimal percent(long part, int whole) {
        return BigDecimal.valueOf(part).multiply(HUNDRED).divide(BigDecimal.valueOf(whole), 0, RoundingMode.HALF_UP);
    }

    private static List<BigDecimal> rounded(double[] values, History history) {
        return Arrays.stream(values).mapToObj(value -> round(value, history)).toList();
    }

    private static BigDecimal round(double value, History history) {
        return BigDecimal.valueOf(value).setScale(history.decimals(), RoundingMode.HALF_UP);
    }
}
