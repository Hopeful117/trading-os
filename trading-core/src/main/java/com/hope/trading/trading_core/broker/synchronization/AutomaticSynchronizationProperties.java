package com.hope.trading.trading_core.broker.synchronization;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * @param enabled      single switch of the automatic synchronization
 * @param interval     time between two synchronizations of an account
 * @param orderDelay   time left to the broker to fill an accepted order before reading it
 * @param minimumDelay time between two snapshots accepted by the broker service, with a small margin
 */
@ConfigurationProperties(prefix = "trading.automatic-synchronization")
public record AutomaticSynchronizationProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("PT30M") Duration interval,
        @DefaultValue("PT10S") Duration orderDelay,
        @DefaultValue("PT2M10S") Duration minimumDelay) {

    public AutomaticSynchronizationProperties {
        if (interval.compareTo(minimumDelay) < 0 || minimumDelay.isNegative() || orderDelay.isNegative()) {
            throw new IllegalArgumentException("Invalid automatic synchronization delays");
        }
    }
}
