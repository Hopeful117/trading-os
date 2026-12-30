package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketPriceSnapshotResponse;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastService;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Origin;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Proposal;
import com.hope.trading.market_intelligence.application.ideas.IdeaRule.Signal;
import com.hope.trading.market_intelligence.application.ideas.ProposedIdeas.Answer;
import com.hope.trading.market_intelligence.application.ideas.ProposedIdeas.Look;
import com.hope.trading.market_intelligence.application.reading.MarketReadingService;
import com.hope.trading.market_intelligence.application.watch.MarketWatchService;
import com.hope.trading.market_intelligence.application.watch.WatchedMarkets;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Each hour, asks the rules for an idea on the watched markets, and keeps it with its later result (Story 0302,
 * ADR-115). It creates no plan, no approval and no order. A missed hour is not made up for.
 */
@Service
public class IdeaProducer {
    private static final Logger log = LoggerFactory.getLogger(IdeaProducer.class);
    static final Duration LATEST = Duration.ofMinutes(10);
    private static final Duration PRICE_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration LONGEST_WEEKEND = Duration.ofHours(51);
    private static final ZoneId MARKET_ZONE = ZoneId.of("America/New_York");
    private static final int CLOSE = 17;
    /** The spread is very wide around the daily pause. */
    private static final Set<Integer> PAUSE = Set.of(17, 18);
    private static final int LAST_ENTRY_HOURS = 4;
    private static final String CONTEXT = "context.";

    private final List<IdeaRule> rules;
    private final RangeForecastService candles;
    private final MarketReadingService readings;
    private final IdeaContext context;
    private final MarketDataClient marketData;
    private final CheckedIdeaService ideas;
    private final CheckedIdeaStore store;
    private final WatchedMarkets watched;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean();
    private final Map<String, Look> looks = new ConcurrentHashMap<>();

    public IdeaProducer(List<IdeaRule> rules, RangeForecastService candles, MarketReadingService readings,
                        MarketDataClient marketData, IdeaContext context, CheckedIdeaService ideas, CheckedIdeaStore store,
                        WatchedMarkets watched, Clock clock) {
        this.rules = List.copyOf(rules);
        this.candles = candles;
        this.readings = readings;
        this.marketData = marketData;
        this.context = context;
        this.ideas = ideas;
        this.store = store;
        this.watched = watched;
        this.clock = clock;
    }

    /** Three minutes after the hour, when the last candle is published. */
    @Scheduled(cron = "${market-intelligence.ideas.cron:0 3 * * * *}", zone = "UTC")
    public void start() {
        if (watched.enabled()) Thread.ofVirtual().name("idea-producer").start(this::lookAtAll);
    }

    void lookAtAll() {
        if (!running.compareAndSet(false, true)) return;
        try {
            List<MarketResponse> catalogue = marketData.findAllMarkets();
            List<String> symbols = watched.markets();
            for (IdeaRule rule : rules) {
                rule.markets().stream().filter(symbols::contains)
                        .forEach(symbol -> look(rule, symbol, catalogue));
            }
        } catch (RuntimeException exception) {
            log.warn("Ideas not looked for", exception);
        } finally {
            running.set(false);
        }
    }

    private void look(IdeaRule rule, String symbol, List<MarketResponse> catalogue) {
        List<MarketResponse> found = MarketWatchService.named(watched.provider(), symbol, catalogue);
        UUID marketId = found.size() == 1 ? found.getFirst().marketId() : null;
        Answer answer;
        ProposedIdeas.Next next = null;
        try {
            answer = marketId == null ? Answer.UNKNOWN_MARKET : look(rule, symbol, marketId);
        } catch (RuntimeException exception) {
            log.warn("Idea not looked for rule={} symbol={}", rule.name(), symbol, exception);
            answer = Answer.UNAVAILABLE;
        }
        try {
            if (marketId != null) next = next(rule, marketId);
        } catch (RuntimeException exception) {
            log.warn("Next levels unknown rule={} symbol={}", rule.name(), symbol, exception);
        }
        log.info("Idea rule={} symbol={} answer={}", rule.name(), symbol, answer);
        looks.put(key(rule, symbol), new Look(symbol, marketId, clock.instant(), answer, next));
    }

