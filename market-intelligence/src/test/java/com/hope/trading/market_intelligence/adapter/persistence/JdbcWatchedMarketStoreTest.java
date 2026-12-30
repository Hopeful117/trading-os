package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.application.watch.WatchedMarketStore.WatchedMarketEntry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class JdbcWatchedMarketStoreTest {
    private static final Instant T0 = Instant.parse("2027-01-11T08:00:00.123Z");

    @Autowired
    private JdbcWatchedMarketStore store;
    private final String provider = UUID.randomUUID().toString();

    @Test
    void copiesTheFirstListOnlyOnce() {
        store.create(provider, List.of("EUR/USD", "XAU/USD"), T0);
        store.remove(provider, "EUR/USD");
        store.create(provider, List.of("EUR/USD", "GBP/USD"), T0.plusSeconds(60));
        assertThat(store.list(provider)).containsExactly(new WatchedMarketEntry("XAU/USD", T0));

        store.remove(provider, "XAU/USD");
        store.create(provider, List.of("EUR/USD"), T0);
        assertThat(store.list(provider)).isEmpty();
    }

    @Test
    void addsUpToTheMaximumAndNeverTwice() {
        assertThat(store.add(provider, "EUR/USD", 2, T0)).isTrue();
        assertThat(store.add(provider, "GBP/USD", 2, T0.plusSeconds(1))).isTrue();
        assertThat(store.add(provider, "EUR/USD", 2, T0.plusSeconds(2))).isTrue();
        assertThat(store.add(provider, "USD/JPY", 2, T0.plusSeconds(3))).isFalse();
        assertThat(store.list(provider)).extracting(WatchedMarketEntry::symbol).containsExactly("EUR/USD", "GBP/USD");
        assertThat(store.list("OTHER-" + provider)).isEmpty();
        // A list started on the site is not replaced by the settings.
        store.create(provider, List.of("XAU/USD"), T0);
        assertThat(store.list(provider)).hasSize(2);
    }
}
