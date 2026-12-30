package com.hope.trading.market_data.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The spread of one market during one finished hour. The same prices always give the same result. */
public record HourlySpread(Instant hourStart, BigDecimal average, BigDecimal maximum, int measuredMinutes) {
    /** After this time without a new price, the spread is not known: the recording may have stopped. */
    public static final Duration LONGEST_VALIDITY = Duration.ofMinutes(1);
    private static final int SCALE = 18;

    public record Quote(Instant at, BigDecimal bid, BigDecimal ask) {
        private boolean usable() {
            return bid != null && ask != null && bid.signum() > 0 && ask.compareTo(bid) >= 0;
        }
    }

    /**
     * Each spread counts for the time it stayed valid. The quotes are in order of time, and can start before the hour,
     * because the last one before it is still valid at its beginning.
     */
    public static Optional<HourlySpread> measure(Instant hourStart, List<Quote> quotes) {
        Instant hourEnd = hourStart.plus(Duration.ofHours(1));
        BigDecimal weighted = BigDecimal.ZERO;
        BigDecimal maximum = BigDecimal.ZERO;
        long total = 0;
        Set<Long> minutes = new HashSet<>();
        for (int index = 0; index < quotes.size(); index++) {
            Quote quote = quotes.get(index);
            if (!quote.usable()) continue;
            if (!quote.at().isBefore(hourStart) && quote.at().isBefore(hourEnd)) {
                minutes.add(Duration.between(hourStart, quote.at()).toMinutes());
            }
            Instant from = later(quote.at(), hourStart);
            Instant to = earlier(quote.at().plus(LONGEST_VALIDITY), hourEnd);
            if (index + 1 < quotes.size()) to = earlier(to, quotes.get(index + 1).at());
            if (!from.isBefore(to)) continue;
            long micros = Duration.between(from, to).toNanos() / 1_000;
            BigDecimal spread = quote.ask().subtract(quote.bid());
            weighted = weighted.add(spread.multiply(BigDecimal.valueOf(micros)));
            maximum = maximum.max(spread);
            total += micros;
        }
        return total == 0 ? Optional.empty() : Optional.of(new HourlySpread(hourStart,
                weighted.divide(BigDecimal.valueOf(total), SCALE, RoundingMode.HALF_UP).min(maximum),
                maximum, minutes.size()));
    }

    private static Instant later(Instant first, Instant second) {
        return first.isAfter(second) ? first : second;
    }

    private static Instant earlier(Instant first, Instant second) {
        return first.isBefore(second) ? first : second;
    }
}
