package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Refusal;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Refused;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Result;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

class RangeForecastCalculatorTest {
    private static final Instant WEDNESDAY_NOON = Instant.parse("2027-02-10T12:00:00Z");

    @Test
    void givesTheSameOrderedForecastForTheSameCandles() {
        List<Candle> candles = ForecastCandles.until(WEDNESDAY_NOON, 720);
        Result first = RangeForecastCalculator.forecast(candles);
        Result second = RangeForecastCalculator.forecast(new ArrayList<>(candles));

        assertThat(first.startsAt()).isEqualTo(WEDNESDAY_NOON);
        assertThat(first.endsAt()).isEqualTo(WEDNESDAY_NOON.plus(Duration.ofHours(4)));
        assertThat(first.values()).containsExactly(second.values()).isSorted();
        assertThat(first.usual()).containsExactly(second.usual()).isSorted();
        assertThat(first.windows()).isGreaterThan(500);
    }

    @Test
    void knowsThatTheAfternoonMovesMoreThanTheNight() {
        double afternoon = RangeForecastCalculator.forecast(ForecastCandles.until(WEDNESDAY_NOON, 720)).values()[1];
        double night = RangeForecastCalculator.forecast(
                ForecastCandles.until(WEDNESDAY_NOON.minus(Duration.ofHours(12)), 720)).values()[1];
        assertThat(afternoon).isGreaterThan(1.5 * night);
    }

    @Test
    void followsTheScaleOfThePrices() {
        List<Candle> candles = ForecastCandles.until(WEDNESDAY_NOON, 720);
        List<Candle> scaled = candles.stream().map(value -> new Candle(value.openTime(), value.high() * 1000,
                value.low() * 1000, value.close() * 1000)).toList();
        double[] expected = RangeForecastCalculator.forecast(candles).values();
        double[] values = RangeForecastCalculator.forecast(scaled).values();
        for (int index = 0; index < values.length; index++) {
            assertThat(values[index]).isCloseTo(expected[index] * 1000, withinPercentage(0.001));
        }
    }

    @Test
    void refusesAShortHistory() {
        for (int count : new int[]{1, 121, 300}) {
            assertRefused(ForecastCandles.until(WEDNESDAY_NOON, count), Refusal.NOT_ENOUGH_CANDLES);
        }
    }

    @Test
    void neverCoversAWeekendAlsoAfterAChangeOfHour() {
        // New York changes its hour on 2027-03-14. The market then closes at 21:00 UTC instead of 22:00.
        assertThat(RangeForecastCalculator.forecast(
                ForecastCandles.until(Instant.parse("2027-03-12T18:00:00Z"), 720))).isNotNull();
        assertRefused(ForecastCandles.until(Instant.parse("2027-03-12T19:00:00Z"), 720), Refusal.MARKET_CLOSES);
        assertThat(RangeForecastCalculator.forecast(
                ForecastCandles.until(Instant.parse("2027-03-19T17:00:00Z"), 720))).isNotNull();
        assertRefused(ForecastCandles.until(Instant.parse("2027-03-19T18:00:00Z"), 720), Refusal.MARKET_CLOSES);
    }

    @Test
    void refusesADailyPauseButNotOneHolidayOfLastWeek() {
        Instant start = Instant.parse("2027-02-10T20:00:00Z");
        List<Candle> pause = ForecastCandles.until(start, 760).stream()
                .filter(candle -> candle.openTime().atZone(java.time.ZoneOffset.UTC).getHour() != 22).toList();
        assertRefused(pause, Refusal.MARKET_CLOSES);

        Instant holiday = start.minus(Duration.ofDays(7));
        List<Candle> holidayLastWeek = ForecastCandles.until(start, 744).stream()
                .filter(candle -> candle.openTime().isBefore(holiday)
                        || !candle.openTime().isBefore(holiday.plus(Duration.ofHours(24)))).toList();
        assertThat(RangeForecastCalculator.forecast(holidayLastWeek)).isNotNull();
    }

    @Test
    void countsWronglyStatedChances() {
        double[] right = {1, 2, 3, 4};
        assertThat(RangeForecastCalculator.loss(right, 2)).isLessThan(
                RangeForecastCalculator.loss(new double[]{5, 6, 7, 8}, 2));
        assertThat(RangeForecastCalculator.loss(new double[]{2, 2, 2, 2}, 2)).isZero();
    }

    private static void assertRefused(List<Candle> candles, Refusal reason) {
        assertThatThrownBy(() -> RangeForecastCalculator.forecast(candles))
                .isInstanceOfSatisfying(Refused.class, refused -> assertThat(refused.reason()).isEqualTo(reason));
    }

    @Test
    void givesASmallerChanceToAFartherPrice() {
        RangeForecastCalculator.Chances chances = RangeForecastCalculator.forecast(
                ForecastCandles.until(WEDNESDAY_NOON, 720)).chances();
        double before = 1;
        double usualBefore = 1;
        for (double distance = 0.0001; distance < 0.004; distance += 0.0001) {
            assertThat(chances.of(distance)).isBetween(0.0, before);
            assertThat(chances.usual(distance)).isBetween(0.0, usualBefore);
            before = chances.of(distance);
            usualBefore = chances.usual(distance);
        }
        assertThat(before).isZero();
        assertThat(chances.of(0.0001)).isGreaterThan(0.9);
    }

    @Test
    void measuresTheMovesOnEachSide() {
        java.util.Map<Instant, Candle> candles = new java.util.HashMap<>();
        for (int hour = 0; hour < 4; hour++) {
            Instant open = WEDNESDAY_NOON.plus(Duration.ofHours(hour));
            candles.put(open, new Candle(open, 10 + hour, 9 - hour, 10));
        }
        assertThat(RangeForecastCalculator.moves(candles, WEDNESDAY_NOON, 10)).containsExactly(3, 4);
        candles.remove(WEDNESDAY_NOON);
        assertThat(RangeForecastCalculator.moves(candles, WEDNESDAY_NOON, 10)).isNull();
    }
}
