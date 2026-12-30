package com.hope.trading.market_intelligence.application.forecast;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.DoubleStream;

/**
 * Forecasts the distance between the high and the low of the next four hours (Story 0291). The same candles always
 * give the same forecast. It says nothing about the direction.
 *
 * <p>A regression on the logarithm of the range, with the hour of the day, the ATR of 14 hours, the range of the last
 * 24 candles and the average range of the last 120. The spread of its past errors gives the chances.</p>
 */
public final class RangeForecastCalculator {
    /** Changes with the method, so that the results of two methods are never mixed. */
    public static final String METHOD = "RANGE_4H_V1";
    public static final int HOURS = 4;
    /** How many times out of 100 the range stays within the value. */
    public static final List<Integer> LEVELS = List.of(10, 50, 80, 90);
    /** One request to the provider. */
    public static final int CANDLES = 720;
    static final int MINIMUM_WINDOWS = 300;
    private static final int ATR = 14;
    private static final int DAY = 24;
    private static final int WARM_UP = 120;
    private static final int INPUTS = 3;
    private static final int COLUMNS = 24 + INPUTS;
    private static final double RIDGE = 0.1;
    private static final Duration HOUR = Duration.ofHours(1);
    /** The markets of cTrader close and pause at fixed hours of New York, also after a change of hour. */
    private static final ZoneId MARKET_ZONE = ZoneId.of("America/New_York");

    private RangeForecastCalculator() { }

    /** One finished candle of one hour. */
    public record Candle(Instant openTime, double high, double low, double close) { }

    /** The values follow {@link #LEVELS}. The usual values are those of the same hour, without the regression. */
    public record Result(Instant startsAt, Instant endsAt, double atr, double[] values, double[] usual, int windows,
                         Chances chances) { }

    /**
     * The past moves of four hours, up and down together, because the direction is not forecast (Story 0293). They are
     * compared with the range expected at their time. The usual moves are those of the same hour.
     */
    public record Chances(double expectedRange, double[] pastMoves, double[] usualMoves) {
        /** The chance, from 0 to 1, that the price moves at least this far to one side in the four hours. */
        public double of(double distance) {
            return share(pastMoves, distance / expectedRange);
        }

        /** How often it happened at this hour, whatever the state of the market. */
        public double usual(double distance) {
            return share(usualMoves, distance);
        }

        private static double share(double[] moves, double distance) {
            return Arrays.stream(moves).filter(move -> move >= distance).count() / (double) moves.length;
        }
    }

    public enum Refusal { NOT_ENOUGH_CANDLES, MARKET_CLOSES }

    public static final class Refused extends RuntimeException {
        private final transient Refusal reason;

        Refused(Refusal reason) {
            super(reason.name());
            this.reason = reason;
        }

        public Refusal reason() {
            return reason;
        }
    }

    private record Window(int hour, double[] inputs, double range, double up, double down) { }

