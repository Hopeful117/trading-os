package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

class RangeForecastReplayTest {
    /**
     * Not a test: writes the forecast of Story 0291 that each past hour would have given (Story 0317).
     * {@code mvn surefire:test -Dtest=RangeForecastReplayTest -Dforecast.hours=DIR -Dforecast.out=DIR}, with the files
     * {@code eurusd.csv} and {@code gbpusd.csv} of hours: timestamp,open,high,low,close.
     */
    @Test
    @EnabledIfSystemProperty(named = "forecast.out", matches = ".+")
    void replaysThePast() throws IOException {
        Path out = Files.createDirectories(Path.of(System.getProperty("forecast.out")));
        for (String market : List.of("eurusd", "gbpusd")) {
            List<Candle> candles = Files.readAllLines(Path.of(System.getProperty("forecast.hours"), market + ".csv"))
                    .stream().skip(1).map(line -> line.split(",")).map(cells -> new Candle(Instant.parse(cells[0]),
                            Double.parseDouble(cells[2]), Double.parseDouble(cells[3]), Double.parseDouble(cells[4])))
                    .toList();
            try (PrintWriter writer = new PrintWriter(Files.newBufferedWriter(out.resolve(market + ".csv")))) {
                writer.println("timestamp,p10,p50,p80,p90");
                for (int end = RangeForecastCalculator.CANDLES; end <= candles.size(); end++) {
                    try {
                        var result = RangeForecastCalculator.forecast(
                                candles.subList(end - RangeForecastCalculator.CANDLES, end));
                        writer.println(result.startsAt() + "," + Arrays.stream(result.values())
                                .mapToObj(Double::toString).collect(Collectors.joining(",")));
                    } catch (RangeForecastCalculator.Refused refused) {
                        // No forecast was given at this hour: nothing to improve.
                    }
                }
            }
        }
    }
}
