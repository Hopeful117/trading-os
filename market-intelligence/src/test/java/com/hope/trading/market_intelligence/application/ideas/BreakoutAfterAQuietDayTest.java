package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;
import com.hope.trading.market_intelligence.application.ideas.IdeaRule.Signal;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class BreakoutAfterAQuietDayTest {
    /** Invented prices, with the answers of plan_bench.ideas in research/ml. */
    private static final Path BENCH = Path.of("src/test/resources/ideas/breakout-after-a-quiet-day-v1.csv");
    private final BreakoutAfterAQuietDay rule = new BreakoutAfterAQuietDay();

    @Test
    void givesTheSameAnswersAsTheTestBench() throws IOException {
        assertThat(compare(BENCH)).isEqualTo(13);
    }

    @Test
    void givesNothingWithOneCandleTooFew() throws IOException {
        List<Candle> candles = new ArrayList<>();
        for (String line : lines(BENCH)) {
            candles.add(candle(line.split(",")));
            if (candles.size() < 504) continue;
            List<Candle> needed = candles.subList(candles.size() - 504, candles.size());
            if (rule.read(needed).isEmpty()) continue;
            assertThat(rule.read(needed)).isEqualTo(rule.read(candles));
            assertThat(rule.read(needed.subList(1, 504))).isEmpty();
            return;
        }
        throw new AssertionError("no signal in the file");
    }

    @Test
    void announcesEveryIdeaBeforeItsCandleEnds() throws IOException {
        List<Candle> candles = new ArrayList<>();
        int signals = 0;
        for (String line : lines(BENCH)) {
            Candle candle = candle(line.split(","));
            Optional<IdeaRule.Levels> levels = rule.next(candles);
            candles.add(candle);
            Optional<Signal> signal = rule.read(candles);
            boolean beyond = levels.map(value -> candle.close() > value.above() || candle.close() < value.below())
                    .orElse(false);
            assertThat(beyond).as(line).isEqualTo(signal.isPresent());
            if (signal.isPresent()) signals++;
        }
        assertThat(signals).isEqualTo(13);
    }

    private int compare(Path file) throws IOException {
        List<Candle> candles = new ArrayList<>();
        int signals = 0;
        for (String line : lines(file)) {
            String[] values = line.split(",");
            candles.add(candle(values));
            if (candles.size() < rule.neededCandles()) continue;
            Optional<Signal> signal = rule.read(candles.subList(candles.size() - 504, candles.size()));
            int side = signal.map(value -> value.direction() == TradeDirection.LONG ? 1 : -1).orElse(0);
            assertThat(side).as(line).isEqualTo(Integer.parseInt(values[4]));
            signal.ifPresent(value -> assertThat(value.atr()).isCloseTo(Double.parseDouble(values[5]), within(2e-9)));
            signals += Math.abs(side);
        }
        return signals;
    }

    private static List<String> lines(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file);
        return lines.subList(1, lines.size());
    }

    private static Candle candle(String[] values) {
        return new Candle(Instant.parse(values[0]), Double.parseDouble(values[1]), Double.parseDouble(values[2]),
                Double.parseDouble(values[3]));
    }
}
