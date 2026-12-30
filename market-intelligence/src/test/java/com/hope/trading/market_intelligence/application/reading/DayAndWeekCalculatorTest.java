package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import com.hope.trading.market_intelligence.application.reading.DayAndWeek.Reference;
import com.hope.trading.market_intelligence.application.reading.DayAndWeek.ReferenceType;
import com.hope.trading.market_intelligence.application.reading.MarketReading.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class DayAndWeekCalculatorTest {
    private static final UUID MARKET = UUID.randomUUID();

    /** Tuesday 29 December 2026. The candles open at 22:00 UTC the evening before, as on a forex chart in winter. */
    @Test
    void readsTheDayAndTheWeekOnATuesday() {
        DayAndWeek value = calculate(forex("2026-12-28T22:00:00Z", 20), "1.1010", "2026-12-29T14:05:00Z");

        assertThat(value.status()).isEqualTo(TimeframeStatus.AVAILABLE);
        assertThat(value.currentDay().start()).isEqualTo("2026-12-28T22:00:00Z");
        assertThat(value.currentDay().close()).isNull();
        assertThat(value.previousDay().start()).isEqualTo("2026-12-27T22:00:00Z");
        assertThat(value.previousDay().close()).isNotNull();
        assertThat(value.currentWeek().start()).isEqualTo("2026-12-27T22:00:00Z");
        assertThat(value.previousWeek().start()).isEqualTo("2026-12-20T22:00:00Z");
        assertThat(value.usualDailyRange()).isEqualByComparingTo("0.0100");
        assertThat(value.usualRangeUsedPercent()).isEqualByComparingTo("100");
        assertThat(value.previousDay().highDistance())
                .isEqualByComparingTo(value.previousDay().high().subtract(new BigDecimal("1.1010")));
    }

    @Test
    void onAMondayThePreviousDayIsFridayAndThePreviousWeekIsTheOneBefore() {
        List<OhlcResponse> days = forex("2026-12-27T22:00:00Z", 20);
        // From Sunday evening, before midnight, the new day and the new week have begun.
        for (String now : List.of("2026-12-27T22:30:00Z", "2026-12-28T09:00:00Z")) {
            DayAndWeek value = calculate(days, "1.1000", now);

            assertThat(value.previousDay().start()).isEqualTo("2026-12-24T22:00:00Z");
            assertThat(value.currentWeek().start()).isEqualTo("2026-12-27T22:00:00Z");
            assertThat(value.previousWeek().start()).isEqualTo("2026-12-20T22:00:00Z");
        }
    }

    @Test
    void afterTheFridayCloseThereIsNoCurrentDay() {
        DayAndWeek value = calculate(forex("2026-12-24T22:00:00Z", 20), "1.1000", "2026-12-25T23:00:00Z");

        assertThat(value.status()).isEqualTo(TimeframeStatus.AVAILABLE);
        assertThat(value.currentDay()).isNull();
        assertThat(value.usualRangeUsedPercent()).isNull();
        assertThat(value.previousDay().start()).isEqualTo("2026-12-24T22:00:00Z");
        assertThat(value.usualDailyRange()).isNotNull();
    }

    /** New York leaves daylight saving time on Sunday 1 November 2026: the opening moves from 21:00 to 22:00 UTC. */
    @Test
    void followsTheTimeOfTheCandlesWhenTheClockChanges() {
        List<OhlcResponse> days = new ArrayList<>(forex("2026-10-29T21:00:00Z", 18));
        days.add(day("2026-11-01T22:00:00Z", "1.1050", "1.0950"));
        DayAndWeek value = calculate(days, "1.1000", "2026-11-02T10:00:00Z");

        assertThat(value.previousDay().start()).isEqualTo("2026-10-29T21:00:00Z");
        assertThat(value.currentWeek().start()).isEqualTo("2026-11-01T22:00:00Z");
        assertThat(value.previousWeek().start()).isEqualTo("2026-10-25T21:00:00Z");
    }

    @Test
    void keepsSaturdayAndSundayInTheWeekOfAMarketThatNeverCloses() {
        List<OhlcResponse> days = new ArrayList<>();
        Instant first = Instant.parse("2026-12-10T00:00:00Z");
        for (int index = 0; index < 20; index++) {
            days.add(day(first.plus(Duration.ofDays(index)).toString(),
                    index == 17 ? "1.2000" : "1.1050", "1.0950"));
        }
        // 27 December is a Sunday, the last day of the previous week.
        DayAndWeek value = calculate(days, "1.1000", "2026-12-29T10:00:00Z");

        assertThat(value.previousWeek().start()).isEqualTo("2026-12-21T00:00:00Z");
        assertThat(value.previousWeek().high()).isEqualByComparingTo("1.2000");
        assertThat(value.currentWeek().start()).isEqualTo("2026-12-28T00:00:00Z");
    }

    @Test
    void includesTheCurrentPriceBeyondTheLastCandle() {
        DayAndWeek above = calculate(forex("2026-12-28T22:00:00Z", 20), "1.1150", "2026-12-29T14:05:00Z");
        assertThat(above.currentDay().high()).isEqualByComparingTo("1.1150");
        assertThat(above.currentWeek().high()).isEqualByComparingTo("1.1150");
        assertThat(above.usualRangeUsedPercent()).isEqualByComparingTo("200");
        assertThat(above.previousDay().high()).isEqualByComparingTo("1.1050");

        DayAndWeek below = calculate(forex("2026-12-28T22:00:00Z", 20), "1.0900", "2026-12-29T14:05:00Z");
        assertThat(below.currentDay().low()).isEqualByComparingTo("1.0900");
    }

    @Test
    void ignoresAPriceOlderThanTheDay() {
        DayAndWeek value = DayAndWeekCalculator.calculate(Optional.of(forex("2026-12-28T22:00:00Z", 20)), List.of(),
                price("1.2000", "2026-12-28T21:59:00Z"), Instant.parse("2026-12-28T22:01:00Z"), 5);

        assertThat(value.currentDay().high()).isEqualByComparingTo("1.1050");
    }

    @Test
    void neverEstimatesAUsualDayOrAPartOfAWeek() {
        DayAndWeek short13 = calculate(forex("2026-12-28T22:00:00Z", 14), "1.1000", "2026-12-29T14:05:00Z");
        assertThat(short13.status()).isEqualTo(TimeframeStatus.INSUFFICIENT_HISTORY);
        assertThat(short13.usualDailyRange()).isNull();
        assertThat(short13.usualRangeUsedPercent()).isNull();
        assertThat(short13.previousDay()).isNotNull();
        assertThat(calculate(forex("2026-12-28T22:00:00Z", 15), "1.1000", "2026-12-29T14:05:00Z")
                .usualDailyRange()).isNotNull();

        // The first days of the previous week are not in the four candles.
        DayAndWeek few = calculate(forex("2026-12-28T22:00:00Z", 4), "1.1000", "2026-12-29T14:05:00Z");
        assertThat(few.previousWeek()).isNull();
        assertThat(few.currentWeek()).isNotNull();
    }

    @Test
    void namesWhatIsMissingOldOrInconsistent() {
        Instant now = Instant.parse("2026-12-29T14:05:00Z");
        ReferencePrice price = price("1.1000", now.toString());
        assertThat(DayAndWeekCalculator.calculate(Optional.empty(), List.of(), price, now, 5).status())
                .isEqualTo(TimeframeStatus.UNAVAILABLE);
        assertThat(DayAndWeekCalculator.calculate(Optional.of(List.of()), List.of(), price, now, 5).status())
                .isEqualTo(TimeframeStatus.MISSING);
        assertThat(calculate(List.of(day("2026-12-28T22:00:00Z", "1.0900", "1.1000")), "1.1000", now.toString())
                .status()).isEqualTo(TimeframeStatus.UNAVAILABLE);
        assertThat(calculate(forex("2026-12-17T22:00:00Z", 20), "1.1000", now.toString()).status())
                .isEqualTo(TimeframeStatus.STALE);
        assertThat(DayAndWeek.without(TimeframeStatus.MISSING).references()).isEmpty();
    }

    @Test
    void offersOnlyFinishedHighsAndLowsAsReferences() {
        DayAndWeek value = calculate(forex("2026-12-28T22:00:00Z", 20), "1.1000", "2026-12-29T14:05:00Z");

        assertThat(value.references()).extracting(Reference::type).containsExactly(ReferenceType.values());
        assertThat(value.references()).extracting(Reference::periodStart)
                .containsExactly(value.previousDay().start(), value.previousDay().start(),
                        value.previousWeek().start(), value.previousWeek().start());
    }

    /** What cTrader returned on 30 December 2026: only finished days. */
    @Test
    void calculatesTheCurrentDayThatTheProviderDoesNotReturn() {
        List<OhlcResponse> days = forex("2026-12-28T22:00:00Z", 20);
        List<OhlcResponse> hours = List.of(
                hour("2026-12-29T21:00:00Z", "1.2000", "1.0000"),
                hour("2026-12-29T22:00:00Z", "1.1020", "1.0990"),
                hour("2026-12-30T07:00:00Z", "1.1040", "1.1000"));
        DayAndWeek value = calculate(days, hours, "1.1010", "2026-12-30T08:28:00Z");

        assertThat(value.status()).isEqualTo(TimeframeStatus.AVAILABLE);
        assertThat(value.currentDay().start()).isEqualTo("2026-12-29T22:00:00Z");
        assertThat(value.currentDay().high()).isEqualByComparingTo("1.1040");
        assertThat(value.currentDay().low()).isEqualByComparingTo("1.0990");
        assertThat(value.currentDay().close()).isNull();
        assertThat(value.usualRangeUsedPercent()).isEqualByComparingTo("50");
        assertThat(value.previousDay().start()).isEqualTo("2026-12-28T22:00:00Z");
        assertThat(value.currentWeek().start()).isEqualTo("2026-12-27T22:00:00Z");
    }

    @Test
    void startsTheCurrentDayOnSundayEveningAfterAWeekend() {
        DayAndWeek value = calculate(forex("2026-12-24T22:00:00Z", 20), List.of(
                hour("2026-12-25T21:00:00Z", "1.1020", "1.0990"),
                hour("2026-12-27T22:00:00Z", "1.1030", "1.1000")), "1.1010", "2026-12-28T00:10:00Z");

        assertThat(value.currentDay().start()).isEqualTo("2026-12-27T22:00:00Z");
        assertThat(value.previousDay().start()).isEqualTo("2026-12-24T22:00:00Z");
        assertThat(value.currentWeek().start()).isEqualTo("2026-12-27T22:00:00Z");
    }

    @Test
    void neverEstimatesACurrentDay() {
        List<OhlcResponse> days = forex("2026-12-28T22:00:00Z", 20);
        OhlcResponse before = hour("2026-12-29T21:00:00Z", "1.1020", "1.0990");
        OhlcResponse during = hour("2026-12-29T23:00:00Z", "1.1020", "1.0990");
        // Closed market, unproved start, then a finished day whose daily candle is missing.
        assertThat(calculate(days, List.of(before), "1.1", "2026-12-30T08:28:00Z").currentDay()).isNull();
        assertThat(calculate(days, List.of(during), "1.1", "2026-12-30T08:28:00Z").currentDay()).isNull();
        assertThat(calculate(days, List.of(before, during), "1.1", "2026-12-31T08:28:00Z").currentDay()).isNull();
    }

    @Test
    void keepsTheCurrentDayOfTheProvider() {
        DayAndWeek value = calculate(forex("2026-12-28T22:00:00Z", 20), List.of(
                hour("2026-12-28T21:00:00Z", "1.1020", "1.0990"),
                hour("2026-12-28T22:00:00Z", "1.3000", "1.0990")), "1.1010", "2026-12-29T14:05:00Z");
        assertThat(value.currentDay().high()).isEqualByComparingTo("1.1050");
    }

    private static DayAndWeek calculate(List<OhlcResponse> days, List<OhlcResponse> intraday, String price, String now) {
        return DayAndWeekCalculator.calculate(Optional.of(days), intraday, price(price, now), Instant.parse(now), 5);
    }

    private static OhlcResponse hour(String open, String high, String low) {
        Instant start = Instant.parse(open);
        return new OhlcResponse(MARKET, "CTRADER", "EUR/USD", "ONE_HOUR", start, start.plus(Duration.ofHours(1)),
                new BigDecimal("1.1000"), new BigDecimal(high), new BigDecimal(low), new BigDecimal("1.1000"),
                null, null, null, true, start);
    }

    private static DayAndWeek calculate(List<OhlcResponse> days, String price, String now) {
        return DayAndWeekCalculator.calculate(Optional.of(days), List.of(), price(price, now), Instant.parse(now), 5);
    }

    private static ReferencePrice price(String price, String at) {
        return new ReferencePrice(new BigDecimal(price), PriceSource.LAST_TRADE, null, null, Instant.parse(at), 0);
    }

    /** Daily candles from Sunday evening to Friday evening, each with a range of 0.0100. */
    private static List<OhlcResponse> forex(String lastOpen, int count) {
        LinkedList<OhlcResponse> days = new LinkedList<>();
        for (Instant open = Instant.parse(lastOpen); days.size() < count; open = open.minus(Duration.ofDays(1))) {
            DayOfWeek evening = open.atZone(ZoneOffset.UTC).getDayOfWeek();
            if (evening != DayOfWeek.FRIDAY && evening != DayOfWeek.SATURDAY) {
                days.addFirst(day(open.toString(), "1.1050", "1.0950"));
            }
        }
        return days;
    }

    private static OhlcResponse day(String open, String high, String low) {
        Instant start = Instant.parse(open);
        Instant end = start.plus(Duration.ofDays(1));
        return new OhlcResponse(MARKET, "CTRADER", "EUR/USD", "ONE_DAY", start, end, new BigDecimal("1.1000"),
                new BigDecimal(high), new BigDecimal(low), new BigDecimal("1.1000"), null, null, null, true, start);
    }
}
