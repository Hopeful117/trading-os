package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.adapter.marketdata.LiveOhlcEvidenceSource;
import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import com.hope.trading.market_intelligence.application.forecast.RangeForecast.*;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;
import com.hope.trading.market_intelligence.application.forecast.RecordedForecast.Touch;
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
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;

/** Gives the forecast of one market with its verified results (Story 0291). It never enters a risk decision. */
@Service
public class RangeForecastService {
    private static final Logger log = LoggerFactory.getLogger(RangeForecastService.class);
    static final int NEEDED_TO_CONCLUDE = 100;
    /** Half an ATR, one ATR, and one and a half. They follow the size of each market. */
    private static final List<Integer> TENTHS_OF_ATR = List.of(5, 10, 15);
    private static final String INTERVAL = "ONE_HOUR";
    private static final Duration HOUR = Duration.ofHours(1);
    /** The provider can publish the last candle a little late. */
    private static final Duration PUBLICATION_DELAY = Duration.ofMinutes(5);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final LiveOhlcEvidenceSource source;
    private final RangeForecastStore store;
    private final Clock clock;
    private final AnnouncementWindows announcements;
    private final Map<UUID, History> kept = new ConcurrentHashMap<>();

    public RangeForecastService(LiveOhlcEvidenceSource source, RangeForecastStore store, Clock clock,
                                AnnouncementWindows announcements) {
        this.source = source;
        this.store = store;
        this.clock = clock;
        this.announcements = announcements;
    }

    /** The finished candles of one hour, from the oldest to the newest. */
    public record History(String provider, String symbol, int decimals, List<Candle> candles) {
        public Instant end() {
            return candles.getLast().openTime().plus(HOUR);
        }
    }

