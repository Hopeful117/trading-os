package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import com.hope.trading.market_intelligence.adapter.persistence.JdbcCheckedIdeaStore;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.*;
import com.hope.trading.market_intelligence.application.reading.TradeIdea;
import com.hope.trading.market_intelligence.application.reading.TradeIdeaCheck;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CheckedIdeaServiceTest {
    private static final Instant T0 = Instant.parse("2026-12-29T14:05:30Z");
    private static final UUID MARKET = UUID.randomUUID();

    @Autowired
    private JdbcCheckedIdeaStore store;
    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final UUID trader = UUID.randomUUID();

    @Test
    void keepsAnIdeaThenMeasuresItOnce() {
        keep(T0, Origin.CLAUDE, TradeDirection.LONG, 3);
        CheckedIdeas.Idea kept = at(T0).read(trader, null).ideas().getFirst();
        assertThat(kept.origin()).isEqualTo(Origin.CLAUDE);
        assertThat(kept.targets()).containsExactly(new BigDecimal("1.1041"), new BigDecimal("1.1061"));
        assertThat(kept.spread()).isEqualByComparingTo("0.0001");
        assertThat(kept.usualSpreadAhead()).isEqualByComparingTo("0.0016");
        assertThat(kept.result()).isNull();
        assertThat(at(T0).read(UUID.randomUUID(), null).ideas()).as("another trader").isEmpty();

        candles();
        Instant end = T0.plus(Duration.ofHours(24));
        at(end.plus(Duration.ofMinutes(29))).measureFinishedIdeas();
        verifyNoInteractions(marketData);
        at(end.plus(Duration.ofMinutes(30))).measureFinishedIdeas();
        at(end.plus(Duration.ofMinutes(40))).measureFinishedIdeas();
        Instant first = Instant.parse("2026-12-29T14:06:00Z");
        Instant middle = first.plus(Duration.ofHours(12));
        verify(marketData).findOhlcRange(MARKET, "ONE_MINUTE", first, middle);
        verify(marketData).findOhlcRange(MARKET, "ONE_MINUTE", middle, end);
        verifyNoMoreInteractions(marketData);

        CheckedIdeas after = at(end).read(trader, T0);
        assertThat(after.ideas().getFirst().result().outcome()).isEqualTo(Outcome.CLOSED_AFTER_TIME);
        assertThat(after.byOrigin()).extracting(CheckedIdeas.Summary::finished).containsExactly(0, 1);
        assertThat(after.byOrigin().getLast().averageR()).as("too few ideas").isNull();
    }

    @Test
    void triesAgainThenGivesUpWithoutCandles() {
        keep(T0, Origin.TRADER, TradeDirection.LONG, 3);
        when(marketData.findOhlcRange(any(), any(), any(), any())).thenThrow(new IllegalStateException("down"));
        Instant end = T0.plus(Duration.ofHours(24));
        at(end.plus(Duration.ofDays(6))).measureFinishedIdeas();
        assertThat(at(end).read(trader, T0).byOrigin().getFirst().waiting()).isEqualTo(1);
        at(end.plus(Duration.ofDays(7))).measureFinishedIdeas();
        assertThat(at(end).read(trader, T0).ideas().getFirst().result())
                .isEqualTo(Result.notMeasurable(Reason.CANDLES_UNAVAILABLE));
    }

    @Test
    void anOldPriceCannotBeMeasured() {
        keep(T0, Origin.TRADER, TradeDirection.LONG, 121);
        at(T0.plus(Duration.ofDays(2))).measureFinishedIdeas();
        verifyNoInteractions(marketData);
        assertThat(at(T0).read(trader, T0).ideas().getFirst().result().reason()).isEqualTo(Reason.NO_LIVE_PRICE);
    }

    @Test
    void countsOnlyTheLastVersionOfAnIdea() {
        keep(T0, Origin.TRADER, TradeDirection.LONG, 3);
        keep(T0.plusSeconds(600), Origin.TRADER, TradeDirection.SHORT, 3);
        keep(T0.plusSeconds(3600), Origin.CLAUDE, TradeDirection.LONG, 3);
        keep(T0.plusSeconds(7201), Origin.CLAUDE, TradeDirection.LONG, 3);

        CheckedIdeas ideas = at(T0).read(trader, T0);
        assertThat(ideas.ideas()).extracting(CheckedIdeas.Idea::revised).containsExactly(false, false, false, true);
        assertThat(ideas.byOrigin()).extracting(CheckedIdeas.Summary::revised).containsExactly(1, 0);
        assertThat(ideas.byOrigin()).extracting(CheckedIdeas.Summary::waiting).containsExactly(1, 2);
    }

    @Test
    void givesAnAverageWithEnoughFinishedIdeasOnly() {
        for (int day = 0; day < 30; day++) {
            if (day == 29) assertThat(at(T0).read(trader, T0).byOrigin().getFirst().averageR()).isNull();
            keep(T0.plus(Duration.ofDays(day)), Origin.TRADER, TradeDirection.LONG, 3);
            CheckedIdea idea = store.of(trader, T0).getLast();
            boolean won = day % 3 == 0;
            store.finish(idea.ideaId(), new Result(won ? Outcome.FIRST_TARGET : Outcome.STOP, null,
                    new BigDecimal(won ? "2" : "-1"), T0, T0), T0);
            store.finish(idea.ideaId(), Result.notMeasurable(Reason.MISSING_CANDLES), T0);
        }
        CheckedIdeas.Summary summary = at(T0).read(trader, T0).byOrigin().getFirst();
        assertThat(summary.stops()).isEqualTo(20);
        assertThat(summary.firstTargets()).isEqualTo(10);
        assertThat(summary.averageR()).isEqualByComparingTo("0");
    }

    @Test
    void aFailureToKeepNeverReachesTheCheck() {
        CheckedIdeaStore broken = mock(CheckedIdeaStore.class);
        doThrow(new DataAccessResourceFailureException("down")).when(broken).add(any());
        CheckedIdeaService service = new CheckedIdeaService(broken, marketData, Clock.systemUTC());
        assertThatCode(() -> service.keep(trader, Origin.TRADER, idea(TradeDirection.LONG),
                check(T0, TradeDirection.LONG, 3))).doesNotThrowAnyException();
        verify(broken).add(any());
    }

    private void candles() {
        when(marketData.findOhlcRange(eq(MARKET), any(), any(), any())).thenAnswer(call -> {
            List<OhlcResponse> page = new ArrayList<>();
            for (Instant at = call.getArgument(2); at.isBefore(call.getArgument(3)); at = at.plusSeconds(60)) {
                page.add(IdeaResultCalculatorTest.candle(at, "1.1000 1.1001 1.0999 1.1000", true));
            }
            return page;
        });
    }

    @Test
    void givesTheIdeasOfThisTraderForTheReviewOfTheTrades() {
        UUID replaced = at(T0).keep(trader, Origin.TRADER, idea(TradeDirection.LONG), check(T0, TradeDirection.LONG, 3));
        Instant later = T0.plus(Duration.ofMinutes(30));
        UUID last = at(later).keep(trader, Origin.CLAUDE, idea(TradeDirection.LONG),
                check(later, TradeDirection.LONG, 3));
        CheckedIdeaService service = at(later);

        assertThat(service.between(trader, T0, later)).singleElement().satisfies(idea -> {
            assertThat(idea.ideaId()).isEqualTo(replaced);
            assertThat(idea.revised()).as("replaced after the end of the period").isTrue();
            assertThat(idea.firstTarget()).isEqualByComparingTo("1.1041");
            assertThat(idea.outcome()).isNull();
        });
        assertThat(service.find(trader, List.of(replaced, last, UUID.randomUUID())))
                .extracting(IdeaRecord::ideaId).containsExactly(replaced, last);
        assertThat(service.find(UUID.randomUUID(), List.of(last))).as("another trader").isEmpty();
        assertThat(service.find(trader, List.of())).isEmpty();
    }

    private void keep(Instant at, Origin origin, TradeDirection direction, long priceAge) {
        at(at).keep(trader, origin, idea(direction), check(at, direction, priceAge));
    }

    private CheckedIdeaService at(Instant now) {
        return new CheckedIdeaService(store, marketData, Clock.fixed(now, ZoneOffset.UTC));
    }

    private static TradeIdea idea(TradeDirection direction) {
        return new TradeIdea(MARKET, direction, EntryType.MARKET, null, new BigDecimal("1.0981"),
                List.of(new BigDecimal("1.1041"), new BigDecimal("1.1061")));
    }

    private static TradeIdeaCheck check(Instant at, TradeDirection direction, long priceAge) {
        BigDecimal entry = new BigDecimal("1.1001");
        return new TradeIdeaCheck(MARKET, "CTRADER", "EUR/USD", at, direction, EntryType.MARKET, entry,
                new TradeIdeaCheck.CurrentPrice(entry, TradeIdeaCheck.PriceSource.ASK, at, priceAge), null,
                new TradeIdeaCheck.Spread(new BigDecimal("0.0001"), BigDecimal.TEN), null, List.of(), List.of(),
                List.of(), null, new TradeIdeaCheck.SpreadAhead(TradeIdeaCheck.SpreadAheadStatus.AVAILABLE, 24, 24, at,
                9, null, new BigDecimal("0.0016"), null, null, false), null);
    }
}
