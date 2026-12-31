package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.adapter.marketdata.*;
import com.hope.trading.market_intelligence.application.forecast.RangeForecast.TrackStatus;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;
import com.hope.trading.market_intelligence.application.forecast.RecordedForecast.Status;
import com.hope.trading.market_intelligence.application.forecast.RecordedForecast.Touch;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.watch.WatchedMarketsFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RangeForecastServiceTest {
    private static final UUID MARKET = UUID.randomUUID();
    private static final Instant NOON = Instant.parse("2027-02-10T12:00:00Z");

    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final MemoryStore store = new MemoryStore();
    private Instant now = NOON.plusSeconds(180);
    private final Set<Instant> missing = new HashSet<>();
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final AnnouncementWindows windows = mock(AnnouncementWindows.class);
    private AnnouncementCheck announced = new AnnouncementCheck(AnnouncementCheck.Status.NONE_KNOWN, List.of(),
            List.of(), List.of(), null);
    private final RangeForecastService service = new RangeForecastService(
            new LiveOhlcEvidenceSource(marketData), store, clock, windows);
    private final RangeForecastRecorder recorder = new RangeForecastRecorder(service, store, marketData,
            WatchedMarketsFixture.watching("EUR/USD"), clock);

    @BeforeEach
    void setUp() {
        when(windows.check(eq(MARKET), any(), any())).thenAnswer(call -> announced);
        MarketResponse market = mock(MarketResponse.class);
        when(market.marketId()).thenReturn(MARKET);
        when(market.provider()).thenReturn("CTRADER");
        when(market.symbol()).thenReturn("EUR/USD");
        when(marketData.findAllMarkets()).thenReturn(List.of(market));
        when(marketData.findOhlc(eq(MARKET), eq("ONE_HOUR"), anyInt())).thenAnswer(call -> responses());
    }

    /** The finished candles, and the one that is still open: it must never be used. */
    private List<OhlcResponse> responses() {
        Instant hour = now.truncatedTo(java.time.temporal.ChronoUnit.HOURS);
        List<OhlcResponse> values = new ArrayList<>(ForecastCandles.until(hour, 720).stream()
                .filter(candle -> !missing.contains(candle.openTime())).map(candle -> response(candle, true)).toList());
        if (ForecastCandles.isOpen(hour)) values.add(response(new Candle(hour, 9, 0.1, 5), false));
        return values;
    }

    private static OhlcResponse response(Candle candle, boolean closed) {
        return new OhlcResponse(MARKET, "CTRADER", "EUR/USD", "ONE_HOUR", candle.openTime(),
                candle.openTime().plus(Duration.ofHours(1)), price(candle.close()), price(candle.high()),
                price(candle.low()), price(candle.close()), null, null, null, closed, candle.openTime());
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(5, RoundingMode.HALF_UP);
    }

    @Test
    void givesTheChancesWithTheirLimitsAndNoProofYet() {
        RangeForecast forecast = service.read(MARKET);

        assertThat(forecast.startsAt()).isEqualTo(NOON);
        assertThat(forecast.levels()).extracting(RangeForecast.Level::timesOutOf100).containsExactly(10, 50, 80, 90);
        assertThat(forecast.levels()).extracting(RangeForecast.Level::range).isSorted()
                .allMatch(value -> value.signum() > 0 && value.scale() == 5);
        assertThat(forecast.limits()).isEqualTo(new RangeForecast.Limits(false, false, false));
        assertThat(forecast.trackRecord().status()).isEqualTo(TrackStatus.NOT_VERIFIED_YET);
        assertThat(store.values).isEmpty();

        service.read(MARKET);
        verify(marketData, times(1)).findOhlc(any(), any(), anyInt());
        now = now.plus(Duration.ofHours(1));
        assertThat(service.read(MARKET).startsAt()).isEqualTo(NOON.plus(Duration.ofHours(1)));
    }

    @Test
    void refusesWithAReason() {
        now = Instant.parse("2027-02-12T19:03:00Z");
        assertRefused("FORECAST_MARKET_CLOSES");
        now = Instant.parse("2027-02-13T12:03:00Z");
        assertRefused("FORECAST_OLD_CANDLES");
        when(marketData.findOhlc(any(), any(), anyInt())).thenReturn(List.of());
        assertRefused("FORECAST_NOT_ENOUGH_CANDLES");
        when(marketData.findOhlc(any(), any(), anyInt())).thenThrow(new IllegalStateException());
        assertRefused("MARKET_READING_UNAVAILABLE");
    }

    private void assertRefused(String code) {
        assertThatThrownBy(() -> service.read(MARKET)).isInstanceOfSatisfying(MarketReadingException.class,
                refusal -> assertThat(refusal.code()).isEqualTo(code));
    }

    @Test
    void recordsBeforeTheResultThenVerifiesOnce() {
        recorder.recordAll();
        recorder.recordAll();
        RecordedForecast recorded = store.values.get(NOON);
        assertThat(store.values).hasSize(1);
        assertThat(recorded.status()).isEqualTo(Status.PENDING);
        assertThat(recorded.recordedAt()).isEqualTo(now);

        now = now.plus(Duration.ofHours(3));
        recorder.recordAll();
        assertThat(store.values.get(NOON).status()).isEqualTo(Status.PENDING);

        now = now.plus(Duration.ofHours(1));
        recorder.recordAll();
        RecordedForecast verified = store.values.get(NOON);
        double high = 0;
        double low = 9;
        for (int hour = 0; hour < 4; hour++) {
            Candle candle = ForecastCandles.candle(NOON.plus(Duration.ofHours(hour)));
            high = Math.max(high, price(candle.high()).doubleValue());
            low = Math.min(low, price(candle.low()).doubleValue());
        }
        assertThat(verified.status()).isEqualTo(Status.VERIFIED);
        assertThat(verified.realRange()).isEqualByComparingTo(price(high - low));
        assertThat(verified.values()).isEqualTo(recorded.values());

        double before = ForecastCandles.candle(NOON.minus(Duration.ofHours(1))).close();
        assertThat(verified.touches()).extracting(Touch::tenthsOfAtr).containsExactly(5, 10, 15);
        for (int index = 0; index < 3; index++) {
            Touch touch = verified.touches().get(index);
            assertThat(recorded.touches().get(index).up()).isNull();
            assertThat(touch.chance()).isEqualTo(recorded.touches().get(index).chance());
            assertThat(touch.up()).isEqualTo(high - before >= touch.distance().doubleValue());
            assertThat(touch.down()).isEqualTo(before - low >= touch.distance().doubleValue());
        }
    }

    @Test
    void doesNotCountAForecastWithAMissingCandle() {
        recorder.recordAll();
        missing.add(NOON.plus(Duration.ofHours(1)));
        now = now.plus(Duration.ofHours(4));
        recorder.recordAll();
        assertThat(store.values.get(NOON).status()).isEqualTo(Status.NOT_VERIFIABLE);
        assertThat(service.read(MARKET).trackRecord().notVerifiable()).isEqualTo(1);
        assertThat(service.read(MARKET).trackRecord().verified()).isZero();
    }

    @Test
    void recordsNothingTooLateOrOnAClosedMarket() {
        now = NOON.plus(Duration.ofMinutes(31));
        recorder.recordAll();
        now = Instant.parse("2027-02-13T12:03:00Z");
        recorder.recordAll();
        assertThat(store.values).isEmpty();
    }

    @Test
    void concludesOnlyAfterEnoughResults() {
        assertThat(RangeForecastService.trackRecord(verified(99, "2")).status()).isEqualTo(TrackStatus.NOT_VERIFIED_YET);
        assertThat(RangeForecastService.trackRecord(verified(99, "2")).gainOverUsualRangePercent()).isNull();
        var better = RangeForecastService.trackRecord(verified(100, "2"));
        assertThat(better.status()).isEqualTo(TrackStatus.BETTER_THAN_USUAL_RANGE);
        assertThat(better.gainOverUsualRangePercent()).isPositive();
        assertThat(better.seen()).extracting(value -> value.seenOutOf100().intValue()).containsExactly(0, 100, 100, 100);
        assertThat(RangeForecastService.trackRecord(verified(100, "7")).status())
                .isEqualTo(TrackStatus.NOT_BETTER_THAN_USUAL_RANGE);
    }

    /** The forecast says 1 to 4, the usual range says 6 to 9. */
    private static List<RecordedForecast> verified(int count, String real) {
        return java.util.stream.IntStream.range(0, count).mapToObj(index -> {
            Instant start = NOON.plus(Duration.ofHours(index));
            return new RecordedForecast(UUID.randomUUID(), MARKET, "EUR/USD", RangeForecastCalculator.METHOD, start,
                    start.plus(Duration.ofHours(4)), start, numbers(1, 2, 3, 4), numbers(6, 7, 8, 9), Status.VERIFIED,
                    new BigDecimal(real), start.plus(Duration.ofHours(4)), List.of(), null, List.of(), List.of());
        }).toList();
    }

    private static List<BigDecimal> numbers(int... values) {
        return Arrays.stream(values).mapToObj(BigDecimal::valueOf).toList();
    }

    private static final class MemoryStore implements RangeForecastStore {
        private final Map<Instant, RecordedForecast> values = new TreeMap<>();

        @Override public void record(RecordedForecast forecast) { values.putIfAbsent(forecast.startsAt(), forecast); }
        @Override public void addResult(RecordedForecast forecast) { values.put(forecast.startsAt(), forecast); }
        @Override public List<RecordedForecast> forecasts(UUID marketId, String method) { return List.copyOf(values.values()); }
        @Override public void deleteBefore(Instant limit) { values.keySet().removeIf(start -> start.isBefore(limit)); }
    }

    @Test
    void warnsAndKeepsWhatTheCalendarSaidAboutItsFourHours() {
        announced = new AnnouncementCheck(AnnouncementCheck.Status.ANNOUNCEMENT, List.of(new AnnouncementCheck.Item(
                AnnouncementCheck.Category.US_CPI, "CPI (Consumer Price Index)", NOON.plusSeconds(5400),
                List.of("USD"))), List.of(), List.of(), AnnouncementCheck.PAST);

        assertThat(service.read(MARKET).announcements()).isEqualTo(announced);
        assertThat(service.chances(MARKET, List.of(price(0.0003))).announcements()).isEqualTo(announced);
        verify(windows, times(2)).check(MARKET, NOON, NOON.plus(Duration.ofHours(4)));
        recorder.recordAll();
        assertThat(store.values.get(NOON).announcementStatus()).isEqualTo(AnnouncementCheck.Status.ANNOUNCEMENT);
        assertThat(store.values.get(NOON).announcementCategories()).containsExactly(AnnouncementCheck.Category.US_CPI);
    }

    @Test
    void recordsTheWiderValuesWithoutShowingThem() {
        List<BigDecimal> shown = service.read(MARKET).levels().stream().map(RangeForecast.Level::range).toList();
        announced = new AnnouncementCheck(AnnouncementCheck.Status.ANNOUNCEMENT, List.of(new AnnouncementCheck.Item(
                AnnouncementCheck.Category.FED, "FOMC Rate Decision", NOON.plusSeconds(5400), List.of("USD"))),
                List.of(), List.of(), AnnouncementCheck.PAST);

        assertThat(service.read(MARKET).levels()).extracting(RangeForecast.Level::range).isEqualTo(shown);
        recorder.recordAll();
        RecordedForecast recorded = store.values.get(NOON);

        assertThat(recorded.method()).isEqualTo(RangeForecastCalculator.METHOD);
        assertThat(recorded.values()).isEqualTo(shown);
        // With a Federal Reserve decision, the table puts every level far above V1.
        for (int level = 0; level < 4; level++) {
            assertThat(recorded.widened().get(level)).isGreaterThan(recorded.values().get(level));
        }
    }

    @Test
    void recordsNoWiderValueWithoutAnAnnouncementOrOnAMarketThatWasNotMeasured() {
        recorder.recordAll();
        assertThat(store.values.get(NOON).widened()).isEmpty();

        announced = new AnnouncementCheck(AnnouncementCheck.Status.ANNOUNCEMENT, List.of(new AnnouncementCheck.Item(
                AnnouncementCheck.Category.US_CPI, "CPI (Consumer Price Index)", NOON.plusSeconds(9000),
                List.of("USD"))), List.of(), List.of(), null);
        now = now.plus(Duration.ofHours(1));
        recorder.recordAll();
        assertThat(store.values.get(NOON.plus(Duration.ofHours(1))).widened()).isEmpty();
    }

    @Test
    void countsTheResultsByWhatTheCalendarSaid() {
        List<RecordedForecast> results = new ArrayList<>(verified(2, "2"));
        results.addAll(stated(verified(3, "7"), AnnouncementCheck.Status.ANNOUNCEMENT));
        results.addAll(stated(verified(1, "2"), AnnouncementCheck.Status.NONE_KNOWN));

        var record = RangeForecastService.trackRecord(results);

        assertThat(record.verified()).isEqualTo(6);
        assertThat(record.byAnnouncement()).extracting(RangeForecast.ByAnnouncement::status,
                        RangeForecast.ByAnnouncement::verified,
                        value -> value.seen().get(2).seenOutOf100().intValue())
                .containsExactly(tuple(AnnouncementCheck.Status.ANNOUNCEMENT, 3, 0),
                        tuple(AnnouncementCheck.Status.NONE_KNOWN, 1, 100));
    }

    private static List<RecordedForecast> stated(List<RecordedForecast> forecasts, AnnouncementCheck.Status status) {
        return forecasts.stream().map(value -> new RecordedForecast(value.forecastId(), value.marketId(),
                value.symbol(), value.method(), value.startsAt(), value.endsAt(), value.recordedAt(), value.values(),
                value.usual(), value.status(), value.realRange(), value.verifiedAt(), value.touches(), status,
                List.of(), value.widened())).toList();
    }

    @Test
    void givesTheChanceOfEachDistance() {
        TouchChances chances = service.chances(MARKET, List.of(price(0.0003), price(0.0009), price(5), price(0), price(-1)));

        assertThat(chances.startsAt()).isEqualTo(NOON);
        assertThat(chances.outOf100().get(0)).isGreaterThan(chances.outOf100().get(1));
        assertThat(chances.outOf100().subList(2, 5)).containsExactly(1, 100, 100);
        assertThat(chances.trackRecord().status()).isEqualTo(TouchChances.Status.NOT_VERIFIED_YET);
        assertThat(chances.trackRecord().seen()).isEmpty();
    }

    @Test
    void comparesTheStatedChancesWithTheUsualFrequency() {
        assertThat(RangeForecastService.touchRecord(touched(99, 50, 90)).status())
                .isEqualTo(TouchChances.Status.NOT_VERIFIED_YET);
        TouchChances.Record better = RangeForecastService.touchRecord(touched(100, 50, 90));
        assertThat(better.status()).isEqualTo(TouchChances.Status.BETTER_THAN_USUAL);
        assertThat(better.seen()).hasSize(3).allSatisfy(seen -> {
            assertThat(seen.statedOutOf100()).isEqualByComparingTo("50");
            assertThat(seen.seenOutOf100()).isEqualByComparingTo("50");
        });
        assertThat(RangeForecastService.touchRecord(touched(100, 90, 50)).status())
                .isEqualTo(TouchChances.Status.NOT_BETTER_THAN_USUAL);
        // The forecasts of Story 0291 have no chance of this kind.
        assertThat(RangeForecastService.touchRecord(verified(100, "2")).verified()).isZero();
    }

    /** Each time, the price goes far enough up, and not down. */
    private static List<RecordedForecast> touched(int count, int chance, int usual) {
        return verified(count, "2").stream().map(value -> value.verified(value.realRange(),
                java.util.stream.Stream.of(5, 10, 15).map(tenths -> new Touch(tenths, BigDecimal.ONE, chance, usual,
                        true, false)).toList(), value.verifiedAt())).toList();
    }
}
