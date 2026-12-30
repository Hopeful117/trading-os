package com.hope.trading.market_intelligence.domain.thesis;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MarketThesisDomainTest {
    private static final Instant NOW = Instant.parse("2026-10-25T00:00:00Z");

    @Test
    void blockingContradictionCannotProduceCandidate() {
        MarketThesisEvidence contradiction = new MarketThesisEvidence(
                UUID.randomUUID(), MarketThesisEvidenceRole.CONTRADICTING,
                MarketThesisAvailability.AVAILABLE,
                MarketThesisContradictionSeverity.BLOCKING,
                "STRUCTURE", "structure-1", "M15", "Opposing structure", NOW, null);
        MarketThesisScenario scenario = new MarketThesisScenario(
                MarketThesisScenario.Direction.LONG, "Conditional long", "Reclaim", "Break",
                "level-1");

        assertThrows(IllegalArgumentException.class, () -> new MarketThesis(
                UUID.randomUUID(), UUID.randomUUID(), 1, UUID.randomUUID(), "BTC/EUR",
                MarketThesisState.CANDIDATE, scenario, List.of(contradiction), List.of(),
                NOW, NOW, NOW, null, null, "composer/v1", "a".repeat(64), null));
    }

    @Test
    void missingEvidenceIsRepresentedWithoutSupport() {
        MarketThesisEvidence evidence = new MarketThesisEvidence(
                UUID.randomUUID(), MarketThesisEvidenceRole.MISSING,
                MarketThesisAvailability.NOT_IMPLEMENTED, null,
                "MARKET_INTELLIGENCE", "MOMENTUM", null,
                "Momentum is not implemented", NOW, null);

        assertEquals(MarketThesisEvidenceRole.MISSING, evidence.role());
        assertEquals(MarketThesisAvailability.NOT_IMPLEMENTED, evidence.availability());
        assertFalse(evidence.required());
    }

    @Test
    void subMicrosecondEvidenceCutoffDriftIsEquivalentToPersistedThesisCutoff() {
        MarketThesisEvidence evidence = new MarketThesisEvidence(
                UUID.randomUUID(), MarketThesisEvidenceRole.MISSING,
                MarketThesisAvailability.UNKNOWN, null,
                "MARKET_INTELLIGENCE", "MOMENTUM", null,
                "Momentum is not implemented", NOW, null,
                null, "BTC/EUR", null, "composer/v1", NOW.plusNanos(999), false);

        MarketThesis thesis = assertDoesNotThrow(() -> new MarketThesis(
                UUID.randomUUID(), UUID.randomUUID(), 1, UUID.randomUUID(), "BTC/EUR",
                MarketThesisState.NO_TRADE, null, List.of(evidence), List.of(),
                NOW, NOW, NOW, null, null, "composer/v1", "a".repeat(64), null));

        org.assertj.core.api.Assertions.assertThat(thesis.sourceCutoff()).isEqualTo(NOW);
        org.assertj.core.api.Assertions.assertThat(thesis.evidence().getFirst().sourceCutoff())
                .isEqualTo(NOW);
    }

    @Test
    void evidenceCutoffAfterPersistedThesisCutoffIsRejectedAtMicrosecondPrecision() {
        MarketThesisEvidence evidence = new MarketThesisEvidence(
                UUID.randomUUID(), MarketThesisEvidenceRole.MISSING,
                MarketThesisAvailability.UNKNOWN, null,
                "MARKET_INTELLIGENCE", "MOMENTUM", null,
                "Momentum is not implemented", NOW, null,
                null, "BTC/EUR", null, "composer/v1", NOW.plusNanos(1_000), false);

        assertThrows(IllegalArgumentException.class, () -> new MarketThesis(
                UUID.randomUUID(), UUID.randomUUID(), 1, UUID.randomUUID(), "BTC/EUR",
                MarketThesisState.NO_TRADE, null, List.of(evidence), List.of(),
                NOW, NOW, NOW, null, null, "composer/v1", "a".repeat(64), null));
    }
}
