package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Hourly candles of an invented market that closes on Friday at 17:00 in New York and moves more in the afternoon. */
final class ForecastCandles {
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private ForecastCandles() { }

    static List<Candle> until(Instant end, int count) {
        List<Candle> candles = new ArrayList<>();
        for (Instant open = end.minus(Duration.ofHours(1)); candles.size() < count; open = open.minus(Duration.ofHours(1))) {
            if (isOpen(open)) candles.addFirst(candle(open));
        }
        return candles;
    }

    static boolean isOpen(Instant open) {
        ZonedDateTime local = open.atZone(NEW_YORK);
        return switch (local.getDayOfWeek()) {
            case SATURDAY -> false;
            case FRIDAY -> local.getHour() < 17;
            case SUNDAY -> local.getHour() >= 17;
            default -> true;
        };
    }

    /** The same hour always gives the same candle. */
    static Candle candle(Instant open) {
        Random random = new Random(open.getEpochSecond() * 31);
        int hour = open.atZone(java.time.ZoneOffset.UTC).getHour();
        double size = (hour >= 12 && hour < 17 ? 0.0020 : 0.0008) * (0.6 + 0.8 * random.nextDouble());
        double middle = 1.10 + 0.0005 * random.nextDouble();
        return new Candle(open, middle + size / 2, middle - size / 2, middle);
    }

}
