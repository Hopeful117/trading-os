package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The last candle closes outside the 24 candles before it, and these 24 candles were quiet: their range was among the
 * 25 % smallest of the last 480. No advantage is proven.
 */
@Component
public class BreakoutAfterAQuietDay implements IdeaRule {
    private static final int DAY = 24;
    private static final int COMPARED = 480;
    private static final double QUIET = 0.25;
    private static final int ATR = 14;

    @Override
    public String name() {
        return "BREAKOUT_AFTER_A_QUIET_DAY_V1";
    }

    @Override
    public List<String> markets() {
        return List.of("EUR/USD", "GBP/USD");
    }

    @Override
    public int neededCandles() {
        return DAY + COMPARED;
    }

    @Override
    public int candlesWithoutHole() {
        return DAY + 1;
    }

    @Override
    public BigDecimal stopInAtr() {
        return new BigDecimal("1.5");
    }

    @Override
    public BigDecimal targetInR() {
        return new BigDecimal("3");
    }

    @Override
    public PastTest pastTest() {
        return new PastTest(LocalDate.of(2021, 1, 3), LocalDate.of(2026, 6, 30), 1261, new BigDecimal("0.04"),
                new BigDecimal("-0.06"), new BigDecimal("0.14"), 35, "research/ml/plans/journal.jsonl");
    }

    @Override
    public Optional<Signal> read(List<Candle> candles) {
        int last = candles.size() - 1;
        if (candles.size() < neededCandles()) return Optional.empty();
        double high = high(candles, last);
        double low = low(candles, last);
        double close = candles.get(last).close();
        if (close <= high && close >= low) return Optional.empty();
        double range = high - low;
        double limit = quietUnder(candles, last);
        double atr = atr(candles);
        if (range >= limit || atr <= 0) return Optional.empty();
        Map<String, Double> facts = new LinkedHashMap<>();
        facts.put("close", close);
        facts.put("highOfThe24CandlesBefore", high);
        facts.put("lowOfThe24CandlesBefore", low);
        facts.put("rangeOfThe24CandlesBefore", range);
        facts.put("quietUnder", limit);
        facts.put("atr", atr);
        return Optional.of(new Signal(close > high ? TradeDirection.LONG : TradeDirection.SHORT, atr, facts));
    }

    @Override
    public Optional<Levels> next(List<Candle> candles) {
        int next = candles.size();
        if (next + 1 < neededCandles()) return Optional.empty();
        double high = high(candles, next);
        double low = low(candles, next);
        return high - low < quietUnder(candles, next) ? Optional.of(new Levels(high, low)) : Optional.empty();
    }

    /** A quarter of the last 480 days of 24 candles were smaller than this, the one before {@code end} included. */
    private static double quietUnder(List<Candle> candles, int end) {
        double[] ranges = new double[COMPARED];
        for (int index = 0; index < COMPARED; index++) {
            ranges[index] = high(candles, end - index) - low(candles, end - index);
        }
        return quarter(ranges);
    }

    /** Of the 24 candles before this one. */
    private static double high(List<Candle> candles, int end) {
        return candles.subList(end - DAY, end).stream().mapToDouble(Candle::high).max().orElseThrow();
    }

    private static double low(List<Candle> candles, int end) {
        return candles.subList(end - DAY, end).stream().mapToDouble(Candle::low).min().orElseThrow();
    }

    /** With a line between the two nearest values, like pandas. */
    private static double quarter(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        double position = QUIET * (sorted.length - 1);
        int below = (int) position;
        return sorted[below] + (sorted[below + 1] - sorted[below]) * (position - below);
    }

    private static double atr(List<Candle> candles) {
        double sum = 0;
        for (int index = candles.size() - ATR; index < candles.size(); index++) {
            double previous = candles.get(index - 1).close();
            sum += Math.max(candles.get(index).high(), previous) - Math.min(candles.get(index).low(), previous);
        }
        return sum / ATR;
    }
}
