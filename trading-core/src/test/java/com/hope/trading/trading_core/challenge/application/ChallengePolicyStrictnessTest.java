package com.hope.trading.trading_core.challenge.application;

import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ChallengePolicyStrictnessTest {
    private final RiskPersistence.Profile challenge = profile(rule("DAILY_DRAWDOWN", "BLOCKING", "0.05", "STRICT"));

    @Test
    void acceptsALowerLimitAndAnEqualOneAtLeastAsStrictOnTheBoundary() {
        assertThat(accepts(rule("DAILY_DRAWDOWN", "BLOCKING", "0.03", "STRICT"))).isTrue();
        assertThat(accepts(rule("DAILY_DRAWDOWN", "BLOCKING", "0.05", "INCLUSIVE"))).isTrue();
        assertThat(accepts(rule("DAILY_DRAWDOWN", "BLOCKING", "0.0500", "STRICT"))).isTrue();
        assertThat(ChallengePolicyStrictness.atLeastAsStrict(
                profile(rule("DAILY_DRAWDOWN", "BLOCKING", "0.05", "STRICT")),
                profile(rule("DAILY_DRAWDOWN", "BLOCKING", "0.05", "INCLUSIVE")))).isFalse();
    }

    @Test
    void refusesAHigherLimitAWarningAndAMissingRule() {
        assertThat(accepts(rule("DAILY_DRAWDOWN", "BLOCKING", "0.051", "INCLUSIVE"))).isFalse();
        assertThat(accepts(rule("DAILY_DRAWDOWN", "WARNING", "0.01", "INCLUSIVE"))).isFalse();
        assertThat(accepts(rule("MAX_EXPOSURE", "BLOCKING", "0.01", "INCLUSIVE"))).isFalse();
    }

    private boolean accepts(RiskPersistence.ProfileRule rule) {
        return ChallengePolicyStrictness.atLeastAsStrict(profile(rule), challenge);
    }

    private static RiskPersistence.Profile profile(RiskPersistence.ProfileRule... rules) {
        return new RiskPersistence.Profile(UUID.randomUUID(), "1.0.0", "policy", "1.0.0", "PLATFORM",
                Instant.EPOCH, "test", null, null, List.of(rules));
    }

    private static RiskPersistence.ProfileRule rule(String id, String severity, String ratio, String boundary) {
        return new RiskPersistence.ProfileRule(id, "1.0.0", "ACCOUNT", severity, 1, new BigDecimal(ratio), "test",
                boundary);
    }
}
