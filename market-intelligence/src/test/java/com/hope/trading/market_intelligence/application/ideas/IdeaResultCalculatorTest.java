package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.*;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class IdeaResultCalculatorTest {
    private static final Instant CHECKED = Instant.parse("2026-12-29T14:05:30Z");
    private static final Instant FIRST = Instant.parse("2026-12-29T14:06:00Z");
    private static final String CALM = "1.1000 1.1001 1.0999 1.1000";

    @Test
    void endsAfterOneDayOrBeforeTheWeekend() {
        assertThat(end("2026-12-29T14:05:30Z")).isEqualTo("2026-12-30T14:05:30Z");
        assertThat(end("2027-01-07T21:00:00Z")).as("Thursday at 16:00").isEqualTo("2027-01-08T21:00:00Z");
        assertThat(end("2027-01-08T15:00:00Z")).as("Friday").isEqualTo("2027-01-08T22:00:00Z");
        assertThat(end("2027-07-09T15:00:00Z")).as("Friday in summer").isEqualTo("2027-07-09T21:00:00Z");
        assertThat(end("2027-01-08T22:00:00Z")).as("already closed").isEqualTo("2027-01-09T22:00:00Z");
        assertThat(end("2027-01-10T23:00:00Z")).as("Sunday evening").isEqualTo("2027-01-11T23:00:00Z");
    }

    @Test
    void measuresAPurchaseOnTheBid() {
        CheckedIdea buy = market(TradeDirection.LONG, "1.1001", "1.0981", "1.1041");
        assertResult(buy, Outcome.FIRST_TARGET, "2", CALM, "1.1000 1.1041 1.0999 1.1040");
        assertResult(buy, Outcome.STOP, "-1", CALM, "1.1000 1.1001 1.0981 1.0990");
        assertResult(buy, Outcome.STOP, "-1", CALM, "1.1000 1.1050 1.0980 1.1000");
        assertResult(buy, Outcome.STOP, "-1.55", CALM, "1.0970 1.0975 1.0960 1.0970");
        assertResult(buy, Outcome.CLOSED_AFTER_TIME, "0.5", CALM, "1.1000 1.1012 1.1000 1.1011");
    }

    @Test
    void measuresASaleOneSpreadHigher() {
        CheckedIdea sale = market(TradeDirection.SHORT, "1.1000", "1.1020", "1.0960");
        // The BID reaches the target, and the price to buy back does not.
        assertResult(sale, Outcome.CLOSED_AFTER_TIME, "1.9", CALM, "1.1000 1.1000 1.0960 1.0961");
        assertResult(sale, Outcome.FIRST_TARGET, "2", CALM, "1.1000 1.1000 1.0959 1.0961");
        assertResult(sale, Outcome.STOP, "-1", CALM, "1.1000 1.1019 1.1000 1.1000");
    }

    @Test
    void waitsForALimitOrder() {
        CheckedIdea buy = idea(TradeDirection.LONG, EntryType.LIMIT, "1.0980", "1.0960", "1.1000", "0.0001");
        // The ASK stays one point above the order.
        assertResult(buy, Outcome.ENTRY_NOT_REACHED, null, "1.1000 1.1050 1.0980 1.1000");
        // The highest price of the candle of the entry may have come before the entry.
        assertResult(buy, Outcome.CLOSED_AFTER_TIME, "0.5", "1.1000 1.1001 1.0979 1.0990");
        assertResult(buy, Outcome.FIRST_TARGET, "1", "1.1000 1.1001 1.0979 1.0990", "1.0990 1.1000 1.0990 1.0995");
        assertResult(buy, Outcome.STOP, "-1", "1.1000 1.1001 1.0950 1.0990");

        CheckedIdea sale = idea(TradeDirection.SHORT, EntryType.LIMIT, "1.1020", "1.1040", "1.1000", "0.0001");
        assertResult(sale, Outcome.FIRST_TARGET, "1", "1.1000 1.1020 1.1000 1.1010", "1.1010 1.1010 1.0999 1.1005");
    }

    @Test
    void neverInventsAResult() {
        CheckedIdea buy = market(TradeDirection.LONG, "1.1001", "1.0981", "1.1041");
        List<OhlcResponse> day = day(buy, "1.1000 1.1041 1.0999 1.1040");
        assertThat(IdeaResultCalculator.measure(buy, List.of()).reason()).isEqualTo(Reason.MISSING_CANDLES);
        assertThat(IdeaResultCalculator.measure(buy, day.subList(16, day.size())).outcome())
                .isEqualTo(Outcome.NOT_MEASURABLE);

        List<OhlcResponse> calm = day(buy, CALM);
        assertThat(IdeaResultCalculator.measure(buy, calm.subList(0, calm.size() - 20)).reason())
                .isEqualTo(Reason.MISSING_CANDLES);
        List<OhlcResponse> shortHole = new ArrayList<>(calm);
        shortHole.subList(100, 115).clear();
        assertThat(IdeaResultCalculator.measure(buy, shortHole).outcome()).isEqualTo(Outcome.CLOSED_AFTER_TIME);
        shortHole.remove(100);
        assertThat(IdeaResultCalculator.measure(buy, shortHole).outcome()).isEqualTo(Outcome.NOT_MEASURABLE);

        CheckedIdea withoutPrice = idea(TradeDirection.LONG, EntryType.MARKET, "1.1001", "1.0981", "1.1041", null);
        assertThat(IdeaResultCalculator.measure(withoutPrice, day).reason()).isEqualTo(Reason.NO_LIVE_PRICE);
    }

    @Test
    void usesOnlyFinishedCandlesThatStartAfterTheIdeaAndBeforeItsEnd() {
        CheckedIdea buy = market(TradeDirection.LONG, "1.1001", "1.0981", "1.1041");
        List<OhlcResponse> candles = new ArrayList<>(day(buy, CALM));
        String crash = "1.1000 1.1000 1.0000 1.1000";
        candles.addFirst(candle(FIRST.minusSeconds(60), crash, true));
        candles.add(candle(buy.endsAt(), crash, true));
        candles.add(candle(FIRST.plusSeconds(120), crash, false));
        Result result = IdeaResultCalculator.measure(buy, candles);
        assertThat(result.outcome()).isEqualTo(Outcome.CLOSED_AFTER_TIME);
        assertThat(IdeaResultCalculator.measure(buy, candles.reversed())).isEqualTo(result);
    }

    private static String end(String checkedAt) {
        return IdeaResultCalculator.endOf(Instant.parse(checkedAt)).toString();
    }

    private static void assertResult(CheckedIdea idea, Outcome outcome, String r, String... candles) {
        Result result = IdeaResultCalculator.measure(idea, day(idea, candles));
        assertThat(result.outcome()).isEqualTo(outcome);
        if (r == null) assertThat(result.r()).isNull();
        else assertThat(result.r()).isEqualByComparingTo(r);
    }

    /** The given minutes, then the last close until the end of the idea. */
    private static List<OhlcResponse> day(CheckedIdea idea, String... first) {
        List<OhlcResponse> candles = new ArrayList<>();
        Instant at = FIRST;
        for (String prices : first) {
            candles.add(candle(at, prices, true));
            at = at.plusSeconds(60);
        }
        String close = first[first.length - 1].split(" ")[3];
        for (; at.isBefore(idea.endsAt()); at = at.plusSeconds(60)) {
            candles.add(candle(at, String.join(" ", close, close, close, close), true));
        }
        return candles;
    }

    static OhlcResponse candle(Instant at, String prices, boolean closed) {
        String[] values = prices.split(" ");
        return new OhlcResponse(null, "CTRADER", "EUR/USD", "ONE_MINUTE", at, at.plusSeconds(60),
                new BigDecimal(values[0]), new BigDecimal(values[1]), new BigDecimal(values[2]),
                new BigDecimal(values[3]), BigDecimal.ONE, null, null, closed, at);
    }

    private static CheckedIdea market(TradeDirection direction, String entry, String stop, String target) {
        return idea(direction, EntryType.MARKET, entry, stop, target, "0.0001");
    }

    static CheckedIdea idea(TradeDirection direction, EntryType type, String entry, String stop, String target,
                            String spread) {
        return new CheckedIdea(UUID.randomUUID(), UUID.randomUUID(), Origin.CLAUDE, UUID.randomUUID(), "CTRADER",
                "EUR/USD", CHECKED, IdeaResultCalculator.endOf(CHECKED), direction, type, new BigDecimal(entry),
                new BigDecimal(stop), List.of(new BigDecimal(target), new BigDecimal("1.2")),
                spread == null ? null : new BigDecimal(spread), null, null, null);
    }
}
