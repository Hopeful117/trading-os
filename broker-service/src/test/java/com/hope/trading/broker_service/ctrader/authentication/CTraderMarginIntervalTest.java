package com.hope.trading.broker_service.ctrader.authentication;

import com.hope.trading.broker_service.ctrader.config.CTraderSafetyProperties;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CTraderMarginIntervalTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    @Test
    void marginAndSnapshotUseTheirOwnIntervals() {
        assertThat(claimCutoff(true)).isEqualTo(NOW.minusSeconds(10));
        assertThat(claimCutoff(false)).isEqualTo(NOW.minus(Duration.ofMinutes(20)));
    }

    @Test
    void marginIntervalCannotExceedTheFreshnessLimit() {
        assertThatThrownBy(() -> properties(Duration.ofMinutes(5).plusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> properties(Duration.ofSeconds(-1))).isInstanceOf(IllegalArgumentException.class);
        assertThat(properties(null).marginInterval()).isEqualTo(Duration.ofSeconds(10));
    }

    private Instant claimCutoff(boolean margin) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Object[] claim = new Object[1];
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(call -> {
            Object[] arguments = call.getArguments();
            if (((String) arguments[0]).contains("last_snapshot_at <= ?")) claim[0] = arguments[arguments.length - 1];
            return 1;
        });
        var guard = new CTraderRequestSafetyGuard(jdbc, properties(Duration.ofSeconds(10)),
                Clock.fixed(NOW, ZoneOffset.UTC));
        if (margin) guard.acquireExpectedMargin("1001");
        else guard.acquireSnapshot("1001");
        return ((OffsetDateTime) claim[0]).toInstant();
    }

    private CTraderSafetyProperties properties(Duration marginInterval) {
        return new CTraderSafetyProperties(true, false, 1000, 700, 800, Duration.ofMinutes(20),
                Duration.ofMinutes(30), marginInterval);
    }
}
