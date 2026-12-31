package com.hope.trading.market_intelligence.application.execution;

import com.hope.trading.market_intelligence.adapter.persistence.InMemoryCapabilityArtifactPersistenceAdapter;
import com.hope.trading.market_intelligence.adapter.persistence.InMemoryCapabilityExecutionRepository;
import com.hope.trading.market_intelligence.application.planning.ArtifactAdapterRegistry;
import com.hope.trading.market_intelligence.application.planning.CapabilityRegistry;
import com.hope.trading.market_intelligence.application.capability.HttpAiEngineDomainCapability;
import com.hope.trading.market_intelligence.application.context.IntelligenceContextAssembler;
import com.hope.trading.market_intelligence.application.planning.ExecutionPlanner;
import com.hope.trading.market_intelligence.application.port.AiEnginePort;
import com.hope.trading.market_intelligence.application.port.AiExecutionProgress;
import com.hope.trading.market_intelligence.application.port.AiExecutionReference;
import com.hope.trading.market_intelligence.application.port.ArtifactPersistencePort;
import com.hope.trading.market_intelligence.application.strategy.AnalysisExecutionPlan;
import com.hope.trading.market_intelligence.application.strategy.AnalysisExecutionStrategy;
import com.hope.trading.market_intelligence.application.strategy.AnalysisStrategyRegistry;
import com.hope.trading.market_intelligence.domain.*;
import com.hope.trading.market_intelligence.domain.capability.*;
import com.hope.trading.market_intelligence.domain.thesis.MarketThesis;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AiCapabilityBoundaryTest {

    @Test
    void aiSlowerThanItsLimitFailsAloneAndLeavesAWarning() {
        AiEnginePort port = mock(AiEnginePort.class);
        AiExecutionReference reference = new AiExecutionReference(UUID.randomUUID().toString());
        when(port.submit(any())).thenReturn(reference);
        when(port.result(reference)).thenReturn(java.util.Optional.empty());
        when(port.progress(reference)).thenReturn(new AiExecutionProgress(
                reference, "RUNNING", 0, 1, Instant.now(), null));
        Capability deterministic = capability("spread-analysis", CapabilityCategory.DETERMINISTIC,
                () -> CapabilityResult.noOpportunity(List.of()));

        CapabilityRegistry registry = new CapabilityRegistry();
        registry.register(deterministic);
        registry.register(new HttpAiEngineDomainCapability(port, Duration.ofMillis(100)));
        IntelligenceContextAssembler contexts = mock(IntelligenceContextAssembler.class);
        when(contexts.assemble(any(), any())).thenReturn(new IntelligenceContext(Map.of()));

        try (LocalCapabilityExecutor executor = new LocalCapabilityExecutor(1, 1)) {
            ConsolidatedIntelligence result = new CapabilityAnalysisCoordinator(
                    new AnalysisStrategyRegistry(List.of(strategy())), contexts,
                    mock(ArtifactPersistencePort.class),
                    new ExecutionPlanner(registry, new ArtifactAdapterRegistry(), Clock.systemUTC()),
                    engine(executor), Clock.systemUTC())
                    .analyze(UUID.randomUUID(), new IntelligenceAnalysisRequest(
                            UUID.randomUUID(), UUID.randomUUID(), AnalysisExecutionMode.ACTIVE, "objective")
                            .withThesis(mock(MarketThesis.class)));

            assertThat(result.status()).isEqualTo(IntelligenceExecutionStatus.PARTIAL);
            assertThat(result.warnings()).contains("ai-market-reasoning ended FAILED");
        }
        verify(port).cancel(reference);
    }

    @Test
    void waitingForAnAiThreadNeitherBlocksNorExpiresAnything() throws Exception {
        Capability ai = capability("ai", CapabilityCategory.AI, () -> {
            pause(300);
            return CapabilityResult.noOpportunity(List.of());
        });
        Capability deterministic = capability("deterministic", CapabilityCategory.DETERMINISTIC,
                () -> CapabilityResult.noOpportunity(List.of()));

        try (LocalCapabilityExecutor executor = new LocalCapabilityExecutor(1, 1)) {
            List<CapabilityExecutionHandle> calls = new ArrayList<>();
            for (int call = 0; call < 3; call++) calls.add(executor.submit(ai, null));

            // Its only thread is free although three AI calls are running or queued.
            executor.submit(deterministic, null).await(Duration.ofMillis(200));
            // The last call waits about 600 ms for its thread, above its 500 ms limit.
            for (CapabilityExecutionHandle call : calls) call.await(Duration.ofMillis(500));
        }
    }

    private static ExecutionEngine engine(LocalCapabilityExecutor executor) {
        return new ExecutionEngine(executor, new InMemoryCapabilityExecutionRepository(),
                new InMemoryCapabilityArtifactPersistenceAdapter(), new BackoffCalculator(),
                (duration, token) -> token.throwIfCancellationRequested(), Clock.systemUTC());
    }

    private static AnalysisExecutionStrategy strategy() {
        return new AnalysisExecutionStrategy() {
            @Override
            public AnalysisExecutionMode mode() {
                return AnalysisExecutionMode.ACTIVE;
            }

            @Override
            public AnalysisExecutionPlan plan(IntelligenceAnalysisRequest request) {
                return new AnalysisExecutionPlan(
                        List.of("spread-analysis", "ai-market-reasoning"), List.of(), 2, Duration.ofSeconds(3));
            }
        };
    }

    private static Capability capability(
            String id, CapabilityCategory category, Supplier<CapabilityResult> behavior) {
        CapabilityMetadata metadata = new CapabilityMetadata(
                new CapabilityId(id), new CapabilityVersion("v1"), category, ExecutionPolicy.ON_DEMAND,
                RetryPolicy.disabled(), List.of(), List.of(), Duration.ofSeconds(2), null);
        return new Capability() {
            @Override public CapabilityMetadata metadata() {
                return metadata;
            }

            @Override public CapabilityResult execute(CapabilityContext context) {
                return behavior.get();
            }
        };
    }

    private static void pause(long milliseconds) {
        try {
            TimeUnit.MILLISECONDS.sleep(milliseconds);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
