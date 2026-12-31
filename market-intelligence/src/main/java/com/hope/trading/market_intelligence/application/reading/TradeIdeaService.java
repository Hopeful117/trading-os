package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.application.forecast.RangeForecastService;
import com.hope.trading.market_intelligence.application.forecast.TouchChances;
import com.hope.trading.market_intelligence.application.reading.TradeIdeaCheck.*;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendDirection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** Compares the prices of one idea with the reading of its market. It creates and stores nothing. */
@Service
public class TradeIdeaService {
    private static final Logger log = LoggerFactory.getLogger(TradeIdeaService.class);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final MarketReadingService readings;
    private final SpreadAheadService spreadsAhead;
    private final RangeForecastService forecasts;

    public TradeIdeaService(MarketReadingService readings, SpreadAheadService spreadsAhead,
                            RangeForecastService forecasts) {
        this.readings = readings;
        this.spreadsAhead = spreadsAhead;
        this.forecasts = forecasts;
    }

    public TradeIdeaCheck check(TradeIdea idea) {
        MarketReading reading = readings.readAllLevels(idea.marketId());
        boolean buying = idea.direction() == TradeDirection.LONG;
        CurrentPrice current = currentPrice(reading.referencePrice(), buying);
        BigDecimal entry = idea.entryType() == EntryType.LIMIT ? idea.entryPrice() : current.price();
        requireCoherentPrices(idea, entry, buying ? 1 : -1);

        BigDecimal risk = distance(entry, idea.stopLoss());
        List<Target> targets = IntStream.range(0, idea.targets().size()).mapToObj(index -> {
            BigDecimal price = idea.targets().get(index);
            BigDecimal reward = distance(entry, price);
            return new Target(index + 1, price, reward, percent(reward, entry), ratio(reward, risk));
        }).toList();
        return new TradeIdeaCheck(idea.marketId(), reading.provider(), reading.symbol(), reading.readAt(),
                idea.direction(), idea.entryType(), entry, current, limitOrder(idea, current, buying),
                spread(reading.referencePrice(), risk),
                new Stop(idea.stopLoss(), risk, percent(risk, entry)), targets, List.of(Cost.values()),
                reading.timeframes().stream()
                        .map(timeframe -> timeframe(timeframe, idea, entry, risk, targets)).toList(),
                dayAndWeek(reading.dayAndWeek(), idea, entry, targets), spreadsAhead.read(idea.marketId(), risk),
                chances(idea, reading.referencePrice(), buying));
    }

    /** A missing forecast never stops the check of the idea. */
    private ChancesInFourHours chances(TradeIdea idea, MarketReading.ReferencePrice reference, boolean buying) {
        boolean limit = idea.entryType() == EntryType.LIMIT;
        int gainSide = buying ? 1 : -1;
        // A purchase is filled at the ask and closed at the bid. A sale is the opposite.
        BigDecimal opens = quoted(reference, buying);
        BigDecimal closes = quoted(reference, !buying);
        List<BigDecimal> distances = new ArrayList<>();
        if (limit) {
            distances.add(towards(opens, idea.entryPrice(), -gainSide));
        } else {
            distances.add(towards(closes, idea.stopLoss(), -gainSide));
            idea.targets().forEach(target -> distances.add(towards(closes, target, gainSide)));
        }
        try {
            TouchChances chances = forecasts.chances(idea.marketId(), distances);
            List<Integer> values = chances.outOf100();
            return new ChancesInFourHours(null, chances.startsAt(), chances.endsAt(), limit ? values.getFirst() : null,
                    limit ? null : values.getFirst(), IntStream.range(1, values.size())
                    .mapToObj(number -> new TargetChance(number, values.get(number))).toList(), chances.trackRecord(),
                    chances.announcements());
        } catch (MarketReadingException refusal) {
            return withoutChances(refusal.code());
        } catch (RuntimeException exception) {
            log.warn("Trade idea chances unavailable market={}", idea.marketId(), exception);
            return withoutChances("MARKET_READING_UNAVAILABLE");
        }
    }