    private Answer look(IdeaRule rule, String symbol, UUID marketId) {
        // First, so that a finished idea is known even without a new one.
        boolean open = false;
        for (CheckedIdea idea : store.openProposals(rule.name(), marketId)) open |= !ideas.finishedEarly(idea);

        RangeForecastService.History history = candles.history(marketId);
        Instant decidedAt = history.end();
        Duration late = Duration.between(decidedAt, clock.instant());
        if (late.isNegative() || late.compareTo(LATEST) > 0) return Answer.OLD_CANDLES;
        if (history.candles().size() < rule.neededCandles()) return Answer.NOT_ENOUGH_CANDLES;
        if (hole(history.candles(), rule.candlesWithoutHole())) return Answer.MISSING_CANDLES;
        Optional<Signal> signal = rule.read(history.candles());
        if (signal.isEmpty()) return Answer.NO_SIGNAL;
        if (open) return Answer.IDEA_STILL_OPEN;
        if (PAUSE.contains(decidedAt.atZone(MARKET_ZONE).getHour())) return Answer.DAILY_PAUSE;
        long left = hoursToTheWeekend(decidedAt);
        if (left < LAST_ENTRY_HOURS) return Answer.WEEK_ENDS_SOON;

        MarketPriceSnapshotResponse price = readings.prices(List.of(marketId), PRICE_TIMEOUT).get(marketId);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        if (!live(price, now)) return Answer.NO_LIVE_PRICE;
        // The last hour before the weekend is left out, as in the test bench.
        Instant endsAt = decidedAt.plus(Duration.ofHours(Math.min(24, left - 1)));
        CheckedIdea idea = idea(rule, signal.get(), history, marketId, symbol, price, now, endsAt);
        return store.propose(withContext(idea, price)) ? Answer.IDEA : Answer.IDEA_STILL_OPEN;
    }

    /** Null when the next candle cannot give an idea: the same reasons as for an idea, known in advance. */
    private ProposedIdeas.Next next(IdeaRule rule, UUID marketId) {
        if (!store.openProposals(rule.name(), marketId).isEmpty()) return null;
        RangeForecastService.History history = candles.history(marketId);
        Duration late = Duration.between(history.end(), clock.instant());
        Instant closes = history.end().plus(HOUR);
        if (late.isNegative() || late.compareTo(LATEST) > 0 || hole(history.candles(), rule.candlesWithoutHole())
                || PAUSE.contains(closes.atZone(MARKET_ZONE).getHour())
                || hoursToTheWeekend(closes) < LAST_ENTRY_HOURS) return null;
        return rule.next(history.candles()).map(levels -> new ProposedIdeas.Next(closes,
                price(levels.above(), history), price(levels.below(), history))).orElse(null);
    }

    private static BigDecimal price(double value, RangeForecastService.History history) {
        return BigDecimal.valueOf(value).setScale(history.decimals(), RoundingMode.HALF_UP);
    }

    private static CheckedIdea idea(IdeaRule rule, Signal signal, RangeForecastService.History history, UUID marketId,
                                    String symbol, MarketPriceSnapshotResponse price, Instant now, Instant endsAt) {
        boolean buying = signal.direction() == TradeDirection.LONG;
        BigDecimal entry = buying ? price.ask() : price.bid();
        BigDecimal risk = rule.stopInAtr().multiply(BigDecimal.valueOf(signal.atr()))
                .setScale(history.decimals(), RoundingMode.HALF_UP);
        BigDecimal gain = risk.multiply(rule.targetInR()).setScale(history.decimals(), RoundingMode.HALF_UP);
        Map<String, BigDecimal> facts = new LinkedHashMap<>();
        signal.facts().forEach((name, value) -> facts.put(name,
                BigDecimal.valueOf(value).setScale(history.decimals(), RoundingMode.HALF_UP)));
        return new CheckedIdea(UUID.randomUUID(), null, Origin.MARKET_INTELLIGENCE, marketId, history.provider(), symbol,
                now, endsAt, signal.direction(), EntryType.MARKET, entry,
                buying ? entry.subtract(risk) : entry.add(risk),
                List.of(buying ? entry.add(gain) : entry.subtract(gain)), price.ask().subtract(price.bid()), null, null,
                new Proposal(rule.name(), history.end(), facts));
    }

    /** The distances are from the price that closes the idea: the bid for a purchase, the ask for a sale. */
    private CheckedIdea withContext(CheckedIdea idea, MarketPriceSnapshotResponse price) {
        boolean buying = idea.direction() == TradeDirection.LONG;
        BigDecimal closes = buying ? price.bid() : price.ask();
        BigDecimal toStop = closes.subtract(idea.stopLoss()).abs();
        BigDecimal toTarget = idea.targets().getFirst().subtract(closes).abs();
        Map<String, BigDecimal> facts = new LinkedHashMap<>(idea.proposal().facts());
        context.read(idea.marketId(), idea.direction(), idea.checkedAt(), idea.endsAt(), price, toStop, toTarget)
                .forEach((name, value) -> facts.put(CONTEXT + name, value));
        return new CheckedIdea(idea.ideaId(), null, idea.origin(), idea.marketId(), idea.provider(), idea.symbol(),
                idea.checkedAt(), idea.endsAt(), idea.direction(), idea.entryType(), idea.entryPrice(),
                idea.stopLoss(), idea.targets(), idea.spread(), null, null,
                new Proposal(idea.proposal().rule(), idea.proposal().decidedAt(), facts));
    }

