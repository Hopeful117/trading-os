package com.hope.trading.market_intelligence.adapter.ai;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.hope.trading.market_intelligence.application.port.AiCallStore;
import com.hope.trading.market_intelligence.application.port.AiHypothesisReconciliation;

record AiEngineAcceptedResponse(UUID executionId, String status, Instant acceptedAt, AiCallStore.Sent sent) {
    AiEngineAcceptedResponse(UUID executionId, String status, Instant acceptedAt) {
        this(executionId, status, acceptedAt, null);
    }
}

record AiEngineProgressResponse(UUID executionId, String status, Instant updatedAt, String errorType) {
}

record AiEngineResultResponse(
        UUID executionId,
        String status,
        String quality,
        InterpretationWire result,
        String errorType,
        String errorMessage,
        String provider,
        String model,
        Instant acceptedAt,
        Instant completedAt,
        AiProvenanceWire provenance,
        String rawOutput
) {
    AiEngineResultResponse(UUID executionId, String status, String quality, InterpretationWire result,
                           String errorType, String errorMessage, String provider, String model,
                           Instant acceptedAt, Instant completedAt, AiProvenanceWire provenance) {
        this(executionId, status, quality, result, errorType, errorMessage, provider, model,
                acceptedAt, completedAt, provenance, null);
    }

    AiEngineResultResponse(UUID executionId, String status, String quality, InterpretationWire result,
                           String errorType, String errorMessage, String provider, String model,
                           Instant acceptedAt, Instant completedAt) {
        this(executionId, status, quality, result, errorType, errorMessage, provider, model,
                acceptedAt, completedAt, null, null);
    }
}

record AiProvenanceWire(
        String executionId,
        String provider,
        String model,
        String classification,
        boolean shadowMode,
        Instant invocationAt,
        Instant completionAt,
        String providerCorrelationId,
        boolean fallback,
        String failureReason,
        String contractVersion
) {
}

record InterpretationWire(
        String marketSummary,
        String primaryScenario,
        List<ArgumentWire> supportingArguments,
        List<ArgumentWire> contradictions,
        List<String> missingInformation,
        List<String> confirmationConditions,
        List<String> invalidationConditions,
        List<String> uncertainty,
        String suggestedDecision,
        RequestedAnalysisWire requestedAnalysis,
        List<AiHypothesisReconciliation> reconciliations,
        List<HypothesisProposalWire> hypothesisProposals
) {
    InterpretationWire {
        supportingArguments = supportingArguments == null ? List.of() : List.copyOf(supportingArguments);
        contradictions = contradictions == null ? List.of() : List.copyOf(contradictions);
        missingInformation = missingInformation == null ? List.of() : List.copyOf(missingInformation);
        confirmationConditions = confirmationConditions == null ? List.of() : List.copyOf(confirmationConditions);
        invalidationConditions = invalidationConditions == null ? List.of() : List.copyOf(invalidationConditions);
        uncertainty = uncertainty == null ? List.of() : List.copyOf(uncertainty);
        reconciliations = reconciliations == null ? List.of() : List.copyOf(reconciliations);
        hypothesisProposals = hypothesisProposals == null ? List.of() : List.copyOf(hypothesisProposals);
    }

    InterpretationWire(
            String marketSummary,
            String primaryScenario,
            List<ArgumentWire> supportingArguments,
            List<ArgumentWire> contradictions,
            List<String> missingInformation,
            List<String> confirmationConditions,
            List<String> invalidationConditions,
            List<String> uncertainty,
            String suggestedDecision,
            RequestedAnalysisWire requestedAnalysis) {
        this(marketSummary, primaryScenario, supportingArguments, contradictions,
                missingInformation, confirmationConditions, invalidationConditions,
                uncertainty, suggestedDecision, requestedAnalysis, List.of(), List.of());
    }

    InterpretationWire(
            String marketSummary,
            String primaryScenario,
            List<ArgumentWire> supportingArguments,
            List<ArgumentWire> contradictions,
            List<String> missingInformation,
            List<String> confirmationConditions,
            List<String> invalidationConditions,
            List<String> uncertainty,
            String suggestedDecision) {
        this(marketSummary, primaryScenario, supportingArguments, contradictions,
                missingInformation, confirmationConditions, invalidationConditions,
                uncertainty, suggestedDecision, null, List.of(), List.of());
    }
}

record HypothesisProposalWire(
        String hypothesisId,
        String observedBehavior,
        String proposedRelationship,
        String expectedOutcome,
        List<String> evaluationHorizon,
        List<String> applicabilityConditions,
        List<String> falsificationConditions,
        List<UUID> supportingEvidenceReferences,
        List<String> limitations
) { }

record ArgumentWire(String text, List<UUID> evidenceRefs) {
}

record RequestedAnalysisWire(
        String capabilityId,
        String capabilityVersion,
        UUID marketId,
        String reason,
        String expectedEvidence
) {
}
