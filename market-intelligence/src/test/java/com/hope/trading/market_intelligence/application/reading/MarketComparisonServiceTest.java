package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketPriceSnapshotResponse;
import com.hope.trading.market_intelligence.application.reading.MarketComparison.*;
import com.hope.trading.market_intelligence.application.reading.MarketReading.*;
import com.hope.trading.market_intelligence.domain.trendcontext.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class MarketComparisonServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-29T14:05:00Z");
    private static final String BIAS = "FOUR_HOURS";
    private static final String SETUP = "ONE_HOUR";
    private static final String TRIGGER = "FIFTEEN_MINUTES";

    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final UUID third = UUID.randomUUID();
    private DayAndWeek dayAndWeek = day(null, null, null);
    private final MarketReadingService readings = mock(MarketReadingService.class);
    private final MarketComparisonService comparisons = service(Duration.ofSeconds(20));

    @BeforeEach
    void setUp() {
        when(readings.prices(any(), any())).thenReturn(Map.of());
    }

    @Test
    void givesTheFullReadingsAndTheMarketsNotRead() {
        reads(first, frame(BIAS), frame(SETUP));
        when(readings.readAllLevels(eq(second), any())).thenThrow(new MarketReadingException("MARKET_NOT_FOUND", "x", 404));
        when(readings.readAllLevels(eq(third), any())).thenThrow(new IllegalStateException("down"));

        var answer = comparisons.readAll(List.of(first, second, third, first));

        assertThat(answer.readings()).singleElement().satisfies(reading -> assertThat(reading.timeframes()).hasSize(2));
        assertThat(answer.notRead()).containsExactly(new NotRead(second, NotReadReason.UNKNOWN_MARKET),
                new NotRead(third, NotReadReason.CANDLES_UNAVAILABLE));
        assertThatThrownBy(() -> comparisons.readAll(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @EnumSource(value = TrendDirection.class, names = {"UP", "DOWN"})
    void findsAPullbackInATrend(TrendDirection trend) {
        Market market = compared(frame(BIAS).trend(trend), frame(SETUP).trend(trend).phase(TrendPhase.PULLBACK));

        assertThat(market.situations()).singleElement().satisfies(situation -> {
            assertThat(situation.type()).isEqualTo(SituationType.PULLBACK_IN_TREND);
            assertThat(situation.direction()).isEqualTo(trend);
            assertThat(situation.intervals()).containsExactly(BIAS, SETUP);
        });
    }

    @ParameterizedTest
    @EnumSource(value = TrendDirection.class, names = {"UP", "DOWN"})
    void findsAnAlignedTrend(TrendDirection trend) {
        assertThat(compared(frame(BIAS).trend(trend), frame(SETUP).trend(trend)).situations())
                .singleElement().satisfies(situation -> {
                    assertThat(situation.type()).isEqualTo(SituationType.ALIGNED_TREND);
                    assertThat(situation.direction()).isEqualTo(trend);
                });
    }

    @ParameterizedTest
    @CsvSource({"UP,DOWN", "DOWN,UP", "NEUTRAL,NEUTRAL", "UNKNOWN,UNKNOWN", "NEUTRAL,UP", "UP,UNKNOWN"})
    void findsNoTrendSituationWithoutACommonTrend(TrendDirection bias, TrendDirection setup) {
        reads(first, frame(BIAS).trend(bias), frame(SETUP).trend(setup).phase(TrendPhase.PULLBACK));

        MarketComparison comparison = comparisons.compare(List.of(first));

        assertThat(comparison.withSituation()).isEmpty();
        assertThat(comparison.withoutSituation()).singleElement()
                .satisfies(market -> assertThat(market.situations()).isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"0.0010,0.50", "-0.0010,-0.50", "0,0.00"})
    void findsANearLevelWithTheAtrOfTheSetupTimeframe(String distance, String inAtr) {
        for (String interval : List.of(BIAS, SETUP)) {
            Market market = compared(frame(BIAS).levels(interval.equals(BIAS) ? distance : "0.0300"),
                    frame(SETUP).levels(interval.equals(SETUP) ? distance : "0.0300"));

            assertThat(market.situations()).singleElement().satisfies(situation -> {
                assertThat(situation.type()).isEqualTo(SituationType.NEAR_LEVEL);
                assertThat(situation.intervals()).containsExactly(interval);
                assertThat(situation.direction()).isNull();
                assertThat(situation.level().distance()).isEqualByComparingTo(distance);
                assertThat(situation.level().distanceInAtr()).isEqualByComparingTo(inAtr);
            });
        }
    }

    @Test
    void ignoresAFartherLevelAndKeepsOnlyTheNearest() {
        assertThat(compared(frame(BIAS), frame(SETUP).levels("0.0011", "-0.0011")).situations()).isEmpty();
        assertThat(compared(frame(BIAS), frame(SETUP).levels("0.0009", "-0.0004")).situations())
                .singleElement().satisfies(situation ->
                        assertThat(situation.level().distance()).isEqualByComparingTo("-0.0004"));
        assertThat(compared(frame(BIAS), frame(SETUP).atr(null).levels("0.0001")).situations()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"CONFIRMED_BULLISH_BREAK,UP,HIGH", "CONFIRMED_BEARISH_BREAK,DOWN,LOW"})
    void findsAConfirmedBreakOnEitherTimeframe(BreakStatus status, TrendDirection direction, SwingType type) {
        for (String interval : List.of(BIAS, SETUP)) {
            Frame bias = frame(BIAS);
            Frame setup = frame(SETUP);
            (interval.equals(BIAS) ? bias : setup).broken(status, false);

            assertThat(compared(bias, setup).situations()).singleElement().satisfies(situation -> {
                assertThat(situation.type()).isEqualTo(SituationType.STRUCTURE_BREAK);
                assertThat(situation.intervals()).containsExactly(interval);
                assertThat(situation.direction()).isEqualTo(direction);
                assertThat(situation.level().type()).isEqualTo(type);
                assertThat(situation.level().price()).isEqualByComparingTo("1.1040");
                assertThat(situation.level().distanceInAtr()).isEqualByComparingTo("2");
            });
        }
    }

    @Test
    void ignoresABreakTakenBackOrNotConfirmed() {
        assertThat(compared(frame(BIAS).broken(BreakStatus.CONFIRMED_BULLISH_BREAK, true),
                frame(SETUP).broken(BreakStatus.UNCONFIRMED_BEARISH_BREAK, false)).situations()).isEmpty();
    }

    @Test
    void givesNoSituationFromTheShortestTimeframe() {
        assertThat(compared(frame(BIAS), frame(SETUP),
                frame(TRIGGER).levels("0").broken(BreakStatus.CONFIRMED_BULLISH_BREAK, false)).situations()).isEmpty();
    }

    @Test
    void warnsAboutWhatMakesTheReadingFragile() {
        Market market = compared(TrendTimeframeAlignment.CONFLICTING,
                frame(BIAS).phase(TrendPhase.EXTENDED).status(TimeframeStatus.STALE),
                frame(SETUP).abnormalAtr(), frame(TRIGGER).missing());

        assertThat(market.warnings()).containsExactly(
                new Warning(WarningType.OLD_DATA, BIAS), new Warning(WarningType.EXTENDED_MOVE, BIAS),
                new Warning(WarningType.ABNORMAL_ATR, SETUP), new Warning(WarningType.MISSING_DATA, TRIGGER),
                new Warning(WarningType.TIMEFRAMES_DISAGREE, null));
        assertThat(market.trends()).extracting(Trend::interval).containsExactly(BIAS, SETUP);
        assertThat(compared(frame(BIAS), frame(SETUP)).warnings()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"1.1010,1.0900,HIGH,1.1010,0.50", "1.1200,1.0991,LOW,1.0991,-0.45"})
    void findsANearHighOrLowOfTheDayOrTheWeek(String high, String low, SwingType type, String price, String inAtr) {
        for (boolean day : new boolean[]{true, false}) {
            DayAndWeek.Period near = period(high, low);
            DayAndWeek.Period far = period("1.1300", "1.0700");
            dayAndWeek = day(day ? near : far, day ? far : near, null);

            assertThat(compared(frame(BIAS), frame(SETUP)).situations()).singleElement().satisfies(situation -> {
                assertThat(situation.type()).isEqualTo(SituationType.NEAR_DAY_OR_WEEK_LEVEL);
                assertThat(situation.intervals()).containsExactly(day ? "ONE_DAY" : "ONE_WEEK");
                assertThat(situation.level().type()).isEqualTo(type);
                assertThat(situation.level().price()).isEqualByComparingTo(price);
                assertThat(situation.level().distanceInAtr()).isEqualByComparingTo(inAtr);
            });
        }
        dayAndWeek = day(period("1.1011", "1.0989"), null, null);
        assertThat(compared(frame(BIAS), frame(SETUP)).situations()).isEmpty();
    }

    @Test
    void warnsWhenTheUsualDailyRangeIsUsedOrTheDayIsMissing() {
        dayAndWeek = day(null, null, "100.00");
        assertThat(compared(frame(BIAS), frame(SETUP)).warnings())
                .containsExactly(new Warning(WarningType.USUAL_DAILY_RANGE_USED, "ONE_DAY"));
        dayAndWeek = day(null, null, "99.99");
        assertThat(compared(frame(BIAS), frame(SETUP)).warnings()).isEmpty();
        dayAndWeek = DayAndWeek.without(TimeframeStatus.UNAVAILABLE);
        assertThat(compared(frame(BIAS), frame(SETUP)).warnings())
                .containsExactly(new Warning(WarningType.MISSING_DATA, "ONE_DAY"));
    }

    @Test
    void groupsTheMarketsInTheOrderOfTheRequest() {
        UUID unknown = UUID.randomUUID();
        UUID failing = UUID.randomUUID();
        UUID empty = UUID.randomUUID();
        reads(first, frame(BIAS), frame(SETUP).levels("0"));
        reads(second, frame(BIAS), frame(SETUP));
        reads(third, frame(BIAS), frame(SETUP).levels("0"));
        reads(empty, frame(BIAS).missing(), frame(SETUP).missing(), frame(TRIGGER));
        when(readings.readAllLevels(eq(unknown), any())).thenThrow(
                new MarketReadingException("MARKET_NOT_FOUND", "Unknown", 404));
        when(readings.readAllLevels(eq(failing), any())).thenThrow(
                new MarketReadingException("MARKET_READING_UNAVAILABLE", "Down", 503));

        MarketComparison comparison = comparisons.compare(
                List.of(third, unknown, second, failing, first, empty, third));

        assertThat(comparison.withSituation()).extracting(Market::marketId).containsExactly(third, first);
        assertThat(comparison.withoutSituation()).extracting(Market::marketId).containsExactly(second);
        assertThat(comparison.notRead()).containsExactly(
                new NotRead(unknown, NotReadReason.UNKNOWN_MARKET),
                new NotRead(failing, NotReadReason.CANDLES_UNAVAILABLE),
                new NotRead(empty, NotReadReason.CANDLES_UNAVAILABLE));
        assertThat(comparison.rules().measuredOnPastResults()).isFalse();
        verify(readings, times(1)).readAllLevels(eq(third), any());
    }

    @Test
    void asksForThePricesOnceAndDoesWithoutThem() {
        MarketPriceSnapshotResponse price = mock(MarketPriceSnapshotResponse.class);
        when(readings.prices(any(), any())).thenReturn(Map.of(first, price))
                .thenThrow(new IllegalStateException("down"));
        reads(first, frame(BIAS), frame(SETUP));
        reads(second, frame(BIAS), frame(SETUP));

        assertThat(comparisons.compare(List.of(first, second)).withoutSituation()).hasSize(2);
        verify(readings, times(1)).prices(eq(List.of(first, second)), any());
        verify(readings).readAllLevels(first, price);
        verify(readings).readAllLevels(second, null);

        assertThat(comparisons.compare(List.of(first, second)).withoutSituation()).hasSize(2);
    }

    @Test
    void returnsWhatIsReadAtTheTimeLimitAndDoesNotStartTheNextMarkets() throws Exception {
        CountDownLatch slow = new CountDownLatch(1);
        CountDownLatch slowFinished = new CountDownLatch(1);
        reads(first, frame(BIAS), frame(SETUP));
        reads(third, frame(BIAS), frame(SETUP));
        MarketReading reading = reading(second, TrendTimeframeAlignment.ALIGNED_UP, frame(BIAS), frame(SETUP));
        when(readings.readAllLevels(eq(second), any())).thenAnswer(call -> {
            slow.await(10, TimeUnit.SECONDS);
            slowFinished.countDown();
            return reading;
        });

        MarketComparison comparison = service(Duration.ofMillis(500)).compare(List.of(first, second, third));

        assertThat(comparison.withoutSituation()).extracting(Market::marketId).containsExactly(first);
        assertThat(comparison.notRead()).containsExactly(
                new NotRead(second, NotReadReason.TIME_LIMIT), new NotRead(third, NotReadReason.TIME_LIMIT));
        slow.countDown();
        assertThat(slowFinished.await(5, TimeUnit.SECONDS)).as("the market being read is finished").isTrue();
        verify(readings, after(200).never()).readAllLevels(eq(third), any());
    }

    @Test
    void refusesNoMarketOrTooMany() {
        assertThatThrownBy(() -> comparisons.compare(List.of())).isInstanceOf(IllegalArgumentException.class);
        List<UUID> eleven = Stream.generate(UUID::randomUUID).limit(11).toList();
        assertThatThrownBy(() -> comparisons.compare(eleven)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(readings);
    }

    @Test
    void readsOneMarketForTheWatchWithTheSameSituations() {
        reads(first, frame(BIAS).trend(TrendDirection.UP), frame(SETUP).trend(TrendDirection.UP).levels("0.0005"));

        MarketComparisonService.WatchedMarket watched = comparisons.readForWatch(first);

        assertThat(watched.market()).isEqualTo(comparisons.compare(List.of(first)).withSituation().getFirst());
        assertThat(watched.unusableIntervals()).isEmpty();
        assertThat(watched.neededIntervals(SituationType.NEAR_LEVEL, List.of(BIAS))).containsExactlyInAnyOrder(BIAS, SETUP);
        assertThat(watched.neededIntervals(SituationType.NEAR_DAY_OR_WEEK_LEVEL, List.of("ONE_WEEK")))
                .containsExactlyInAnyOrder("ONE_DAY", SETUP);
        assertThat(watched.neededIntervals(SituationType.STRUCTURE_BREAK, List.of(BIAS))).containsExactly(BIAS);
    }

    @Test
    void namesTheTimeframesThatTheWatchCannotUse() {
        dayAndWeek = DayAndWeek.without(TimeframeStatus.MISSING);
        reads(first, frame(BIAS).status(TimeframeStatus.STALE), frame(SETUP));
        assertThat(comparisons.readForWatch(first)).satisfies(watched -> {
            assertThat(watched.unusableIntervals()).containsExactlyInAnyOrder(BIAS, "ONE_DAY");
            assertThat(watched.trendTimeframesUnusable()).isFalse();
        });

        reads(first, frame(BIAS).status(TimeframeStatus.STALE), frame(SETUP).atr(null));
        assertThat(comparisons.readForWatch(first).trendTimeframesUnusable()).isTrue();

        when(readings.readAllLevels(eq(first), any())).thenThrow(
                new MarketReadingException("MARKET_NOT_FOUND", "Unknown", 404));
        assertThat(comparisons.readForWatch(first).failure()).isEqualTo(NotReadReason.UNKNOWN_MARKET);
    }

    private MarketComparisonService service(Duration limit) {
        return new MarketComparisonService(readings, MarketReadingServiceTest.profile(),
                Clock.fixed(NOW, ZoneOffset.UTC), limit);
    }

    private Market compared(Frame... frames) {
        return compared(TrendTimeframeAlignment.ALIGNED_UP, frames);
    }

    private Market compared(TrendTimeframeAlignment alignment, Frame... frames) {
        MarketReading reading = reading(first, alignment, frames);
        doReturn(reading).when(readings).readAllLevels(eq(first), any());
        MarketComparison comparison = comparisons.compare(List.of(first));
        return Stream.concat(comparison.withSituation().stream(), comparison.withoutSituation().stream())
                .findFirst().orElseThrow();
    }

    private void reads(UUID marketId, Frame... frames) {
        MarketReading reading = reading(marketId, TrendTimeframeAlignment.ALIGNED_UP, frames);
        when(readings.readAllLevels(eq(marketId), any())).thenReturn(reading);
    }

    private MarketReading reading(UUID marketId, TrendTimeframeAlignment alignment, Frame... frames) {
        return new MarketReading(marketId, "CTRADER", "EUR/USD", NOW, new ReferencePrice(new BigDecimal("1.1000"),
                PriceSource.MIDDLE_OF_BID_AND_ASK, null, null, NOW, 0), alignment, List.of(),
                Arrays.stream(frames).map(Frame::build).toList(), dayAndWeek);
    }

    private static DayAndWeek day(DayAndWeek.Period previousDay, DayAndWeek.Period previousWeek, String used) {
        return new DayAndWeek(TimeframeStatus.AVAILABLE, previousDay, null, previousWeek, null,
                new BigDecimal("0.0100"), 14, used == null ? null : new BigDecimal(used));
    }

    private static DayAndWeek.Period period(String high, String low) {
        return new DayAndWeek.Period(NOW, new BigDecimal(low), new BigDecimal(high), new BigDecimal(low),
                new BigDecimal(low), null, null);
    }

    private static Frame frame(String interval) {
        return new Frame(interval);
    }

    /** A timeframe without anything to say, until a test changes it. */
    private static final class Frame {
        private final String interval;
        private TimeframeStatus status = TimeframeStatus.AVAILABLE;
        private TrendDirection trend = TrendDirection.NEUTRAL;
        private TrendPhase phase = TrendPhase.DIRECTIONAL;
        private Atr atr = new Atr(14, new BigDecimal("0.0020"), BigDecimal.ONE, false);
        private StructureBreak broken;
        private final List<MarketReading.Level> above = new ArrayList<>();
        private final List<MarketReading.Level> below = new ArrayList<>();

        private Frame(String interval) { this.interval = interval; }

        private Frame status(TimeframeStatus value) { status = value; return this; }
        private Frame trend(TrendDirection value) { trend = value; return this; }
        private Frame phase(TrendPhase value) { phase = value; return this; }
        private Frame atr(Atr value) { atr = value; return this; }
        private Frame abnormalAtr() { return atr(new Atr(14, new BigDecimal("0.0020"), BigDecimal.TEN, true)); }

        private Frame missing() {
            status = TimeframeStatus.MISSING;
            trend = null;
            phase = null;
            return atr(null);
        }

        private Frame broken(BreakStatus value, boolean reclaimed) {
            broken = new StructureBreak(value, new BigDecimal("1.1040"), NOW, reclaimed);
            return this;
        }

        private Frame levels(String... distances) {
            for (String value : distances) {
                BigDecimal distance = new BigDecimal(value);
                (distance.signum() >= 0 ? above : below).add(new MarketReading.Level(SwingType.HIGH,
                        new BigDecimal("1.1000").add(distance), NOW, false, distance, null));
            }
            return this;
        }

        private MarketReading.Timeframe build() {
            return new MarketReading.Timeframe(interval, status, trend == null ? 0 : 60, NOW, trend, null, phase,
                    null, null, null, atr, broken, above, below, 0);
        }
    }
}
