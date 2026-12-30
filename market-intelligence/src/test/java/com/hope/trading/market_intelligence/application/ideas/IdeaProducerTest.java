package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketPriceSnapshotResponse;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import com.hope.trading.market_intelligence.adapter.persistence.JdbcCheckedIdeaStore;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastService;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdea.Outcome;
import com.hope.trading.market_intelligence.application.ideas.IdeaRule.Signal;
import com.hope.trading.market_intelligence.application.ideas.ProposedIdeas.Answer;
import com.hope.trading.market_intelligence.application.reading.MarketReadingService;
import com.hope.trading.market_intelligence.config.MarketWatchProperties;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class IdeaProducerTest {
    /** A Wednesday, 09:00 in New York. */
    private static final Instant HOUR = Instant.parse("2027-02-10T14:00:00Z");
    private static final Duration AFTER = Duration.ofMinutes(3);

    @Autowired
    private JdbcCheckedIdeaStore store;
    private final UUID market = UUID.randomUUID();
    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final MarketReadingService readings = mock(MarketReadingService.class);
    private final RangeForecastService candles = mock(RangeForecastService.class);
    private final IdeaContext context = mock(IdeaContext.class);
    private final IdeaRule rule = spy(new BreakoutAfterAQuietDay());

    @BeforeEach
    void aSignalAndALivePrice() {
        when(marketData.findAllMarkets()).thenReturn(List.of(
                new MarketResponse(market, "CTRADER", "EUR/USD", null, null, "CFD", null)));
        signal(TradeDirection.LONG);
    }

    @Test
    void keepsACompleteIdeaOnce() {
        assertThat(look(HOUR)).isEqualTo(Answer.IDEA);
        assertThat(look(HOUR)).as("after a restart").isEqualTo(Answer.IDEA_STILL_OPEN);

        ProposedIdeas.Rule read = producer(HOUR.plus(AFTER)).read().rules().getFirst();
        assertThat(read.proof()).isEqualTo(ProposedIdeas.Proof.NOT_PROVEN);
        assertThat(read.pastTest().averageR()).isEqualByComparingTo("0.04");
        assertThat(read.real().waiting()).isEqualTo(1);
        assertThat(read.open()).singleElement().satisfies(idea -> {
            assertThat(idea.entryPrice()).as("the ask").isEqualByComparingTo("1.10010");
            assertThat(idea.stopLoss()).isEqualByComparingTo("1.09860");
            assertThat(idea.target()).isEqualByComparingTo("1.10460");
            assertThat(idea.spread()).isEqualByComparingTo("0.0001");
            assertThat(idea.proposedAt()).isEqualTo(HOUR.plus(AFTER));
            assertThat(idea.endsAt()).isEqualTo(HOUR.plus(Duration.ofHours(24)));
            assertThat(idea.facts()).containsEntry("atr", new BigDecimal("0.00100"));
        });
        assertThat(producer(HOUR.plus(Duration.ofHours(24))).read().rules().getFirst().open()).isEmpty();
    }

    @Test
    void keepsTheContextApartFromTheFactsOfTheRule() {
        when(context.read(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Map.of("trendOneHour", BigDecimal.ONE.negate()));
        assertThat(look(HOUR)).isEqualTo(Answer.IDEA);

        verify(context).read(eq(market), eq(TradeDirection.LONG), eq(HOUR.plus(AFTER)),
                eq(HOUR.plus(Duration.ofHours(24))), any(), eq(new BigDecimal("0.00140")),
                eq(new BigDecimal("0.00460")));
        assertThat(producer(HOUR.plus(AFTER)).read().rules().getFirst().open()).singleElement().satisfies(idea -> {
            assertThat(idea.context()).containsOnlyKeys("trendOneHour");
            assertThat(idea.facts()).containsOnlyKeys("atr");
        });
    }

    @Test
    void announcesTheLevelsOfTheNextCandleWhileNoIdeaIsOpen() {
        doReturn(Optional.empty()).when(rule).read(any());
        doReturn(Optional.of(new IdeaRule.Levels(1.101, 1.099))).when(rule).next(any());
        IdeaProducer producer = producer(HOUR.plus(AFTER));
        assertThat(look(producer, history(HOUR, 504))).isEqualTo(Answer.NO_SIGNAL);
        assertThat(producer.read().rules().getFirst().lastLooks().getFirst().next()).isEqualTo(
                new ProposedIdeas.Next(HOUR.plus(Duration.ofHours(1)), new BigDecimal("1.10100"),
                        new BigDecimal("1.09900")));

        signal(TradeDirection.LONG);
        assertThat(look(producer, history(HOUR, 504))).isEqualTo(Answer.IDEA);
        assertThat(producer.read().rules().getFirst().lastLooks().getFirst().next()).isNull();
    }

    @Test
    void aSaleIsOpenedAtTheBidAndEndsBeforeTheWeekend() {
        signal(TradeDirection.SHORT);
        Instant friday = Instant.parse("2027-02-12T14:00:00Z");
        assertThat(look(friday)).isEqualTo(Answer.IDEA);
        assertThat(store.openProposals(rule.name(), market)).singleElement().satisfies(idea -> {
            assertThat(idea.entryPrice()).isEqualByComparingTo("1.10000");
            assertThat(idea.stopLoss()).isEqualByComparingTo("1.10150");
            assertThat(idea.targets().getFirst()).isEqualByComparingTo("1.09550");
            assertThat(idea.endsAt()).isEqualTo("2027-02-12T21:00:00Z");
        });
    }

    @Test
    void saysWhyThereIsNoIdea() {
        assertThat(look(Instant.parse("2027-02-10T22:00:00Z"))).isEqualTo(Answer.DAILY_PAUSE);
        assertThat(look(Instant.parse("2027-02-12T18:00:00Z"))).as("4 hours left").isEqualTo(Answer.IDEA);
        assertThat(look(Instant.parse("2027-02-19T19:00:00Z"))).isEqualTo(Answer.WEEK_ENDS_SOON);

        IdeaProducer late = producer(HOUR.plus(Duration.ofMinutes(11)));
        assertThat(look(late, history(HOUR, 504))).isEqualTo(Answer.OLD_CANDLES);
        assertThat(look(producer(HOUR.plus(AFTER)), history(HOUR, 503))).isEqualTo(Answer.NOT_ENOUGH_CANDLES);
        List<Candle> hole = new ArrayList<>(history(HOUR, 505).candles());
        hole.remove(490);
        assertThat(look(producer(HOUR.plus(AFTER)), history(hole))).isEqualTo(Answer.MISSING_CANDLES);

        Instant next = HOUR.plus(Duration.ofDays(14));
        when(readings.prices(any(), any())).thenAnswer(call -> Map.of(market, price(next.plusSeconds(59))));
        assertThat(look(next)).isEqualTo(Answer.NO_LIVE_PRICE);
        when(readings.prices(any(), any())).thenReturn(Map.of());
        assertThat(look(next)).isEqualTo(Answer.NO_LIVE_PRICE);
        doReturn(Optional.empty()).when(rule).read(any());
        assertThat(look(next)).isEqualTo(Answer.NO_SIGNAL);

        when(marketData.findAllMarkets()).thenReturn(List.of());
        assertThat(look(HOUR)).isEqualTo(Answer.UNKNOWN_MARKET);
        assertThat(producer(HOUR).read().rules().getFirst().lastLooks())
                .extracting(ProposedIdeas.Look::answer).containsExactly(Answer.NOT_LOOKED_YET, Answer.NOT_WATCHED);
    }

    @Test
    void onlyTheWeekendIsANormalHole() {
        Instant sunday = Instant.parse("2027-02-14T22:00:00Z");
        Candle friday = candle(Instant.parse("2027-02-12T21:00:00Z"));
        assertThat(IdeaProducer.hole(List.of(friday, candle(sunday)), 25)).isFalse();
        assertThat(IdeaProducer.hole(List.of(friday, candle(sunday.plus(Duration.ofDays(1)))), 25)).isTrue();
        assertThat(IdeaProducer.hoursToTheWeekend(sunday)).isEqualTo(120);
        assertThat(IdeaProducer.hoursToTheWeekend(Instant.parse("2027-02-13T12:00:00Z"))).isNegative();
    }

    @Test
    void anotherIdeaWaitsUntilTheFirstReachesItsStop() {
        assertThat(look(HOUR)).isEqualTo(Answer.IDEA);
        minutes("1.1000 1.1001 1.0999 1.1000");
        assertThat(look(HOUR.plus(Duration.ofHours(1)))).isEqualTo(Answer.IDEA_STILL_OPEN);

        minutes("1.1000 1.1001 1.0980 1.0990");
        Instant later = HOUR.plus(Duration.ofHours(2));
        assertThat(look(later)).isEqualTo(Answer.IDEA);
        ProposedIdeas.Rule read = producer(later.plus(AFTER)).read().rules().getFirst();
        assertThat(read.open()).hasSize(1);
        assertThat(read.finished()).singleElement().satisfies(idea -> {
            assertThat(idea.result().outcome()).isEqualTo(Outcome.STOP);
            assertThat(idea.result().r()).isEqualByComparingTo("-1");
        });
        assertThat(read.real().stops()).isEqualTo(1);
        assertThat(read.real().averageR()).as("too few ideas").isNull();
    }

    private Answer look(Instant hour) {
        return look(producer(hour.plus(AFTER)), history(hour, 504));
    }

    private Answer look(IdeaProducer producer, RangeForecastService.History history) {
        when(candles.history(market)).thenReturn(history);
        producer.lookAtAll();
        return producer.read().rules().getFirst().lastLooks().getFirst().answer();
    }

    private IdeaProducer producer(Instant now) {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        if (mockingDetails(readings).getStubbings().isEmpty()) {
            when(readings.prices(any(), any())).thenAnswer(call -> Map.of(market, price(latest)));
        }
        latest = now;
        return new IdeaProducer(List.of(rule), candles, readings, marketData, context,
                new CheckedIdeaService(store, marketData, clock), store,
                new MarketWatchProperties(null, List.of("EUR/USD", "XAU/USD"), null), clock);
    }

    private Instant latest;

    private void signal(TradeDirection direction) {
        doReturn(Optional.of(new Signal(direction, 0.001, Map.of("atr", 0.001)))).when(rule).read(any());
    }

    private void minutes(String prices) {
        when(marketData.findOhlcRange(eq(market), any(), any(), any())).thenAnswer(call -> {
            List<OhlcResponse> page = new ArrayList<>();
            for (Instant at = call.getArgument(2); at.isBefore(call.getArgument(3)); at = at.plusSeconds(60)) {
                page.add(IdeaResultCalculatorTest.candle(at, prices, true));
            }
            return page;
        });
    }

    private MarketPriceSnapshotResponse price(Instant at) {
        return new MarketPriceSnapshotResponse(market, "EUR/USD", null, new BigDecimal("1.1000"),
                new BigDecimal("1.1001"), true, at, "AVAILABLE", null, null, at);
    }

    private static RangeForecastService.History history(Instant end, int count) {
        List<Candle> candles = new ArrayList<>();
        for (int hours = count; hours > 0; hours--) candles.add(candle(end.minus(Duration.ofHours(hours))));
        return history(candles);
    }

    private static RangeForecastService.History history(List<Candle> candles) {
        return new RangeForecastService.History("CTRADER", "EURUSD", 5, candles);
    }

    private static Candle candle(Instant at) {
        return new Candle(at, 1.1001, 1.0999, 1.1);
    }
}
