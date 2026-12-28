package com.hope.trading.broker_service.ctrader.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.time.Duration;

@ConfigurationProperties(prefix = "ctrader.safety")
public record CTraderSafetyProperties(
        boolean enabled,
        boolean executionEnabled,
        long dailyRequestBudget,
        long alertThreshold,
        long hardStop,
        Duration snapshotCooldown,
        Duration snapshotLease,
        Duration marginInterval,
        Long automaticDailyLimit) {

    /** Trading Core rejects margin facts older than this, so a longer interval would block it. */
    private static final Duration MARGIN_FRESHNESS_LIMIT = Duration.ofMinutes(5);
    private static final Duration DEFAULT_MARGIN_INTERVAL = Duration.ofSeconds(10);
    private static final long DEFAULT_AUTOMATIC_DAILY_LIMIT = 500;

    public CTraderSafetyProperties(boolean enabled, long dailyRequestBudget, long alertThreshold,
                                   long hardStop, Duration snapshotCooldown, Duration snapshotLease) {
        this(enabled, false, dailyRequestBudget, alertThreshold, hardStop, snapshotCooldown, snapshotLease);
    }

    public CTraderSafetyProperties(boolean enabled, boolean executionEnabled, long dailyRequestBudget,
                                   long alertThreshold, long hardStop, Duration snapshotCooldown,
                                   Duration snapshotLease) {
        this(enabled, executionEnabled, dailyRequestBudget, alertThreshold, hardStop, snapshotCooldown,
                snapshotLease, DEFAULT_MARGIN_INTERVAL);
    }

    public CTraderSafetyProperties(boolean enabled, boolean executionEnabled, long dailyRequestBudget,
                                   long alertThreshold, long hardStop, Duration snapshotCooldown,
                                   Duration snapshotLease, Duration marginInterval) {
        this(enabled, executionEnabled, dailyRequestBudget, alertThreshold, hardStop, snapshotCooldown,
                snapshotLease, marginInterval, null);
    }

    public long effectiveRequestLimit() {
        return Math.min(dailyRequestBudget, hardStop);
    }

    @ConstructorBinding
    public CTraderSafetyProperties {
        if (executionEnabled && !enabled) {
            throw new IllegalArgumentException("cTrader execution requires the safety guard to be enabled");
        }
        if (dailyRequestBudget <= 0 || alertThreshold <= 0 || hardStop <= 0
                || alertThreshold > hardStop || hardStop > dailyRequestBudget) {
            throw new IllegalArgumentException("Invalid cTrader safety request budget");
        }
        if (snapshotCooldown.isNegative() || snapshotLease.isZero() || snapshotLease.isNegative()) {
            throw new IllegalArgumentException("Invalid cTrader safety snapshot durations");
        }
        if (marginInterval == null) marginInterval = DEFAULT_MARGIN_INTERVAL;
        if (marginInterval.isNegative() || marginInterval.compareTo(MARGIN_FRESHNESS_LIMIT) > 0) {
            throw new IllegalArgumentException("Invalid cTrader margin interval");
        }
        if (automaticDailyLimit == null) {
            automaticDailyLimit = Math.min(DEFAULT_AUTOMATIC_DAILY_LIMIT, hardStop);
        }
        if (automaticDailyLimit < 0 || automaticDailyLimit > hardStop) {
            throw new IllegalArgumentException("Invalid cTrader automatic synchronization limit");
        }
    }
}