    /** The candles are finished, of one hour, from the oldest to the newest. The forecast starts after the last one. */
    public static Result forecast(List<Candle> candles) {
        if (candles.size() <= WARM_UP) throw new Refused(Refusal.NOT_ENOUGH_CANDLES);
        int last = candles.size() - 1;
        Instant start = candles.get(last).openTime().plus(HOUR);
        Map<Instant, Candle> byTime = new HashMap<>();
        candles.forEach(candle -> byTime.put(candle.openTime(), candle));

        double[] trueRanges = trueRanges(candles);
        List<Window> windows = new ArrayList<>();
        for (int index = WARM_UP; index <= last - HOURS; index++) {
            Double range = range(byTime, candles.get(index).openTime().plus(HOUR));
            double[] inputs = inputs(candles, trueRanges, index);
            if (range != null && range > 0 && inputs != null) {
                double[] moves = moves(byTime, candles.get(index).openTime().plus(HOUR), candles.get(index).close());
                windows.add(new Window(hour(candles, index), inputs, range, moves[0], moves[1]));
            }
        }
        double[] now = inputs(candles, trueRanges, last);
        if (windows.size() < MINIMUM_WINDOWS || now == null) throw new Refused(Refusal.NOT_ENOUGH_CANDLES);
        if (closesWithin(byTime, start)) throw new Refused(Refusal.MARKET_CLOSES);

        int hour = hour(candles, last);
        double[] sameHour = windows.stream().filter(window -> window.hour() == hour)
                .mapToDouble(Window::range).sorted().toArray();
        if (sameHour.length == 0) throw new Refused(Refusal.MARKET_CLOSES);

        double[] centre = new double[INPUTS];
        double centreOfRange = 0;
        for (Window window : windows) {
            for (int input = 0; input < INPUTS; input++) centre[input] += window.inputs()[input] / windows.size();
            centreOfRange += Math.log(window.range()) / windows.size();
        }
        double[] weights = fit(windows, centre, centreOfRange);
        double[] errors = new double[windows.size()];
        double[] pastMoves = new double[2 * windows.size()];
        for (int index = 0; index < errors.length; index++) {
            Window window = windows.get(index);
            double forecast = centreOfRange + predict(weights, window.hour(), window.inputs(), centre);
            errors[index] = Math.log(window.range()) - forecast;
            pastMoves[2 * index] = window.up() / Math.exp(forecast);
            pastMoves[2 * index + 1] = window.down() / Math.exp(forecast);
        }
        Arrays.sort(errors);
        double expected = centreOfRange + predict(weights, hour, now, centre);
        return new Result(start, start.plus(Duration.ofHours(HOURS)), Math.exp(now[0]),
                LEVELS.stream().mapToDouble(level -> Math.exp(expected + quantile(errors, level / 100.0))).toArray(),
                LEVELS.stream().mapToDouble(level -> quantile(sameHour, level / 100.0)).toArray(), windows.size(),
                new Chances(Math.exp(expected), pastMoves, windows.stream().filter(window -> window.hour() == hour)
                        .flatMapToDouble(window -> DoubleStream.of(window.up(), window.down())).toArray()));
    }

    /** The real range of the four hours, or null when a candle is missing. */
    static Double range(Map<Instant, Candle> candles, Instant start) {
        double[] moves = moves(candles, start, 0);
        return moves == null ? null : moves[0] + moves[1];
    }

    /** How far the price went above and below this price in the four hours, or null when a candle is missing. */
    static double[] moves(Map<Instant, Candle> candles, Instant start, double price) {
        double high = Double.NEGATIVE_INFINITY;
        double low = Double.POSITIVE_INFINITY;
        for (int hour = 0; hour < HOURS; hour++) {
            Candle candle = candles.get(start.plus(HOUR.multipliedBy(hour)));
            if (candle == null) return null;
            high = Math.max(high, candle.high());
            low = Math.min(low, candle.low());
        }
        return new double[]{high - price, price - low};
    }

    /** The cost of a forecast, lower is better: it rises with the distance and with wrongly stated chances. */
    static double loss(double[] values, double real) {
        double loss = 0;
        for (int index = 0; index < values.length; index++) {
            double chance = LEVELS.get(index) / 100.0;
            double error = real - values[index];
            loss += Math.max(chance * error, (chance - 1) * error);
        }
        return loss;
    }

