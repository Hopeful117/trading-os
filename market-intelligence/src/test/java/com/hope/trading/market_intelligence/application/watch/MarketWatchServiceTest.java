package com.hope.trading.market_intelligence.application.watch;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.application.reading.MarketComparison;
import com.hope.trading.market_intelligence.application.reading.MarketComparison.*;
import com.hope.trading.market_intelligence.application.reading.MarketComparisonService;
import com.hope.trading.market_intelligence.application.reading.MarketComparisonService.WatchedMarket;
import com.hope.trading.market_intelligence.application.reading.MarketReading.PriceSource;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.watch.WatchReading.Problem;
import com.hope.trading.market_intelligence.config.MarketWatchProperties;
import com.hope.trading.market_intelligence.domain.trendcontext.SwingType;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendDirection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Each line of the table "What counts as new" of Story 0280, and the periods without a reading. */
class MarketWatchServiceTest {
    private static final Instant START = Instant.parse("2027-01-11T08:00:00Z");
    private static final String BIAS = "FOUR_HOURS";
    private static final String SETUP = "ONE_HOUR";
    private static final Situation UP = trend(TrendDirection.UP);
    private static final Situation DOWN = trend(TrendDirection.DOWN);

    private final UUID euro = UUID.randomUUID();
    private final UUID gold = UUID.randomUUID();
    private final MovingClock clock = new MovingClock();
    private final MarketComparisonService comparisons = mock(MarketComparisonService.class);
    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final InMemoryMarketWatchStore store = new InMemoryMarketWatchStore();

    @BeforeEach
    void setUp() {
        when(marketData.findAllMarkets()).thenReturn(List.of(market(euro, "CTRADER", "EUR/USD"),
                market(UUID.randomUUID(), "KRAKEN", "EUR/USD"), market(gold, "CTRADER", "XAU/USD")));
    }

    @Test
    void doesNothingWithoutAMarket() {
        MarketWatchService off = service();
        off.start();
        assertThat(query().read(null)).satisfies(watch -> {
            assertThat(watch.on()).isFalse();
            assertThat(watch.markets()).isEmpty();
        });
        verifyNoInteractions(marketData, comparisons);
        assertThat(store.readings).isEmpty();
    }

    @Test
    void keepsTheFirstReadingAsTheStartingPoint() {
        read(UP);

        MarketWatch watch = query("EUR/USD").read(null);
        assertThat(watch.newSituations()).isEmpty();
        assertThat(watch.alreadyPresent()).singleElement()
                .satisfies(value -> assertThat(value.absentAt()).isNull());
    }

    @Test
    void tellsANewSituationOnceWithItsFacts() {
        read();
        next();
        read(near("1.1000"));
        next();
        read(near("1.1000"));

        assertThat(query("EUR/USD").read(null).newSituations()).singleElement().satisfies(value -> {
            assertThat(value.symbol()).isEqualTo("EUR/USD");
            assertThat(value.type()).isEqualTo(SituationType.NEAR_LEVEL);
            assertThat(value.levelPrice()).isEqualByComparingTo("1.1");
            assertThat(value.price()).isEqualByComparingTo("1.1004");
            assertThat(value.absentAt()).isEqualTo(START);
            assertThat(value.appearedAt()).isEqualTo(START.plus(Duration.ofMinutes(15)));
            assertThat(value.lastSeenAt()).isEqualTo(START.plus(Duration.ofMinutes(30)));
            assertThat(value.endedAt()).isNull();
        });
    }

