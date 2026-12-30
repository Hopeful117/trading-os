package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Refused;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the forecasts of the real code with past prices (Story 0291). It runs only when it is asked for:
 * {@code -Drange.check.prices=<folder with eurusd/ and gbpusd/ monthly 1-minute files> -Drange.check.from=2026-10-01T00:00:00Z}.
 * Prices before the start only feed the first forecasts.
 */
@EnabledIfSystemProperty(named = "range.check.prices", matches = ".+")
class RangeForecastFinalCheckTest {
    @Test
    void beatsTheUsualRangeAndStatesTheRightChancesOnBothMarkets() throws IOException {
        List<String> problems = new ArrayList<>();
        for (String market : List.of("eurusd", "gbpusd")) check(market, problems);
        assertThat(problems).isEmpty();
    }

    /** Story 0293: chances of 20 to 80 % are right within 5 points, and beat the usual frequency of the same hour. */
    @Test
    void statesTheRightChancesToTouchAPriceOnBothMarkets() throws IOException {
        List<String> problems = new ArrayList<>();
        for (String market : List.of("eurusd", "gbpusd")) checkTouches(market, problems);
        assertThat(problems).isEmpty();
    }

    private static void checkTouches(String market, List<String> problems) throws IOException {
        List<Candle> candles = hours(Path.of(System.getProperty("range.check.prices"), market));
        Instant from = Instant.parse(System.getProperty("range.check.from"));
        Map<Instant, Candle> byTime = new HashMap<>();
        candles.forEach(candle -> byTime.put(candle.openTime(), candle));
        double[] errors = new double[2];
        double[][] tens = new double[10][3];
        for (int last = RangeForecastCalculator.CANDLES - 1; last < candles.size(); last++) {
            if (candles.get(last).openTime().plus(1, ChronoUnit.HOURS).isBefore(from)) continue;
            Result result;
            try {
                result = RangeForecastCalculator.forecast(
                        candles.subList(last + 1 - RangeForecastCalculator.CANDLES, last + 1));
            } catch (Refused refusal) {
                continue;
            }
            double[] moves = RangeForecastCalculator.moves(byTime, result.startsAt(), candles.get(last).close());
            if (moves == null) continue;
            for (int pips : new int[]{5, 10, 15, 20, 30, 40}) {
                double distance = pips * 0.0001;
                double chance = result.chances().of(distance);
                double usual = result.chances().usual(distance);
                for (double move : moves) {
                    int seen = move >= distance ? 1 : 0;
                    errors[0] += Math.pow(chance - seen, 2);
                    errors[1] += Math.pow(usual - seen, 2);
                    double[] ten = tens[Math.min(9, (int) (10 * chance))];
                    ten[0]++;
                    ten[1] += chance;
                    ten[2] += seen;
                }
            }
        }
        double gain = 100 * (1 - errors[0] / errors[1]);
        System.out.printf(Locale.ROOT, "TOUCH CHECK %s gain=%.1f%%%n", market, gain);
        if (gain <= 0) problems.add(market + " does not beat the usual frequency: " + gain);
        for (int index = 0; index < tens.length; index++) {
            double[] ten = tens[index];
            if (ten[0] == 0) continue;
            double stated = 100 * ten[1] / ten[0];
            double seen = 100 * ten[2] / ten[0];
            System.out.printf(Locale.ROOT, "TOUCH CHECK %s stated=%.1f seen=%.1f cases=%.0f%n", market, stated, seen, ten[0]);
            if (index >= 2 && index < 8 && Math.abs(stated - seen) > 5) {
                problems.add(market + " stated " + stated + " and seen " + seen);
            }
        }
    }