    /** Closed at the same time in both previous weeks: one week alone can be a holiday. The weekend is always closed. */
    private static boolean closesWithin(Map<Instant, Candle> candles, Instant start) {
        boolean everyDay = candles.keySet().stream()
                .anyMatch(open -> open.atZone(ZoneOffset.UTC).getDayOfWeek() == DayOfWeek.SATURDAY);
        for (int hour = 0; hour < HOURS; hour++) {
            var local = start.plus(HOUR.multipliedBy(hour)).atZone(MARKET_ZONE);
            boolean weekend = local.getDayOfWeek() == DayOfWeek.SATURDAY
                    || local.getDayOfWeek() == DayOfWeek.FRIDAY && local.getHour() >= 17
                    || local.getDayOfWeek() == DayOfWeek.SUNDAY && local.getHour() < 17;
            if (weekend && !everyDay) return true;
            if (!candles.containsKey(local.minusWeeks(1).toInstant())
                    && !candles.containsKey(local.minusWeeks(2).toInstant())) return true;
        }
        return false;
    }

    private static int hour(List<Candle> candles, int index) {
        return candles.get(index).openTime().plus(HOUR).atZone(ZoneOffset.UTC).getHour();
    }

    private static double[] trueRanges(List<Candle> candles) {
        double[] ranges = new double[candles.size()];
        for (int index = 1; index < ranges.length; index++) {
            double previous = candles.get(index - 1).close();
            ranges[index] = Math.max(candles.get(index).high(), previous) - Math.min(candles.get(index).low(), previous);
        }
        return ranges;
    }

    /** Null when the price did not move at all. */
    private static double[] inputs(List<Candle> candles, double[] trueRanges, int index) {
        double high = Double.NEGATIVE_INFINITY;
        double low = Double.POSITIVE_INFINITY;
        for (Candle candle : candles.subList(index - DAY + 1, index + 1)) {
            high = Math.max(high, candle.high());
            low = Math.min(low, candle.low());
        }
        double atr = Arrays.stream(trueRanges, index - ATR + 1, index + 1).average().orElse(0);
        double week = Arrays.stream(trueRanges, index - WARM_UP + 1, index + 1).average().orElse(0);
        return atr > 0 && high > low && week > 0
                ? new double[]{Math.log(atr), Math.log(high - low), Math.log(week)} : null;
    }

    private static double predict(double[] weights, int hour, double[] inputs, double[] centre) {
        double value = weights[hour];
        for (int input = 0; input < INPUTS; input++) value += weights[24 + input] * (inputs[input] - centre[input]);
        return value;
    }

    /** Least squares. The small penalty keeps an hour without a window at the average. */
    private static double[] fit(List<Window> windows, double[] centre, double centreOfRange) {
        double[][] matrix = new double[COLUMNS][COLUMNS + 1];
        for (int column = 0; column < COLUMNS; column++) matrix[column][column] = RIDGE;
        for (Window window : windows) {
            double[] row = new double[COLUMNS];
            row[window.hour()] = 1;
            for (int input = 0; input < INPUTS; input++) row[24 + input] = window.inputs()[input] - centre[input];
            double target = Math.log(window.range()) - centreOfRange;
            for (int line = 0; line < COLUMNS; line++) {
                if (row[line] == 0) continue;
                for (int column = 0; column < COLUMNS; column++) matrix[line][column] += row[line] * row[column];
                matrix[line][COLUMNS] += row[line] * target;
            }
        }
        // The matrix is symmetric and positive, so no exchange of lines is needed.
        for (int pivot = 0; pivot < COLUMNS; pivot++) {
            for (int line = 0; line < COLUMNS; line++) {
                if (line == pivot) continue;
                double factor = matrix[line][pivot] / matrix[pivot][pivot];
                for (int column = pivot; column <= COLUMNS; column++) {
                    matrix[line][column] -= factor * matrix[pivot][column];
                }
            }
        }
        double[] weights = new double[COLUMNS];
        for (int column = 0; column < COLUMNS; column++) weights[column] = matrix[column][COLUMNS] / matrix[column][column];
        return weights;
    }

    private static double quantile(double[] sorted, double chance) {
        double position = chance * (sorted.length - 1);
        int below = (int) Math.floor(position);
        int above = Math.min(below + 1, sorted.length - 1);
        return sorted[below] + (position - below) * (sorted[above] - sorted[below]);
    }
}
