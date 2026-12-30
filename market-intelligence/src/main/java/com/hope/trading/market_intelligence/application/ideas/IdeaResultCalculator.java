package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Outcome;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Reason;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Result;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

/** What happened after an idea. The same candles always give the same result. */
final class IdeaResultCalculator {
    static final Duration LONGEST_LIFE = Duration.ofHours(24);
    /** A calm minute can have no candle, and the daily pause lasts a few minutes. A longer hole can hide a stop. */
    static final Duration LONGEST_HOLE = Duration.ofMinutes(15);
    private static final ZoneId MARKET_ZONE = ZoneId.of("America/New_York");
    private static final int WEEK_CLOSE_HOUR = 17;

    private IdeaResultCalculator() { }

    /** After 24 hours, or at the close of Friday. An idea checked during the weekend keeps its 24 hours. */
    static Instant endOf(Instant checkedAt) {
        Instant end = checkedAt.plus(LONGEST_LIFE);
        ZonedDateTime local = checkedAt.atZone(MARKET_ZONE);
        ZonedDateTime friday = local.truncatedTo(ChronoUnit.DAYS)
                .plusDays(Math.floorMod(DayOfWeek.FRIDAY.getValue() - local.getDayOfWeek().getValue(), 7))
                .withHour(WEEK_CLOSE_HOUR);
        Instant close = friday.toInstant();
        return checkedAt.isBefore(close) && close.isBefore(end) ? close : end;
    }

    /** The minute of the check is not used: it started before the idea. */
    static Instant firstMinute(Instant checkedAt) {
        Instant minute = checkedAt.truncatedTo(ChronoUnit.MINUTES);
        return minute.equals(checkedAt) ? minute : minute.plus(1, ChronoUnit.MINUTES);
    }

    /** The candles are BID, so a purchase closes on them, and a sale closes one spread higher. */
    static Result measure(CheckedIdea idea, List<OhlcResponse> candles) {
        if (idea.spread() == null) return Result.notMeasurable(Reason.NO_LIVE_PRICE);
        boolean buying = idea.direction() == TradeDirection.LONG;
        boolean limit = idea.entryType() == EntryType.LIMIT;
        BigDecimal closing = buying ? BigDecimal.ZERO : idea.spread();
        BigDecimal opening = buying ? idea.spread() : BigDecimal.ZERO;
        BigDecimal target = idea.targets().getFirst();
        Instant first = firstMinute(idea.checkedAt());
        Instant enteredAt = limit ? null : idea.checkedAt();
        Instant known = first;
        OhlcResponse last = null;
        List<OhlcResponse> sorted = candles.stream().filter(candle -> candle.closed() && !candle.synthetic()
                        && !candle.openTime().isBefore(first) && candle.openTime().isBefore(idea.endsAt()))
                .sorted(Comparator.comparing(OhlcResponse::openTime)).toList();
        for (OhlcResponse candle : sorted) {
            if (hole(known, candle.openTime())) return Result.notMeasurable(Reason.MISSING_CANDLES);
            known = candle.closeTime();
            last = candle;
            boolean enteredHere = false;
            if (enteredAt == null) {
                BigDecimal best = (buying ? candle.low() : candle.high()).add(opening);
                if (buying ? best.compareTo(idea.entryPrice()) > 0 : best.compareTo(idea.entryPrice()) < 0) continue;
                enteredAt = candle.openTime();
                enteredHere = true;
            }
            BigDecimal worst = (buying ? candle.low() : candle.high()).add(closing);
            BigDecimal best = (buying ? candle.high() : candle.low()).add(closing);
            // The stop comes first when one candle has both. In the candle of the entry, the target may have come before.
            if (reached(worst, idea.stopLoss(), !buying)) {
                BigDecimal open = candle.open().add(closing);
                boolean jumped = !enteredHere && reached(open, idea.stopLoss(), !buying);
                return result(idea, Outcome.STOP, jumped ? open : idea.stopLoss(), enteredAt, candle.closeTime());
            }
            if (!enteredHere && reached(best, target, buying)) {
                return result(idea, Outcome.FIRST_TARGET, target, enteredAt, candle.closeTime());
            }
        }
        if (hole(known, idea.endsAt())) return Result.notMeasurable(Reason.MISSING_CANDLES);
        if (enteredAt == null) return new Result(Outcome.ENTRY_NOT_REACHED, null, null, null, null);
        if (last == null) return Result.notMeasurable(Reason.MISSING_CANDLES);
        return result(idea, Outcome.CLOSED_AFTER_TIME, last.close().add(closing), enteredAt, last.closeTime());
    }

    private static boolean hole(Instant from, Instant to) {
        return Duration.between(from, to).compareTo(LONGEST_HOLE) > 0;
    }

    private static boolean reached(BigDecimal price, BigDecimal level, boolean upwards) {
        return upwards ? price.compareTo(level) >= 0 : price.compareTo(level) <= 0;
    }

    private static Result result(CheckedIdea idea, Outcome outcome, BigDecimal exit, Instant enteredAt, Instant closedAt) {
        BigDecimal gain = idea.direction() == TradeDirection.LONG
                ? exit.subtract(idea.entryPrice()) : idea.entryPrice().subtract(exit);
        BigDecimal risk = idea.entryPrice().subtract(idea.stopLoss()).abs();
        return new Result(outcome, null, gain.divide(risk, 4, RoundingMode.HALF_UP), enteredAt, closedAt);
    }
}
