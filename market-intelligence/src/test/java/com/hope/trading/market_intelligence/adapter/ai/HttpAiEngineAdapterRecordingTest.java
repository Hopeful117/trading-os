package com.hope.trading.market_intelligence.adapter.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hope.trading.market_intelligence.application.port.AiAnalysisCommand;
import com.hope.trading.market_intelligence.application.port.AiCallStore;
import com.hope.trading.market_intelligence.application.port.AiExecutionReference;
import com.hope.trading.market_intelligence.domain.*;
import com.hope.trading.market_intelligence.domain.context.ContextClassification;
import com.hope.trading.market_intelligence.domain.execution.*;
import com.hope.trading.market_intelligence.domain.security.*;
import com.hope.trading.market_intelligence.domain.thesis.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class HttpAiEngineAdapterRecordingTest {
    private static final Instant AT = Instant.parse("2027-01-04T10:00:00Z");

    private final AiEngineClient client = mock(AiEngineClient.class);
    private final AiCallStore calls = mock(AiCallStore.class);
    private final HttpAiEngineAdapter adapter = new HttpAiEngineAdapter(client, calls, 256_000, 1_500);
    private final UUID execution = UUID.randomUUID();
    private final AiExecutionReference reference = new AiExecutionReference(execution.toString());
    private final AiCallStore.Sent sent =
            new AiCallStore.Sent("mock", "fixture", "Instruction", "{}", "schema", 1_500);

    @Test
    void recordsWhatTheEngineSaysItSends() {
        when(client.submit(any())).thenReturn(new AiEngineAcceptedResponse(execution, "ACCEPTED", AT, sent));

        adapter.submit(command(new IntelligenceContext(Map.of())));

        ArgumentCaptor<AiCallStore.Call> call = ArgumentCaptor.forClass(AiCallStore.Call.class);
        verify(calls).submitted(call.capture(), eq(sent), any());
        assertThat(call.getValue().executionId()).isEqualTo(execution);
        assertThat(call.getValue().phase()).isEqualTo("INITIAL");
        assertThat(call.getValue().researchMode()).isEqualTo("THESIS_INTERPRETATION");
    }

    @Test
    void recordsARefusedCallWithoutItsPrivateSections() throws Exception {
        when(client.submit(any())).thenThrow(new IllegalStateException("unreachable"));
        ContextSection account = new ContextSection(ContextSectionType.ACCOUNT, ContextSectionStatus.AVAILABLE,
                ContextSensitivity.USER_PRIVATE, null, null, "balance 99999");
        IntelligenceContext context = new IntelligenceContext(Map.of(ContextSectionType.ACCOUNT, account));

        assertThatThrownBy(() -> adapter.submit(command(context))).isInstanceOf(IllegalStateException.class);

        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);
        verify(calls).notSent(any(), request.capture(), eq("IllegalStateException"));
        assertThat(new ObjectMapper().registerModule(new JavaTimeModule()).writeValueAsString(request.getValue()))
                .contains(execution.toString()).doesNotContain("99999", "ACCOUNT");
    }

    @Test
    void recordsAnAnswerAndAFailureWithItsRawText() {
        when(client.result(execution)).thenReturn(response("RUNNING", null, null),
                response("FAILED", "InvalidInterpretation", "rejected text"));

        assertThat(adapter.result(reference)).isEmpty();
        verifyNoInteractions(calls);
        assertThat(adapter.result(reference)).isEmpty();

        ArgumentCaptor<AiCallStore.Outcome> outcome = ArgumentCaptor.forClass(AiCallStore.Outcome.class);
        verify(calls).finished(eq(execution), outcome.capture());
        assertThat(outcome.getValue().status()).isEqualTo("FAILED");
        assertThat(outcome.getValue().errorType()).isEqualTo("InvalidInterpretation");
        assertThat(outcome.getValue().rawOutput()).isEqualTo("rejected text");
    }

    @Test
    void recordsAFailureSeenOnlyThroughProgress() {
        when(client.progress(execution))
                .thenReturn(new AiEngineProgressResponse(execution, "FAILED", AT, "TimeoutError"));
        when(client.result(execution)).thenReturn(response("FAILED", "TimeoutError", null));

        assertThat(adapter.progress(reference).status()).isEqualTo("FAILED");

        verify(calls).finished(eq(execution), any());
    }

    @Test
    void recordsAnAbandonedCall() {
        adapter.cancel(reference);

        verify(calls).abandoned(execution);
        verify(client).cancel(execution);
    }

    @Test
    void aRecordThatCannotBeWrittenChangesNothing() {
        when(client.submit(any())).thenReturn(new AiEngineAcceptedResponse(execution, "ACCEPTED", AT, sent));
        doThrow(new IllegalStateException("database down")).when(calls).submitted(any(), any(), any());
        doThrow(new IllegalStateException("database down")).when(calls).abandoned(any());

        assertThat(adapter.submit(command(new IntelligenceContext(Map.of())))).isEqualTo(reference);
        adapter.cancel(reference);

        verify(client).cancel(execution);
    }

    private AiEngineResultResponse response(String status, String errorType, String rawOutput) {
        return new AiEngineResultResponse(execution, status, null, null, errorType, errorType, "mock", "fixture",
                AT, AT, null, rawOutput);
    }

    private MarketThesis thesis() {
        return new MarketThesis(UUID.randomUUID(), UUID.randomUUID(), 1, UUID.randomUUID(), "EUR/USD",
                MarketThesisState.NO_TRADE, null, List.of(new MarketThesisEvidence(
                        UUID.randomUUID(), MarketThesisEvidenceRole.MISSING, MarketThesisAvailability.NOT_IMPLEMENTED,
                        null, "MARKET_INTELLIGENCE", "LIQUIDITY", null, "Not implemented", AT, null)),
                List.of("MISSING_LIQUIDITY"), AT, AT, AT, null, UUID.randomUUID(), "market-thesis-composer/v1",
                "a".repeat(64), null);
    }

    private AiAnalysisCommand command(IntelligenceContext context) {
        return new AiAnalysisCommand(execution, List.of("ai-market-reasoning"), context, thesis(),
                new AnalysisExecutionPolicy(Duration.ofSeconds(30), Duration.ofSeconds(30), 1, 1,
                        new ContextLimits(32, 10_000, 1_000, 8, ContextClassification.PUBLIC),
                        new RetryPolicy(0, Duration.ZERO, Set.of()), Map.of(),
                        new DegradationPolicy(true, true, true, true)),
                new ExecutionTrace(execution, execution.toString(), execution.toString(),
                        ServiceIdentity.marketIntelligence(), AuthorizedCapability.SUBMIT_ANALYSIS, "v1", AT));
    }
}