    private static ChancesInFourHours withoutChances(String reason) {
        return new ChancesInFourHours(reason, null, null, null, null, List.of(), null, null);
    }

    private static BigDecimal quoted(MarketReading.ReferencePrice reference, boolean ask) {
        BigDecimal value = ask ? reference.ask() : reference.bid();
        return positive(value) ? value : reference.price();
    }

    /** Zero or less when the price is already there. */
    private static BigDecimal towards(BigDecimal from, BigDecimal to, int side) {
        return to.subtract(from).multiply(BigDecimal.valueOf(side));
    }

    private static DayAndWeekCheck dayAndWeek(DayAndWeek reading, TradeIdea idea, BigDecimal entry,
                                              List<Target> targets) {
        Comparator<Reference> nearest = Comparator.comparing(Reference::distance).thenComparing(Reference::type);
        List<Reference> references = reading.references().stream()
                .map(value -> new Reference(value.type(), value.price(), distance(entry, value.price())))
                .sorted(nearest).toList();
        DayAndWeek.Period day = reading.currentDay();
        return new DayAndWeekCheck(reading.status(), day == null ? null : day.start(), reading.usualDailyRange(),
                reading.usualRangeUsedPercent(),
                references.stream().filter(value -> between(entry, value.price(), idea.stopLoss())).toList(),
                references.stream().map(value -> new TargetReference(value, targetsAfter(entry, value.price(), targets)))
                        .filter(value -> !value.onTheWayToTargets().isEmpty()).toList(),
                day == null || reading.usualDailyRange() == null ? List.of() : targets.stream()
                        .map(target -> new TargetDayRange(target.number(), DayAndWeekCalculator.percent(
                                day.high().max(entry).max(target.price())
                                        .subtract(day.low().min(entry).min(target.price())),
                                reading.usualDailyRange()))).toList());
    }

    /** The numbers of the targets that the price reaches only after this level, or exactly on it. */
    private static List<Integer> targetsAfter(BigDecimal entry, BigDecimal level, List<Target> targets) {
        return targets.stream().filter(target -> between(entry, level, target.price())).map(Target::number).toList();
    }

    /** The side of the quote that the Trade Plan uses, so that both show the same ratio. */
    private static CurrentPrice currentPrice(MarketReading.ReferencePrice reference, boolean buying) {
        BigDecimal quoted = buying ? reference.ask() : reference.bid();
        if (positive(quoted)) {
            return new CurrentPrice(quoted, buying ? PriceSource.ASK : PriceSource.BID,
                    reference.observedAt(), reference.ageSeconds());
        }
        return new CurrentPrice(reference.price(),
                reference.source() == MarketReading.PriceSource.LAST_CLOSED_CANDLE
                        ? PriceSource.LAST_CLOSED_CANDLE : PriceSource.LAST_TRADE,
                reference.observedAt(), reference.ageSeconds());
    }

    private static void requireCoherentPrices(TradeIdea idea, BigDecimal entry, int gainSide) {
        if (idea.stopLoss().compareTo(entry) != -gainSide) {
            throw new MarketReadingException("STOP_LOSS_ON_WRONG_SIDE",
                    "The stop loss " + text(idea.stopLoss()) + " is on the wrong side of " + text(entry), 422);
        }
        for (BigDecimal target : idea.targets()) {
            if (target.compareTo(entry) != gainSide) {
                throw new MarketReadingException("TAKE_PROFIT_ON_WRONG_SIDE",
                        "The target " + text(target) + " is on the wrong side of " + text(entry), 422);
            }
        }
    }

    private static LimitOrder limitOrder(TradeIdea idea, CurrentPrice current, boolean buying) {
        if (idea.entryType() != EntryType.LIMIT) return null;
        BigDecimal distance = idea.entryPrice().subtract(current.price());
        return new LimitOrder(distance, buying ? distance.signum() >= 0 : distance.signum() <= 0);
    }