    @Test
    void takesAnotherDirectionOrLevelAsNew() {
        read(UP, near("1.1000"));
        next();
        read(DOWN, near("1.1000"));
        next();
        read(DOWN, near("1.1020"));

        assertThat(query("EUR/USD").read(null).newSituations())
                .extracting(MarketWatch.Situation::type, MarketWatch.Situation::direction)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(SituationType.NEAR_LEVEL, null),
                        org.assertj.core.groups.Tuple.tuple(SituationType.ALIGNED_TREND, TrendDirection.DOWN));
    }

    @Test
    void repeatsASituationOnlyAfterFourHours() {
        read();
        next();
        read(UP);
        next();
        read();
        assertThat(situations()).singleElement().satisfies(value -> assertThat(value.endedAt()).isEqualTo(clock.now));

        // Last seen 3 h 45 before.
        clock.now = clock.now.plus(Duration.ofMinutes(210));
        read(UP);
        assertThat(situations()).singleElement().satisfies(value -> assertThat(value.endedAt()).isNull());

        next();
        read();
        clock.now = clock.now.plus(Duration.ofHours(4));
        read(UP);
        assertThat(situations()).hasSize(2);
        assertThat(query("EUR/USD").read(null).newSituations()).hasSize(2);
    }

    @Test
    void changesNothingWhenTheMarketIsNotReadOrOld() {
        read(UP);
        next();
        when(comparisons.readForWatch(euro)).thenReturn(
                new WatchedMarket(null, Set.of(), BIAS, SETUP, NotReadReason.CANDLES_UNAVAILABLE));
        service("EUR/USD").readAll();
        next();
        read(Set.of(BIAS, SETUP), DOWN);

        assertThat(situations()).singleElement().satisfies(value -> {
            assertThat(value.direction()).isEqualTo(TrendDirection.UP);
            assertThat(value.endedAt()).isNull();
        });
        assertThat(query("EUR/USD").read(START).markets()).singleElement().satisfies(market ->
                assertThat(market.notWatched()).singleElement().satisfies(period -> {
                    assertThat(period.from()).isEqualTo(START);
                    assertThat(period.reasons()).containsExactlyInAnyOrder(
                            Problem.CANDLES_UNAVAILABLE, Problem.OLD_OR_MISSING_DATA);
                }));
    }

    @Test
    void concludesNothingFromOneOldTimeframe() {
        Situation setupBreak = situation(SituationType.STRUCTURE_BREAK, SETUP, "1.2000");
        read(Set.of(BIAS), setupBreak);
        next();
        // The daily and setup candles are readable: the break ended. The 4-hour ones appear for the first time.
        read(UP);

        assertThat(situations()).extracting(WatchedSituation::type, WatchedSituation::startingPoint,
                value -> value.endedAt() != null).containsExactly(
                org.assertj.core.groups.Tuple.tuple(SituationType.STRUCTURE_BREAK, true, true),
                org.assertj.core.groups.Tuple.tuple(SituationType.ALIGNED_TREND, true, false));

        next();
        read(Set.of(BIAS));
        assertThat(situations().getLast().endedAt()).isNull();
    }

    @Test
    void continuesAfterARestartWithoutRepeating() {
        read();
        next();
        read(UP);
        clock.now = clock.now.plus(Duration.ofHours(10));
        // Each reading of this test already uses a new service: only the store remains.
        read(UP);

        assertThat(situations()).hasSize(1);
        MarketWatch watch = query("EUR/USD").read(null);
        assertThat(watch.newSituations()).hasSize(1);
        assertThat(watch.markets().getFirst().notWatched()).extracting(MarketWatch.NotWatched::from)
                .contains(START.plus(Duration.ofMinutes(15)));
        assertThat(watch.markets().getFirst().notWatched().getLast().reasons()).isEmpty();
    }

    @Test
    void readsTheOtherMarketsWhenOneFails() {
        when(comparisons.readForWatch(euro)).thenThrow(new IllegalStateException("unexpected"));
        when(comparisons.readForWatch(gold)).thenReturn(watched(gold, Set.of(), UP));

        service("EUR/USD", "ABC/USD", "XAU/USD").readAll();

        assertThat(store.readings).extracting(WatchReading::symbol, WatchReading::problem).containsExactly(
                org.assertj.core.groups.Tuple.tuple("ABC/USD", Problem.UNKNOWN_MARKET),
                org.assertj.core.groups.Tuple.tuple("XAU/USD", null));
        assertThat(situations()).singleElement().satisfies(value -> assertThat(value.marketId()).isEqualTo(gold));
        // Nothing was kept for the euro: the whole period is given as not watched.
        assertThat(query("EUR/USD").read(null).markets().getFirst().notWatched()).hasSize(1);
    }

    @Test
    void watchesTheCfdWhenTheProviderHasTheSameSymbolTwice() {
        when(marketData.findAllMarkets()).thenReturn(List.of(spot("EUR/USD"), market(euro, "CTRADER", "EUR/USD")));
        read(UP);

        assertThat(store.readings).singleElement().satisfies(reading -> {
            assertThat(reading.problem()).isNull();
            assertThat(reading.marketId()).isEqualTo(euro);
        });
        verify(comparisons, only()).readForWatch(euro);
    }

    @Test
    void doesNotChooseBetweenTwoMarketsOfTheSameProduct() {
        for (List<MarketResponse> same : List.of(List.of(spot("EUR/USD"), spot("EUR/USD")),
                List.of(market(euro, "CTRADER", "EUR/USD"), market(gold, "CTRADER", "EUR/USD")))) {
            when(marketData.findAllMarkets()).thenReturn(same);
            service("EUR/USD").readAll();
        }

        assertThat(store.readings).hasSize(2).extracting(WatchReading::problem).containsOnly(Problem.AMBIGUOUS_MARKET);
        verifyNoInteractions(comparisons);
    }

    @Test
    void namesAnUnavailableCatalogue() {
        when(marketData.findAllMarkets()).thenThrow(new IllegalStateException("down"));
        service("EUR/USD").readAll();
        assertThat(store.readings).singleElement()
                .satisfies(value -> assertThat(value.problem()).isEqualTo(Problem.CATALOGUE_UNAVAILABLE));
        verifyNoInteractions(comparisons);
    }

    @Test
    void leavesOutATurnDuringAReading() throws Exception {
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(comparisons.readForWatch(euro)).thenAnswer(call -> {
            reading.countDown();
            release.await(10, TimeUnit.SECONDS);
            return watched(euro, Set.of());
        });
        MarketWatchService service = service("EUR/USD");
        Thread first = Thread.ofVirtual().start(service::readAll);
        assertThat(reading.await(10, TimeUnit.SECONDS)).isTrue();

        assertThat(service.readAll()).isFalse();
        release.countDown();
        first.join();
        assertThat(store.readings).hasSize(1);
        assertThat(service.readAll()).isTrue();
    }

    @Test
    void readsAnAddedMarketAloneAndWithoutARestart() {
        WatchedMarkets list = WatchedMarketsFixture.watching();
        MarketWatchService running = new MarketWatchService(comparisons, marketData, store, list, clock);
        assertThat(running.readAll()).isTrue();
        assertThat(store.readings).isEmpty();

        when(comparisons.readForWatch(gold)).thenReturn(watched(gold, Set.of(), UP));
        list.add("XAU/USD");
        running.readSoon("XAU/USD");
        await(() -> store.readings.size() == 1);
        assertThat(store.readings.getFirst().symbol()).isEqualTo("XAU/USD");

        list.remove("XAU/USD");
        running.readSoon("XAU/USD");
        running.readAll();
        assertThat(store.readings).hasSize(1);
        assertThat(new MarketWatchQuery(store, list, clock).read(null).on()).isFalse();
    }

    @Test
    void readsAMarketAddedDuringAReadingWhenItEnds() throws Exception {
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(comparisons.readForWatch(euro)).thenAnswer(call -> {
            reading.countDown();
            release.await(10, TimeUnit.SECONDS);
            return watched(euro, Set.of());
        });
        when(comparisons.readForWatch(gold)).thenReturn(watched(gold, Set.of()));
        WatchedMarkets list = WatchedMarketsFixture.watching("EUR/USD");
        MarketWatchService running = new MarketWatchService(comparisons, marketData, store, list, clock);
        Thread first = Thread.ofVirtual().start(running::readAll);
        assertThat(reading.await(10, TimeUnit.SECONDS)).isTrue();

        list.add("XAU/USD");
        running.readSoon("XAU/USD");
        release.countDown();
        first.join();
        await(() -> store.readings.size() == 2);
        assertThat(store.readings).extracting(WatchReading::symbol).containsExactly("EUR/USD", "XAU/USD");
    }

    private static void await(java.util.function.BooleanSupplier condition) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < end) Thread.onSpinWait();
        assertThat(condition.getAsBoolean()).isTrue();
    }

    @Test
    void deletesWhatIsOlderThanThirtyDays() {
        read(UP);
        clock.now = START.plus(Duration.ofDays(31));
        read();
        assertThat(situations()).isEmpty();
        assertThat(store.readings).hasSize(1);
    }

    @Test
    void givesTheNextPeriodWithoutRepeatingOrLosing() {
        read();
        next();
        read(UP);
        MarketWatch before = new MarketWatchQuery(store, WatchedMarketsFixture.watching("EUR/USD"), clock).read(null);
        // The reading was kept less than the margin ago: it waits for the next question.
        assertThat(before.newSituations()).isEmpty();
        assertThat(before.alreadyPresent()).isEmpty();

        clock.now = clock.now.plusSeconds(60);
        MarketWatch after = query("EUR/USD").read(before.until());
        assertThat(after.newSituations()).hasSize(1);
        clock.now = clock.now.plusSeconds(60);
        MarketWatch later = query("EUR/USD").read(after.until());
        assertThat(later.newSituations()).isEmpty();
        assertThat(later.alreadyPresent()).hasSize(1);
        assertThat(later.markets().getFirst().notWatched()).isEmpty();
    }

    @Test
    void boundsThePeriodAndTheAnswer() {
        read();
        for (int index = 0; index < 60; index++) {
            next();
            read(near("1." + (2000 + index)));
        }
        clock.now = clock.now.plusSeconds(10);
        MarketWatch watch = query("EUR/USD").read(Instant.EPOCH);
        assertThat(watch.newSituations()).hasSize(MarketWatchQuery.MAX_NEW);
        assertThat(watch.newSituations().getFirst().levelPrice()).isEqualByComparingTo("1.2059");
        assertThat(watch.olderNewSituationsLeftOut()).isEqualTo(10);
        assertThat(Duration.between(watch.from(), clock.now)).isEqualTo(Duration.ofDays(30));
        assertThatThrownBy(() -> query("EUR/USD").read(clock.now.plusSeconds(6)))
                .isInstanceOf(MarketReadingException.class);
    }

    @Test
    void refusesTooManyMarketsOrATooShortInterval() {
        assertThatThrownBy(() -> new MarketWatchProperties("CTRADER", java.util.Collections.nCopies(1, "A"),
                Duration.ofMinutes(4))).isInstanceOf(IllegalArgumentException.class);
        List<String> eleven = java.util.stream.IntStream.range(0, 11).mapToObj(index -> "M" + index + "/USD").toList();
        assertThatThrownBy(() -> new MarketWatchProperties(null, eleven, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new MarketWatchProperties(" ", List.of(" ", "EUR/USD ", "EUR/USD"), null)).satisfies(value -> {
            assertThat(value.provider()).isEqualTo("CTRADER");
            assertThat(value.markets()).containsExactly("EUR/USD");
            assertThat(value.interval()).isEqualTo(Duration.ofMinutes(15));
        });
    }

    private void next() {
        clock.now = clock.now.plus(Duration.ofMinutes(15));
    }

    private void read(Situation... situations) {
        read(Set.of(), situations);
    }

    private void read(Set<String> unusable, Situation... situations) {
        doReturn(watched(euro, unusable, situations)).when(comparisons).readForWatch(euro);
        assertThat(service("EUR/USD").readAll()).isTrue();
    }

    private List<WatchedSituation> situations() {
        return List.copyOf(store.situations.values());
    }

    private MarketWatchService service(String... markets) {
        return new MarketWatchService(comparisons, marketData, store, WatchedMarketsFixture.watching(markets), clock);
    }

    /** Asked five seconds later, so that the last reading is included. */
    private MarketWatchQuery query(String... markets) {
        return new MarketWatchQuery(store, WatchedMarketsFixture.watching(markets), Clock.offset(clock, MarketWatchQuery.MARGIN));
    }

    private static WatchedMarket watched(UUID marketId, Set<String> unusable, Situation... situations) {
        return new WatchedMarket(new MarketComparison.Market(marketId, "CTRADER", "EUR/USD",
                new Price(new BigDecimal("1.1004"), PriceSource.MIDDLE_OF_BID_AND_ASK, 0), List.of(),
                List.of(situations), List.of()), unusable, BIAS, SETUP, null);
    }

    private static MarketResponse market(UUID marketId, String provider, String symbol) {
        return new MarketResponse(marketId, provider, symbol, null, null, "CFD", null);
    }

    private static MarketResponse spot(String symbol) {
        return new MarketResponse(UUID.randomUUID(), "CTRADER", symbol, null, null, "SPOT", null);
    }

    private static Situation trend(TrendDirection direction) {
        return new Situation(SituationType.ALIGNED_TREND, List.of(BIAS, SETUP), direction, null);
    }

    private static Situation near(String level) {
        return situation(SituationType.NEAR_LEVEL, SETUP, level);
    }

    /** The distance changes at each call: it must not change the identity. */
    private static Situation situation(SituationType type, String interval, String level) {
        BigDecimal distance = new BigDecimal(Math.random());
        return new Situation(type, List.of(interval), null,
                new Level(new BigDecimal(level), SwingType.HIGH, START.minusSeconds(3600), distance, distance));
    }

    private static final class MovingClock extends Clock {
        private Instant now = START;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
