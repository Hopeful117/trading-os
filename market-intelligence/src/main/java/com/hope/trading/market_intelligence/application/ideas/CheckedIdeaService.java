package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Origin;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Outcome;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Reason;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Result;
import com.hope.trading.market_intelligence.application.reading.TradeIdea;
import com.hope.trading.market_intelligence.application.reading.TradeIdeaCheck;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/** Keeps the checked ideas, and writes what happened next once they are over. It changes no plan, risk or order. */
@Service
public class CheckedIdeaService {
    private static final Logger log = LoggerFactory.getLogger(CheckedIdeaService.class);
    static final Duration REVISION = Duration.ofHours(1);
    static final int ENOUGH_IDEAS = 30;
    static final int MAX_LISTED = 100;
    static final CheckedIdeas.Rules MEASURED_WITH = new CheckedIdeas.Rules(IdeaResultCalculator.LONGEST_LIFE.toHours(),
            REVISION.toMinutes(), ENOUGH_IDEAS, false, false, false);
    private static final Duration DEFAULT_PERIOD = Duration.ofDays(30);
    static final long OLDEST_LIVE_PRICE_SECONDS = 120;
    /** The provider has the time to publish the last candles. */
    private static final Duration PUBLICATION_DELAY = Duration.ofMinutes(30);
    private static final Duration GIVE_UP = Duration.ofDays(7);
    private static final int IDEAS_PER_TURN = 20;
    /** The most minutes that Market Data gives in one request. */
    private static final Duration PAGE = Duration.ofMinutes(720);

    private final CheckedIdeaStore store;
    private final MarketDataClient marketData;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean();

    public CheckedIdeaService(CheckedIdeaStore store, MarketDataClient marketData, Clock clock) {
        this.store = store;
        this.marketData = marketData;
        this.clock = clock;
    }

    /**
     * The check is more important than its record: a failure is only logged, and gives no identifier.
     */
    public UUID keep(UUID ownerId, Origin origin, TradeIdea idea, TradeIdeaCheck check) {
        try {
            Instant checkedAt = check.checkedAt().truncatedTo(ChronoUnit.MILLIS);
            boolean live = check.spread() != null && check.currentPrice().ageSeconds() <= OLDEST_LIVE_PRICE_SECONDS;
            UUID ideaId = UUID.randomUUID();
            store.add(new CheckedIdea(ideaId, ownerId, origin, idea.marketId(), check.provider(),
                    check.symbol(), checkedAt, IdeaResultCalculator.endOf(checkedAt), idea.direction(),
                    idea.entryType(), check.entryPrice(), idea.stopLoss(), idea.targets(),
                    live ? check.spread().value() : null,
                    check.spreadAhead() == null ? null : check.spreadAhead().usualMaximum(), null, null));
            return ideaId;
        } catch (RuntimeException exception) {
            log.warn("Checked idea not kept market={}", idea.marketId(), exception);
            return null;
        }
    }

    /** The candles can take time, so this leaves the thread shared with the other regular work. */
    @Scheduled(initialDelayString = "${market-intelligence.checked-ideas.initial-delay:PT2M}",
            fixedDelayString = "${market-intelligence.checked-ideas.interval:PT10M}")
    public void start() {
        Thread.ofVirtual().name("checked-ideas").start(this::measureFinishedIdeas);
    }

    void measureFinishedIdeas() {
        if (!running.compareAndSet(false, true)) return;
        try {
            for (CheckedIdea idea : store.waiting(clock.instant().minus(PUBLICATION_DELAY), IDEAS_PER_TURN)) {
                measure(idea);
            }
        } catch (RuntimeException exception) {
            log.warn("Checked ideas not measured", exception);
        } finally {
            running.set(false);
        }
    }

    private void measure(CheckedIdea idea) {
        Result result;
        try {
            result = IdeaResultCalculator.measure(idea, idea.spread() == null ? List.of() : candles(idea));
        } catch (RuntimeException exception) {
            log.warn("Checked idea not measured idea={} errorType={}", idea.ideaId(),
                    exception.getClass().getSimpleName());
            if (clock.instant().isBefore(idea.endsAt().plus(GIVE_UP))) return;
            result = Result.notMeasurable(Reason.CANDLES_UNAVAILABLE);
        }
        store.finish(idea.ideaId(), result, clock.instant().truncatedTo(ChronoUnit.MILLIS));
    }

    private List<OhlcResponse> candles(CheckedIdea idea) {
        return candles(idea, idea.endsAt());
    }

    /**
     * True when the idea is over. The stop or the target can be known before its last hour. Without them, the idea is
     * still open, and the regular work measures it after its end.
     */
    boolean finishedEarly(CheckedIdea idea) {
        Instant now = clock.instant();
        Instant until = now.truncatedTo(ChronoUnit.MINUTES);
        if (!until.isBefore(idea.endsAt())) return true;
        if (!until.isAfter(IdeaResultCalculator.firstMinute(idea.checkedAt()))) return false;
        Result result = IdeaResultCalculator.measure(idea, candles(idea, until));
        if (result.outcome() != Outcome.STOP && result.outcome() != Outcome.FIRST_TARGET) return false;
        store.finish(idea.ideaId(), result, now.truncatedTo(ChronoUnit.MILLIS));
        return true;
    }

