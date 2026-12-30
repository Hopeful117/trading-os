package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import com.hope.trading.market_intelligence.application.reading.DayAndWeek.Period;
import com.hope.trading.market_intelligence.application.reading.MarketReading.ReferencePrice;
import com.hope.trading.market_intelligence.application.reading.MarketReading.TimeframeStatus;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.time.DayOfWeek;
import java.util.*;

/** Calculates the day and the week from daily candles. It uses the times of the candles, never a fixed hour. */
final class DayAndWeekCalculator {
    /** Longer than a weekend with a holiday: beyond it, the last day is too old to be a reference. */
    private static final Duration MAX_AGE = Duration.ofDays(4);
    private static final Duration HALF_DAY = Duration.ofHours(12);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private DayAndWeekCalculator() { }

    /** The intraday candles give the current day when the provider returns only finished daily candles. */
    static DayAndWeek calculate(Optional<List<OhlcResponse>> daily, List<OhlcResponse> intraday, ReferencePrice price,
                                Instant now, int decimals) {
        if (daily.isEmpty()) return DayAndWeek.without(TimeframeStatus.UNAVAILABLE);
        NavigableMap<Instant, OhlcResponse> days = new TreeMap<>();
        for (OhlcResponse candle : daily.get()) {
            if (candle.synthetic() || candle.openTime().isAfter(now)) continue;
            if (!coherent(candle)) return DayAndWeek.without(TimeframeStatus.UNAVAILABLE);
            days.put(candle.openTime(), candle);
        }
        if (days.isEmpty()) return DayAndWeek.without(TimeframeStatus.MISSING);
        if (!days.lastEntry().getValue().closeTime().isAfter(now)) {
            currentDay(days.lastEntry().getValue(), intraday, now).ifPresent(day -> days.put(day.openTime(), day));
        }

        List<OhlcResponse> all = List.copyOf(days.values());
        OhlcResponse last = all.getLast();
        boolean open = last.closeTime().isAfter(now);
        List<OhlcResponse> finished = open ? all.subList(0, all.size() - 1) : all;
        BigDecimal reached = open && !price.observedAt().isBefore(last.openTime()) ? price.price() : null;

        Period currentDay = open ? period(List.of(last), reached, price.price(), true) : null;
        Period previousDay = finished.isEmpty() ? null
                : period(List.of(finished.getLast()), null, price.price(), false);
        LocalDate thisWeek = week(open ? last.openTime().plus(HALF_DAY) : now);
        BigDecimal usual = usualRange(finished);
        return new DayAndWeek(status(finished, last, now), previousDay, currentDay,
                previousWeek(all, thisWeek, price.price()),
                week(all, thisWeek, reached, price.price(), open),
                usual == null ? null : usual.setScale(decimals, RoundingMode.HALF_UP), DayAndWeek.USUAL_RANGE_DAYS,
                currentDay == null ? null : percent(currentDay.high().subtract(currentDay.low()), usual));
    }

    /**
     * cTrader does not return the day that is not finished. It starts with the first candle after the last finished
     * day. An older candle must prove that no candle of the day is missing.
     */
    private static Optional<OhlcResponse> currentDay(OhlcResponse lastDay, List<OhlcResponse> intraday, Instant now) {
        List<OhlcResponse> known = intraday.stream()
                .filter(candle -> !candle.synthetic() && !candle.openTime().isAfter(now) && coherent(candle))
                .sorted(Comparator.comparing(OhlcResponse::openTime).thenComparing(OhlcResponse::closeTime)).toList();
        List<OhlcResponse> today = known.stream()
                .filter(candle -> !candle.openTime().isBefore(lastDay.closeTime())).toList();
        if (today.isEmpty() || today.size() == known.size()) return Optional.empty();
        OhlcResponse first = today.getFirst();
        Instant end = first.openTime().plus(Duration.ofDays(1));
        // Another day has finished since, and its daily candle is missing.
        if (!end.isAfter(now)) return Optional.empty();
        return Optional.of(new OhlcResponse(first.marketId(), first.provider(), first.symbol(), lastDay.interval(),
                first.openTime(), end, first.open(),
                today.stream().map(OhlcResponse::high).max(Comparator.naturalOrder()).orElseThrow(),
                today.stream().map(OhlcResponse::low).min(Comparator.naturalOrder()).orElseThrow(),
                today.getLast().close(), null, null, null, false, now));
    }

    /** In percent of a usual day. Absent without a usual day. */
    static BigDecimal percent(BigDecimal range, BigDecimal usual) {
        return usual == null || usual.signum() == 0 ? null
                : range.multiply(HUNDRED).divide(usual, 2, RoundingMode.HALF_UP);
    }

    private static TimeframeStatus status(List<OhlcResponse> finished, OhlcResponse last, Instant now) {
        if (last.closeTime().plus(MAX_AGE).isBefore(now)) return TimeframeStatus.STALE;
        return finished.size() < DayAndWeek.USUAL_RANGE_DAYS
                ? TimeframeStatus.INSUFFICIENT_HISTORY : TimeframeStatus.AVAILABLE;
    }

    private static BigDecimal usualRange(List<OhlcResponse> finished) {
        if (finished.size() < DayAndWeek.USUAL_RANGE_DAYS) return null;
        return finished.subList(finished.size() - DayAndWeek.USUAL_RANGE_DAYS, finished.size()).stream()
                .map(day -> day.high().subtract(day.low())).reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(DayAndWeek.USUAL_RANGE_DAYS), MathContext.DECIMAL64);
    }

    private static Period previousWeek(List<OhlcResponse> days, LocalDate thisWeek, BigDecimal price) {
        return days.stream().map(day -> week(day.openTime().plus(HALF_DAY)))
                .filter(week -> week.isBefore(thisWeek)).max(Comparator.naturalOrder())
                .map(week -> week(days, week, null, price, false)).orElse(null);
    }

    /** Only a whole week is returned: an older day must prove that its first day is not missing. */
    private static Period week(List<OhlcResponse> days, LocalDate week, BigDecimal reached, BigDecimal price,
                               boolean unfinished) {
        List<OhlcResponse> content = days.stream()
                .filter(day -> week(day.openTime().plus(HALF_DAY)).equals(week)).toList();
        boolean whole = week(days.getFirst().openTime().plus(HALF_DAY)).isBefore(week);
        return content.isEmpty() || !whole ? null : period(content, reached, price, unfinished);
    }

    /** The middle of a day gives its date: a candle that opens on Sunday evening is the one of Monday. */
    private static LocalDate week(Instant middleOfDay) {
        return middleOfDay.atZone(ZoneOffset.UTC).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /** The price can already be beyond the last candle received. */
    private static Period period(List<OhlcResponse> days, BigDecimal reached, BigDecimal price, boolean unfinished) {
        BigDecimal high = days.stream().map(OhlcResponse::high).max(Comparator.naturalOrder()).orElseThrow();
        BigDecimal low = days.stream().map(OhlcResponse::low).min(Comparator.naturalOrder()).orElseThrow();
        if (reached != null) {
            high = high.max(reached);
            low = low.min(reached);
        }
        return new Period(days.getFirst().openTime(), days.getFirst().open(), high, low,
                unfinished ? null : days.getLast().close(), high.subtract(price), low.subtract(price));
    }

    private static boolean coherent(OhlcResponse candle) {
        return candle.low() != null && candle.high() != null && candle.open() != null && candle.close() != null
                && candle.low().signum() > 0 && candle.high().compareTo(candle.low()) >= 0;
    }
}