    /** The values rounded as they are shown and kept. */
    record Calculated(RangeForecastCalculator.Result result, BigDecimal atr, List<BigDecimal> values,
                      List<BigDecimal> usual, List<Touch> touches) { }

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
                announcements(marketId, calculated.result()),
                trackRecord(store.forecasts(marketId, RangeForecastCalculator.METHOD)));
    }

    /**
     * The chances out of 100 that the price moves this far to one side in the next four hours (Story 0293). A distance
     * of zero or less is already reached.
     */
    public TouchChances chances(UUID marketId, List<BigDecimal> distances) {
        RangeForecastCalculator.Result result = calculate(history(marketId)).result();
        return new TouchChances(result.startsAt(), result.endsAt(),
                distances.stream().map(distance -> distance.signum() <= 0 ? 100
                        : outOf100(result.chances().of(distance.doubleValue()))).toList(),
                touchRecord(store.forecasts(marketId, RangeForecastCalculator.METHOD)),
                announcements(marketId, result));
    }

    /**
     * The values of {@code RANGE_4H_V2}, for the record only (Story 0320). None without an announcement, or on a market
     * where its effect was not measured.
     */
    static List<BigDecimal> widened(RangeForecastCalculator.Result result, AnnouncementCheck announced,
                                    History history) {
        return announced.measured() == null ? List.of()
                : rounded(WidenedRange.values(result.values(), announced.categories()), history);
    }

    AnnouncementCheck announcements(UUID marketId, RangeForecastCalculator.Result result) {
        return announcements.check(marketId, result.startsAt(), result.endsAt());
    }

    /** Never 0 nor 100: a few hundred past moves cannot prove that something never happens. */
    static int outOf100(double chance) {
        return (int) Math.clamp(Math.round(100 * chance), 1, 99);
    }

    private static List<Touch> touches(RangeForecastCalculator.Result result, History history) {
        return TENTHS_OF_ATR.stream().map(tenths -> {
            BigDecimal distance = round(result.atr() * tenths / 10, history);
            return new Touch(tenths, distance, outOf100(result.chances().of(distance.doubleValue())),
                    outOf100(result.chances().usual(distance.doubleValue())), null, null);
        }).toList();
    }

    private static List<Touch> touched(RecordedForecast forecast, Map<Instant, Candle> candles, double price,
                                       History history) {
        double[] moves = RangeForecastCalculator.moves(candles, forecast.startsAt(), price);
        return forecast.touches().stream().map(touch -> new Touch(touch.tenthsOfAtr(), touch.distance(), touch.chance(),
                touch.usualChance(), round(moves[0], history).compareTo(touch.distance()) >= 0,
                round(moves[1], history).compareTo(touch.distance()) >= 0)).toList();
    }

    /** The stated chances against what happened, and against the usual frequency of the same hour. */
    static TouchChances.Record touchRecord(List<RecordedForecast> forecasts) {
        List<List<Touch>> verified = forecasts.stream()
                .filter(value -> value.status() == RecordedForecast.Status.VERIFIED && !value.touches().isEmpty())
                .map(RecordedForecast::touches).toList();
        List<Touch> all = verified.stream().flatMap(List::stream).toList();
        double error = all.stream().mapToDouble(touch -> error(touch, touch.chance())).sum();
        double usual = all.stream().mapToDouble(touch -> error(touch, touch.usualChance())).sum();
        boolean enough = verified.size() >= NEEDED_TO_CONCLUDE && usual > 0;
        return new TouchChances.Record(!enough ? TouchChances.Status.NOT_VERIFIED_YET
                : error < usual ? TouchChances.Status.BETTER_THAN_USUAL : TouchChances.Status.NOT_BETTER_THAN_USUAL,
                verified.size(), NEEDED_TO_CONCLUDE, all.isEmpty() ? List.of() : TENTHS_OF_ATR.stream().map(tenths -> {
                    List<Touch> same = all.stream().filter(touch -> touch.tenthsOfAtr() == tenths).toList();
                    return new TouchChances.Seen(BigDecimal.valueOf(tenths, 1), average(same.stream()
                            .mapToDouble(Touch::chance)), average(same.stream()
                            .mapToDouble(touch -> 50.0 * (seen(touch.up()) + seen(touch.down())))));
                }).toList());
    }

    private static double error(Touch touch, int chance) {
        return Math.pow(chance / 100.0 - seen(touch.up()), 2) + Math.pow(chance / 100.0 - seen(touch.down()), 2);
    }

    private static int seen(boolean touched) {
        return touched ? 1 : 0;
    }

    private static BigDecimal average(DoubleStream values) {
        return BigDecimal.valueOf(values.average().orElse(0)).setScale(0, RoundingMode.HALF_UP);
    }

    Calculated calculate(History history) {
        if (Duration.between(history.end(), clock.instant()).compareTo(HOUR.plus(PUBLICATION_DELAY)) >= 0) {
            throw new MarketReadingException("FORECAST_OLD_CANDLES", "The last finished candle is too old", 409);
        }
        try {
            RangeForecastCalculator.Result result = RangeForecastCalculator.forecast(history.candles());
            return new Calculated(result, round(result.atr(), history), rounded(result.values(), history),
                    rounded(result.usual(), history), touches(result, history));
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
    public History history(UUID marketId) {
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
            Candle before = candles.get(forecast.startsAt().minus(HOUR));
            results.add(range == null || before == null ? forecast.notVerifiable(now)
                    : forecast.verified(round(range, history), touched(forecast, candles, before.close(), history), now));
        }
        return results;
    }

    static TrackRecord trackRecord(List<RecordedForecast> forecasts) {
        List<RecordedForecast> verified = forecasts.stream()
                .filter(value -> value.status() == RecordedForecast.Status.VERIFIED).toList();
        int notVerifiable = (int) forecasts.stream()
                .filter(value -> value.status() == RecordedForecast.Status.NOT_VERIFIABLE).count();
        if (verified.isEmpty()) {
            return new TrackRecord(TrackStatus.NOT_VERIFIED_YET, 0, NEEDED_TO_CONCLUDE, notVerifiable, null,
                    List.of(), null, List.of());
        }
        List<Seen> seen = seen(verified);
        List<ByAnnouncement> byAnnouncement = Arrays.stream(AnnouncementCheck.Status.values()).map(status -> {
            List<RecordedForecast> same = verified.stream()
                    .filter(value -> value.announcementStatus() == status).toList();
            return new ByAnnouncement(status, same.size(), same.isEmpty() ? List.of() : seen(same));
        }).filter(value -> value.verified() > 0).toList();
        double loss = verified.stream().mapToDouble(value -> loss(value.values(), value)).sum();
        double usual = verified.stream().mapToDouble(value -> loss(value.usual(), value)).sum();
        boolean enough = verified.size() >= NEEDED_TO_CONCLUDE && usual > 0;
        return new TrackRecord(!enough ? TrackStatus.NOT_VERIFIED_YET
                : loss < usual ? TrackStatus.BETTER_THAN_USUAL_RANGE : TrackStatus.NOT_BETTER_THAN_USUAL_RANGE,
                verified.size(), NEEDED_TO_CONCLUDE, notVerifiable, verified.getFirst().startsAt(), seen,
                enough ? BigDecimal.valueOf(100 * (1 - loss / usual)).setScale(1, RoundingMode.HALF_UP) : null,
                byAnnouncement);
    }

    private static List<Seen> seen(List<RecordedForecast> verified) {
        return IntStream.range(0, RangeForecastCalculator.LEVELS.size()).mapToObj(index -> new Seen(
                RangeForecastCalculator.LEVELS.get(index), percent(verified.stream()
                .filter(value -> value.realRange().compareTo(value.values().get(index)) <= 0).count(), verified.size())))
                .toList();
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