    private static void check(String market, List<String> problems) throws IOException {
        List<Candle> candles = hours(Path.of(System.getProperty("range.check.prices"), market));
        Instant from = Instant.parse(System.getProperty("range.check.from"));
        Map<Instant, Candle> byTime = new HashMap<>();
        candles.forEach(candle -> byTime.put(candle.openTime(), candle));
        int[] within = new int[RangeForecastCalculator.LEVELS.size()];
        TreeMap<Long, double[]> weeks = new TreeMap<>();
        int count = 0;
        int refused = 0;
        int unverifiable = 0;
        for (int last = RangeForecastCalculator.CANDLES - 1; last < candles.size(); last++) {
            if (candles.get(last).openTime().plus(1, ChronoUnit.HOURS).isBefore(from)) continue;
            Result result;
            try {
                result = RangeForecastCalculator.forecast(
                        candles.subList(last + 1 - RangeForecastCalculator.CANDLES, last + 1));
            } catch (Refused refusal) {
                refused++;
                continue;
            }
            Double real = RangeForecastCalculator.range(byTime, result.startsAt());
            if (real == null) {
                unverifiable++;
                continue;
            }
            count++;
            for (int level = 0; level < within.length; level++) if (real <= result.values()[level]) within[level]++;
            double[] week = weeks.computeIfAbsent((ChronoUnit.DAYS.between(Instant.EPOCH, result.startsAt()) + 3) / 7,
                    key -> new double[2]);
            week[0] += RangeForecastCalculator.loss(result.values(), real);
            week[1] += RangeForecastCalculator.loss(result.usual(), real);
        }
        double gain = gain(new ArrayList<>(weeks.values()));
        double[] resampled = new double[2000];
        Random random = new Random(1);
        List<double[]> all = new ArrayList<>(weeks.values());
        for (int turn = 0; turn < resampled.length; turn++) {
            List<double[]> drawn = new ArrayList<>();
            for (int index = 0; index < all.size(); index++) drawn.add(all.get(random.nextInt(all.size())));
            resampled[turn] = gain(drawn);
        }
        Arrays.sort(resampled);
        double[] seen = new double[within.length];
        for (int level = 0; level < seen.length; level++) seen[level] = 100.0 * within[level] / count;
        System.out.printf(Locale.ROOT, "RANGE CHECK %s candles=%d forecasts=%d refused=%d notVerifiable=%d weeks=%d"
                        + " gain=%.1f%% [%.1f ; %.1f] seen=%s first=%s last=%s%n", market, candles.size(), count, refused,
                unverifiable, weeks.size(), gain, resampled[50], resampled[1949], Arrays.toString(seen), from,
                candles.getLast().openTime());
        double eightOutOfTen = seen[RangeForecastCalculator.LEVELS.indexOf(80)];
        if (gain <= 0) problems.add(market + " does not beat the usual range: " + gain);
        if (eightOutOfTen < 75 || eightOutOfTen > 85) problems.add(market + " 8 times out of 10 was " + eightOutOfTen);
    }

    private static double gain(List<double[]> weeks) {
        return 100 * (1 - weeks.stream().mapToDouble(week -> week[0]).sum()
                / weeks.stream().mapToDouble(week -> week[1]).sum());
    }

    private static List<Candle> hours(Path folder) throws IOException {
        TreeMap<Instant, Candle> hours = new TreeMap<>();
        try (var files = Files.list(folder)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".csv")).sorted().toList()) {
                for (String line : Files.readAllLines(file).stream().skip(1).toList()) {
                    String[] values = line.split(",");
                    double high = Double.parseDouble(values[2]);
                    double low = Double.parseDouble(values[3]);
                    double close = Double.parseDouble(values[4]);
                    hours.merge(Instant.parse(values[0]).truncatedTo(ChronoUnit.HOURS),
                            new Candle(Instant.parse(values[0]).truncatedTo(ChronoUnit.HOURS), high, low, close),
                            (before, minute) -> new Candle(before.openTime(), Math.max(before.high(), minute.high()),
                                    Math.min(before.low(), minute.low()), minute.close()));
                }
            }
        }
        return List.copyOf(hours.values());
    }
}
