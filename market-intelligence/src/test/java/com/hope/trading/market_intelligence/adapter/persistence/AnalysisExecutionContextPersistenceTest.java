package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import com.hope.trading.market_intelligence.adapter.marketdata.TrendContextRoleHistory;
import com.hope.trading.market_intelligence.domain.*;
import com.hope.trading.market_intelligence.domain.artifact.ArtifactFingerprint;
import com.hope.trading.market_intelligence.domain.context.ContextClassification;
import com.hope.trading.market_intelligence.domain.execution.*;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendContextRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class AnalysisExecutionContextPersistenceTest {
    private static final Instant CUTOFF = Instant.parse("2026-12-27T16:00:00Z");

    @Autowired JpaAnalysisExecutionRepository executions;

    @Test
    void reloadsACompletedExecutionWhoseResultCarriesItsContext() {
        UUID marketId = UUID.randomUUID();
        IdempotencyKey key = new IdempotencyKey("context-round-trip-" + marketId);
        IntelligenceContext context = context(marketId);
        executions.save(completedExecution(key, marketId, context));

        IntelligenceContext reloaded = executions.findByIdempotencyKey(key).orElseThrow()
                .result().orElseThrow().context();

        assertThat(reloaded.marketId()).contains(marketId);
        assertThat(reloaded.mode()).contains(AnalysisExecutionMode.PASSIVE);
        assertThat(reloaded.objective()).contains("research");
        assertThat(reloaded.evaluationCutoff()).contains(CUTOFF);
        assertThat(reloaded.schemaVersion()).isEqualTo(context.schemaVersion());
        assertThat(reloaded.quality()).isEqualTo(context.quality());
        assertThat(reloaded.diagnostics()).isEqualTo(context.diagnostics());
        assertThat(reloaded.fingerprint()).isEqualTo(context.fingerprint());
        assertThat(reloaded.sections()).containsOnlyKeys(ContextSectionType.TREND_CONTEXT);
        assertThat(reloaded.section(ContextSectionType.TREND_CONTEXT).orElseThrow().payload())
                .isInstanceOfSatisfying(TrendContextRoleHistory.class, history ->
                        assertThat(history.responsesByRole().get(TrendContextRole.BIAS)).singleElement()
                                .satisfies(candle -> assertThat(candle.close()).isEqualByComparingTo("45484")));
        assertThat(executions.findByResearchScope(List.of(marketId), Instant.EPOCH,
                CUTOFF.plusSeconds(1), EvidenceAcquisitionPolicy.STRICT_OBSERVED)).hasSize(1);
    }

    private IntelligenceContext context(UUID marketId) {
        BigDecimal price = new BigDecimal("45484.000000000000000000");
        OhlcResponse candle = new OhlcResponse(marketId, "KRAKEN", "PF_XBTUSD", "FOUR_HOURS",
                CUTOFF.minusSeconds(14_400), CUTOFF, price, price, price, price, BigDecimal.ONE,
                null, null, true, CUTOFF);
        ContextSection trend = new ContextSection(ContextSectionType.TREND_CONTEXT,
                ContextSectionStatus.AVAILABLE, ContextSensitivity.PUBLIC,
                new TrendContextRoleHistory(Map.of(TrendContextRole.BIAS, List.of(candle)), CUTOFF, CUTOFF,
                        "CONSERVATIVE_SWING_V1", "1.0.0", "trend-context-rules-v1",
                        Map.of(TrendContextRole.BIAS, 1)),
                new ContextProvenance("market-data", CUTOFF, CUTOFF), null);
        ContextSection account = new ContextSection(ContextSectionType.ACCOUNT,
                ContextSectionStatus.AVAILABLE, ContextSensitivity.USER_PRIVATE, null, null, "private");
        return new IntelligenceContext(marketId, AnalysisExecutionMode.PASSIVE, "research", CUTOFF,
                "analysis-context-v1", ContextQuality.COMPLETE, List.of("diagnostic"),
                ArtifactFingerprint.ofInputs(List.of("context")),
                Map.of(ContextSectionType.TREND_CONTEXT, trend, ContextSectionType.ACCOUNT, account));
    }

    private AnalysisExecution completedExecution(
            IdempotencyKey key, UUID marketId, IntelligenceContext context) {
        UUID analysisId = UUID.randomUUID();
        ConsolidatedIntelligence result = new ConsolidatedIntelligence(
                analysisId, marketId, AnalysisExecutionMode.PASSIVE, IntelligenceExecutionStatus.COMPLETE,
                List.of(), List.of(), List.of(),
                new AnalysisExecutionMetadata(analysisId, AnalysisExecutionMode.PASSIVE, CUTOFF, CUTOFF,
                        Duration.ZERO, Duration.ofMinutes(5), List.of(), context.fingerprint().value()),
                context);
        return AnalysisExecution.restore(UUID.randomUUID(), key, AnalysisExecutionStatus.COMPLETED,
                AnalysisResultQuality.COMPLETE,
                new AnalysisExecutionPolicy(Duration.ofMinutes(5), Duration.ofSeconds(30), 0, 1,
                        new ContextLimits(10, 10, 10_000, 5, ContextClassification.PUBLIC),
                        new RetryPolicy(0, Duration.ZERO, Set.of()), Map.of(),
                        new DegradationPolicy(true, true, true, true)),
                CUTOFF, CUTOFF, CUTOFF.plusSeconds(300), CUTOFF, List.of(), RetryMetadata.none(0),
                new AnalysisExecutionProvenance(marketId, AnalysisExecutionMode.PASSIVE, "research", "v1", null, null, null,
                        CUTOFF, EvidenceAcquisitionPolicy.STRICT_OBSERVED),
                new AnalysisTraceMetadata(List.of()), result, null);
    }
}