    private static Spread spread(MarketReading.ReferencePrice reference, BigDecimal risk) {
        if (!positive(reference.bid()) || !positive(reference.ask())) return null;
        BigDecimal value = reference.ask().subtract(reference.bid());
        return value.signum() < 0 ? null : new Spread(value, percent(value, risk));
    }

    private static Timeframe timeframe(MarketReading.Timeframe reading, TradeIdea idea, BigDecimal entry,
                                       BigDecimal risk, List<Target> targets) {
        BigDecimal atr = reading.atr() == null || reading.atr().value().signum() == 0
                ? null : reading.atr().value();
        List<MarketReading.Level> levels = Stream.concat(
                reading.levelsAbove().stream(), reading.levelsBelow().stream()).toList();
        BigDecimal stop = idea.stopLoss();
        List<Level> beforeStop = levels.stream().filter(level -> between(entry, level.price(), stop))
                .map(level -> level(level, entry, atr)).sorted(nearestFirst()).toList();
        Level beyondStop = levels.stream()
                .filter(level -> level.price().compareTo(stop) == stop.compareTo(entry))
                .map(level -> level(level, stop, atr)).min(nearestFirst()).orElse(null);
        List<TargetLevel> beforeTargets = new ArrayList<>();
        for (MarketReading.Level level : levels) {
            List<Integer> reachedAfter = targetsAfter(entry, level.price(), targets);
            if (!reachedAfter.isEmpty()) beforeTargets.add(new TargetLevel(level(level, entry, atr), reachedAfter));
        }
        beforeTargets.sort(Comparator.comparing(TargetLevel::level, nearestFirst()));
        return new Timeframe(reading.interval(), reading.status(), reading.candles(), reading.lastCandleClose(),
                reading.direction(), relation(reading.direction(), idea.direction()), reading.atr(),
                inAtr(risk, atr), atr == null ? List.of() : targets.stream()
                        .map(target -> new TargetDistance(target.number(), inAtr(target.distance(), atr))).toList(),
                beforeStop, beyondStop, List.copyOf(beforeTargets));
    }

    /** After the entry, up to the end included: a level exactly on the stop or on a target matters. */
    private static boolean between(BigDecimal entry, BigDecimal level, BigDecimal end) {
        int side = end.compareTo(entry);
        return level.compareTo(entry) == side && level.compareTo(end) != side;
    }

    private static Level level(MarketReading.Level level, BigDecimal from, BigDecimal atr) {
        BigDecimal distance = distance(from, level.price());
        return new Level(level.type(), level.price(), level.at(), level.protectedLevel(),
                distance, inAtr(distance, atr));
    }

    private static Comparator<Level> nearestFirst() {
        return Comparator.comparing(Level::distance).thenComparing(Level::at);
    }

    private static TrendRelation relation(TrendDirection trend, TradeDirection idea) {
        if (trend == null || trend == TrendDirection.UNKNOWN) return TrendRelation.UNKNOWN;
        if (trend == TrendDirection.NEUTRAL) return TrendRelation.NO_CLEAR_TREND;
        return (trend == TrendDirection.UP) == (idea == TradeDirection.LONG)
                ? TrendRelation.WITH_TREND : TrendRelation.AGAINST_TREND;
    }

    /** Rounded like the ratio of a Trade Plan. */
    private static BigDecimal ratio(BigDecimal reward, BigDecimal risk) {
        return reward.divide(risk, 4, RoundingMode.HALF_UP).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal distance(BigDecimal from, BigDecimal to) {
        return to.subtract(from).abs();
    }

    private static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        return part.multiply(HUNDRED).divide(whole, MathContext.DECIMAL64).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal inAtr(BigDecimal distance, BigDecimal atr) {
        return atr == null ? null : distance.divide(atr, 2, RoundingMode.HALF_UP);
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private static String text(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
