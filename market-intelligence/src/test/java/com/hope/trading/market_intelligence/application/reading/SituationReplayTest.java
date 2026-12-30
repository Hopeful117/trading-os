package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class SituationReplayTest {
    private static final Instant START = Instant.parse("2027-01-04T00:00:00Z");

    @Test
    void readsOnlyWhatWasFinishedAtThatTime() {
        Map<String, List<OhlcResponse>> all = prices(2000);
        Instant now = START.plus(Duration.ofHours(1500)).plusSeconds(120);
        Map<String, List<OhlcResponse>> past = new HashMap<>();
        all.forEach((interval, values) -> past.put(interval,
                values.stream().filter(value -> !value.closeTime().isAfter(now)).toList()));

        assertThat(new SituationReplay(all).read(now)).isEqualTo(new SituationReplay(past).read(now))
                .startsWith("OK,");
    }

    @Test
    void findsTheSameSituationsWithTheShortestTimeframe() {
        Map<String, List<OhlcResponse>> without = prices(2000);
        Map<String, List<OhlcResponse>> with = new HashMap<>(without);
        with.put("FIFTEEN_MINUTES", without.get("ONE_HOUR").stream().flatMap(hour -> Stream.of(0, 1, 2, 3)
                .map(quarter -> SituationReplay.candle("FIFTEEN_MINUTES",
                        hour.openTime().plus(Duration.ofMinutes(15L * quarter)), Duration.ofMinutes(15), hour.open(),
                        hour.high(), hour.low(), hour.close()))).toList());
        SituationReplay shortest = new SituationReplay(with);
        SituationReplay replayed = new SituationReplay(without);
        boolean found = false;
        for (int hour = 1000; hour < 1500; hour += 7) {
            Instant now = START.plus(Duration.ofHours(hour)).plusSeconds(120);
            String line = replayed.read(now);
            assertThat(line.substring(line.indexOf(',')))
                    .isEqualTo(shortest.read(now).replaceFirst("^[^,]*", ""));
            found |= line.length() > 3;
        }
        assertThat(found).isTrue();
    }

    /** Invented prices: slow waves with a small drift. */
    private static Map<String, List<OhlcResponse>> prices(int hours) {
        List<OhlcResponse> hourly = new ArrayList<>();
        BigDecimal last = price(0);
        for (int hour = 0; hour < hours; hour++) {
            BigDecimal next = price(hour + 1);
            hourly.add(SituationReplay.candle("ONE_HOUR", START.plus(Duration.ofHours(hour)), Duration.ofHours(1),
                    last, last.max(next).add(new BigDecimal("0.0004")), last.min(next).subtract(new BigDecimal("0.0004")),
                    next));
            last = next;
        }
        Map<String, List<OhlcResponse>> prices = new HashMap<>();
        prices.put("ONE_HOUR", hourly);
        prices.put("FOUR_HOURS", grouped(hourly, "FOUR_HOURS", 4));
        prices.put("ONE_DAY", grouped(hourly, "ONE_DAY", 24));
        return prices;
    }

    private static BigDecimal price(int hour) {
        return BigDecimal.valueOf(1.1 + 0.000005 * hour + 0.004 * Math.sin(hour / 17.0)
                + 0.0015 * Math.sin(hour / 3.0)).setScale(5, java.math.RoundingMode.HALF_UP);
    }

    private static List<OhlcResponse> grouped(List<OhlcResponse> hourly, String interval, int size) {
        List<OhlcResponse> grouped = new ArrayList<>();
        for (int start = 0; start + size <= hourly.size(); start += size) {
            List<OhlcResponse> part = hourly.subList(start, start + size);
            grouped.add(SituationReplay.candle(interval, part.getFirst().openTime(), Duration.ofHours(size),
                    part.getFirst().open(), part.stream().map(OhlcResponse::high).max(BigDecimal::compareTo).orElseThrow(),
                    part.stream().map(OhlcResponse::low).min(BigDecimal::compareTo).orElseThrow(),
                    part.getLast().close()));
        }
        return grouped;
    }

    /**
     * Not a test: writes the situations of each past hour.
     * {@code mvn surefire:test -Dtest=SituationReplayTest -Dreplay.hours=DIR -Dreplay.long=DIR -Dreplay.out=DIR}
     * with the 1-hour files {@code eurusd-YEAR.csv} in the first and {@code eurusd-h4-*.csv} and
     * {@code eurusd-d1-*.csv} in the second.
     */
    @Test
    @EnabledIfSystemProperty(named = "replay.out", matches = ".+")
    void replaysThePast() throws IOException {
        Path out = Files.createDirectories(Path.of(System.getProperty("replay.out")));
        for (String market : List.of("eurusd", "gbpusd")) {
            Map<String, List<OhlcResponse>> candles = Map.of(
                    "ONE_HOUR", SituationReplay.load("ONE_HOUR", Duration.ofHours(1),
                            files("replay.hours", market + "-2")),
                    "FOUR_HOURS", SituationReplay.load("FOUR_HOURS", Duration.ofHours(4),
                            files("replay.long", market + "-h4-")),
                    "ONE_DAY", SituationReplay.load("ONE_DAY", Duration.ofDays(1),
                            files("replay.long", market + "-d1-")));
            SituationReplay replay = new SituationReplay(candles);
            try (PrintWriter writer = new PrintWriter(Files.newBufferedWriter(out.resolve(market + ".csv")))) {
                writer.println("timestamp,status,situations");
                for (OhlcResponse hour : candles.get("ONE_HOUR")) {
                    writer.println(hour.openTime() + "," + replay.read(hour.closeTime().plusSeconds(120)));
                }
            }
        }
    }

    private static List<Path> files(String property, String prefix) throws IOException {
        try (Stream<Path> found = Files.list(Path.of(System.getProperty(property)))) {
            return found.filter(path -> path.getFileName().toString().startsWith(prefix)
                    && path.getFileName().toString().endsWith(".csv")).sorted().toList();
        }
    }
}
