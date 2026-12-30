package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.application.reading.MarketComparison.SituationType;
import com.hope.trading.market_intelligence.application.watch.MarketWatchQuery;
import com.hope.trading.market_intelligence.application.watch.WatchReading;
import com.hope.trading.market_intelligence.application.watch.WatchedSituation;
import com.hope.trading.market_intelligence.application.watch.WatchedMarkets;
import com.hope.trading.market_intelligence.domain.trendcontext.SwingType;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendDirection;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class JdbcMarketWatchStoreTest {
    private static final Instant T0 = Instant.parse("2027-01-11T08:00:00.123Z");
    private static final Instant T1 = T0.plusSeconds(900);

    @Autowired
    private JdbcMarketWatchStore store;
    @Autowired
    private WatchedMarkets watched;
    @Autowired
    private MarketWatchQuery query;

    @Test
    void isOffByDefault() {
        assertThat(watched.enabled()).isFalse();
        assertThat(query.read(null).on()).isFalse();
    }

    @Test
    void readsBackWhatWasKeptAndUpdatesIt() {
        UUID market = UUID.randomUUID();
        WatchedSituation level = situation(market, "level", new BigDecimal("1.10005"), null, T0);
        WatchedSituation trend = new WatchedSituation(UUID.randomUUID(), market, "trend", SituationType.ALIGNED_TREND,
                List.of("FOUR_HOURS", "ONE_HOUR"), TrendDirection.UP, null, null, null, new BigDecimal("1.1"), true,
                null, T0, T0, null);
        WatchReading partly = new WatchReading("A/USD", market, T0, WatchReading.Problem.PARTLY_OLD_OR_MISSING_DATA,
                Set.of("ONE_DAY", "FOUR_HOURS"));
        store.save("CTRADER", partly, List.of(level, trend));

        assertThat(store.readings("CTRADER", "A/USD", T0)).containsExactly(partly);
        assertThat(store.readings("KRAKEN", "A/USD", T0)).isEmpty();
        assertThat(store.lastReading("CTRADER", "A/USD", true)).isEmpty();
        assertThat(store.openOrSeenSince(market, T1)).usingRecursiveFieldByFieldElementComparator(
                org.assertj.core.api.recursive.comparison.RecursiveComparisonConfiguration.builder()
                        .withComparatorForType(BigDecimal::compareTo, BigDecimal.class).build())
                .containsExactlyInAnyOrder(level, trend);

        WatchReading full = new WatchReading("A/USD", market, T1, null, Set.of());
        store.save("CTRADER", full, List.of(situation(market, "level", new BigDecimal("1.10005"), T1, T0, level)));
        assertThat(store.readings("CTRADER", "A/USD", T0)).containsExactly(partly, full);
        assertThat(store.lastReading("CTRADER", "A/USD", true)).contains(full);
        assertThat(store.lastReading("CTRADER", "A/USD", false)).contains(full);
        assertThat(store.openOrSeenSince(market, T1)).extracting(WatchedSituation::identity).containsExactly("trend");
        assertThat(store.openOrSeenSince(market, T0)).hasSize(2);
    }

    @Test
    void keepsAReadingAndItsSituationsTogetherOrNotAtAll() {
        UUID market = UUID.randomUUID();
        WatchReading tooLong = new WatchReading("B".repeat(200), market, T0, null, Set.of());
        assertThatThrownBy(() -> store.save("CTRADER", tooLong,
                List.of(situation(market, "level", BigDecimal.ONE, null, T0)))).isInstanceOf(RuntimeException.class);
        assertThat(store.openOrSeenSince(market, T0)).isEmpty();
    }

    @Test
    void deletesOnlyWhatIsOld() {
        UUID market = UUID.randomUUID();
        Instant old = Instant.parse("2020-01-01T00:00:00Z");
        Instant recent = Instant.parse("2020-01-02T00:00:00Z");
        store.save("CTRADER", new WatchReading("C/USD", market, old, null, Set.of()),
                List.of(situation(market, "old", BigDecimal.ONE, null, old)));
        store.save("CTRADER", new WatchReading("C/USD", market, recent, null, Set.of()),
                List.of(situation(market, "recent", BigDecimal.ONE, null, recent)));

        store.deleteBefore(recent);

        assertThat(store.readings("CTRADER", "C/USD", old)).hasSize(1);
        assertThat(store.openOrSeenSince(market, old)).extracting(WatchedSituation::identity).containsExactly("recent");
    }

    private static WatchedSituation situation(UUID market, String identity, BigDecimal level, Instant ended,
                                              Instant seen, WatchedSituation... same) {
        return new WatchedSituation(same.length == 0 ? UUID.randomUUID() : same[0].situationId(), market, identity,
                SituationType.NEAR_LEVEL, List.of("ONE_HOUR"), null, level, SwingType.LOW, seen, level, false,
                seen.minusSeconds(900), seen, seen, ended);
    }
}
