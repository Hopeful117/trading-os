package com.hope.trading.trading_core.challenge.application;

import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;

/** An account in a challenge can keep its own policy when no rule of the challenge is looser in it (ADR-111). */
final class ChallengePolicyStrictness {
    private ChallengePolicyStrictness() { }

    static boolean atLeastAsStrict(RiskPersistence.Profile account, RiskPersistence.Profile challenge) {
        if (account.id().equals(challenge.id()) && account.semanticVersion().equals(challenge.semanticVersion())) {
            return true;
        }
        return challenge.rules().stream().filter(rule -> "BLOCKING".equals(rule.severity()))
                .allMatch(required -> account.rules().stream().anyMatch(rule -> covers(rule, required)));
    }

    private static boolean covers(RiskPersistence.ProfileRule rule, RiskPersistence.ProfileRule required) {
        if (!rule.ruleId().equals(required.ruleId()) || !"BLOCKING".equals(rule.severity())) return false;
        int comparison = rule.maximumRatio().compareTo(required.maximumRatio());
        // At the same ratio, an inclusive boundary already refuses the limit itself.
        return comparison < 0 || comparison == 0
                && ("INCLUSIVE".equals(rule.breachBoundary()) || "STRICT".equals(required.breachBoundary()));
    }
}