    private List<OhlcResponse> candles(CheckedIdea idea, Instant until) {
        List<OhlcResponse> candles = new ArrayList<>();
        Instant from = IdeaResultCalculator.firstMinute(idea.checkedAt());
        while (from.isBefore(until)) {
            Instant to = from.plus(PAGE).isBefore(until) ? from.plus(PAGE) : until;
            candles.addAll(marketData.findOhlcRange(idea.marketId(), "ONE_MINUTE", from, to));
            from = to;
        }
        return candles;
    }

    public CheckedIdeas read(UUID ownerId, Instant since) {
        Instant from = since == null ? clock.instant().minus(DEFAULT_PERIOD) : since;
        List<CheckedIdea> ideas = store.of(ownerId, from);
        Set<UUID> revised = revised(ideas);
        List<CheckedIdea> listed = ideas.subList(Math.max(0, ideas.size() - MAX_LISTED), ideas.size()).reversed();
        return new CheckedIdeas(from, MEASURED_WITH,
                Stream.of(Origin.TRADER, Origin.CLAUDE).map(origin -> summary(origin, ideas, revised)).toList(),
                listed.stream().map(idea -> listed(idea, revised.contains(idea.ideaId()))).toList(),
                ideas.size() - listed.size());
    }

    /** The ideas with these identifiers that this trader can read (Story 0313). */
    public List<IdeaRecord> find(UUID ownerId, Collection<UUID> ideaIds) {
        return store.find(ownerId, ideaIds).stream().map(idea -> IdeaRecord.of(idea, false)).toList();
    }

    /** The ideas checked by this trader from a date until another one, excluded (Story 0313). */
    public List<IdeaRecord> between(UUID ownerId, Instant from, Instant until) {
        // The later ideas are read too, because one of them can revise the last idea of the period.
        List<CheckedIdea> ideas = store.of(ownerId, from);
        Set<UUID> revised = revised(ideas);
        return ideas.stream().filter(idea -> idea.checkedAt().isBefore(until))
                .map(idea -> IdeaRecord.of(idea, revised.contains(idea.ideaId()))).toList();
    }

    /** Followed within one hour by another idea on the same market in the same direction. */
    private static Set<UUID> revised(List<CheckedIdea> ideas) {
        Set<UUID> revised = new HashSet<>();
        for (int index = 0; index < ideas.size(); index++) {
            CheckedIdea idea = ideas.get(index);
            Instant limit = idea.checkedAt().plus(REVISION);
            for (CheckedIdea later : ideas.subList(index + 1, ideas.size())) {
                if (later.checkedAt().isAfter(limit)) break;
                if (later.marketId().equals(idea.marketId()) && later.direction() == idea.direction()) {
                    revised.add(idea.ideaId());
                    break;
                }
            }
        }
        return revised;
    }

    static CheckedIdeas.Summary summary(Origin origin, List<CheckedIdea> ideas, Set<UUID> revised) {
        List<CheckedIdea> own = ideas.stream().filter(idea -> idea.origin() == origin).toList();
        List<CheckedIdea> counted = own.stream().filter(idea -> !revised.contains(idea.ideaId())).toList();
        List<BigDecimal> values = counted.stream().filter(idea -> idea.result() != null && idea.result().r() != null)
                .map(idea -> idea.result().r()).toList();
        BigDecimal average = values.size() < ENOUGH_IDEAS ? null : values.stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
        return new CheckedIdeas.Summary(origin, own.size() - counted.size(),
                (int) counted.stream().filter(idea -> idea.result() == null).count(), values.size(),
                count(counted, Outcome.STOP), count(counted, Outcome.FIRST_TARGET),
                count(counted, Outcome.CLOSED_AFTER_TIME), count(counted, Outcome.ENTRY_NOT_REACHED),
                count(counted, Outcome.NOT_MEASURABLE), average);
    }

    private static int count(List<CheckedIdea> ideas, Outcome outcome) {
        return (int) ideas.stream().filter(idea -> idea.result() != null && idea.result().outcome() == outcome).count();
    }

    private static CheckedIdeas.Idea listed(CheckedIdea idea, boolean revised) {
        return new CheckedIdeas.Idea(idea.ideaId(), idea.origin(), idea.marketId(), idea.symbol(), idea.checkedAt(),
                idea.endsAt(), idea.direction(), idea.entryType(), idea.entryPrice(), idea.stopLoss(), idea.targets(),
                idea.spread(), idea.usualSpreadAhead(), revised, idea.result());
    }
}