    private static boolean live(MarketPriceSnapshotResponse price, Instant now) {
        return price != null && price.bid() != null && price.ask() != null && price.bid().signum() > 0
                && price.ask().compareTo(price.bid()) >= 0 && price.occurredAt() != null
                && Duration.between(price.occurredAt(), now).toSeconds() <= CheckedIdeaService.OLDEST_LIVE_PRICE_SECONDS;
    }

    /** Before the close of Friday at 17:00 in New York. Zero or less during the weekend. */
    static long hoursToTheWeekend(Instant at) {
        ZonedDateTime local = at.atZone(MARKET_ZONE);
        boolean sundayEvening = local.getDayOfWeek() == DayOfWeek.SUNDAY && local.getHour() >= CLOSE;
        int days = DayOfWeek.FRIDAY.getValue() - (sundayEvening ? 0 : local.getDayOfWeek().getValue());
        return days * 24L + CLOSE - local.getHour();
    }

    /** The weekend is the only normal hole. After a day off, the rule waits until its candles follow each other. */
    static boolean hole(List<Candle> candles, int count) {
        List<Candle> last = candles.subList(Math.max(0, candles.size() - count), candles.size());
        for (int index = 1; index < last.size(); index++) {
            Instant from = last.get(index - 1).openTime();
            Instant to = last.get(index).openTime();
            Duration between = Duration.between(from, to);
            if (!between.equals(HOUR) && (between.compareTo(LONGEST_WEEKEND) > 0
                    || from.atZone(MARKET_ZONE).getDayOfWeek() != DayOfWeek.FRIDAY
                    || to.atZone(MARKET_ZONE).getDayOfWeek() != DayOfWeek.SUNDAY)) return true;
        }
        return false;
    }

    public ProposedIdeas read() {
        return new ProposedIdeas(clock.instant(), rules.stream().map(this::read).toList(), CheckedIdeaService.MEASURED_WITH);
    }

    /** A market that left the list keeps no old answer. */
    private Look lastLook(IdeaRule rule, String symbol, List<String> watchedSymbols) {
        if (!watchedSymbols.contains(symbol)) return new Look(symbol, null, null, Answer.NOT_WATCHED, null);
        return looks.getOrDefault(key(rule, symbol), new Look(symbol, null, null, Answer.NOT_LOOKED_YET, null));
    }

    private ProposedIdeas.Rule read(IdeaRule rule) {
        List<String> symbols = watched.markets();
        List<CheckedIdea> all = store.proposals(rule.name());
        Instant now = clock.instant();
        List<ProposedIdeas.Idea> open = all.reversed().stream()
                .filter(idea -> idea.result() == null && now.isBefore(idea.endsAt())).map(IdeaProducer::shown).toList();
        List<ProposedIdeas.Idea> over = all.reversed().stream()
                .filter(idea -> idea.result() != null || !now.isBefore(idea.endsAt())).map(IdeaProducer::shown).toList();
        List<ProposedIdeas.Idea> listed = over.subList(0, Math.min(over.size(), CheckedIdeaService.MAX_LISTED));
        return new ProposedIdeas.Rule(rule.name(), ProposedIdeas.Proof.NOT_PROVEN, rule.stopInAtr(), rule.targetInR(),
                rule.pastTest(), CheckedIdeaService.summary(Origin.MARKET_INTELLIGENCE, all, Set.of()),
                rule.markets().stream().map(symbol -> stillAhead(lastLook(rule, symbol, symbols), now)).toList(),
                open, listed, over.size() - listed.size());
    }

    /** Levels of a candle that is over are no longer ahead. */
    private static Look stillAhead(Look look, Instant now) {
        return look.next() == null || now.isBefore(look.next().candleClosesAt()) ? look
                : new Look(look.symbol(), look.marketId(), look.lookedAt(), look.answer(), null);
    }

    private static ProposedIdeas.Idea shown(CheckedIdea idea) {
        return new ProposedIdeas.Idea(idea.ideaId(), idea.marketId(), idea.symbol(), idea.checkedAt(), idea.endsAt(),
                idea.direction(), idea.entryPrice(), idea.stopLoss(), idea.targets().getFirst(), idea.spread(),
                part(idea.proposal().facts(), false), part(idea.proposal().facts(), true), idea.result());
    }

    private static Map<String, BigDecimal> part(Map<String, BigDecimal> facts, boolean context) {
        Map<String, BigDecimal> part = new LinkedHashMap<>();
        facts.forEach((name, value) -> {
            if (name.startsWith(CONTEXT) == context) part.put(context ? name.substring(CONTEXT.length()) : name, value);
        });
        return part;
    }

    private static String key(IdeaRule rule, String symbol) {
        return rule.name() + "|" + symbol;
    }
}
