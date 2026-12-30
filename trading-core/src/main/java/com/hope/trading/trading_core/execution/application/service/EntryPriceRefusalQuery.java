package com.hope.trading.trading_core.execution.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.trading_core.execution.domain.aggregate.ExecutionIntent;
import com.hope.trading.trading_core.execution.domain.valueobject.ExecutionStatus;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels.Reason;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.shared.domain.model.EntryPriceLimit;
import java.util.Comparator;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Finds the price and the limit of an order refused beyond the entry price limit (ADR-116). */
@Service
public class EntryPriceRefusalQuery {
    private final RiskPersistence evaluations;
    private final ObjectMapper mapper;

    public EntryPriceRefusalQuery(RiskPersistence evaluations, ObjectMapper mapper) {
        this.evaluations = evaluations;
        this.mapper = mapper;
    }

    public Optional<Reason> of(ExecutionIntent intent) {
        if (intent.status() != ExecutionStatus.RISK_REVALIDATION_REJECTED) return Optional.empty();
        return evaluations.t1EvaluationsByIntentId(intent.id().value()).stream()
                .max(Comparator.comparing(RiskPersistence.T1StoredEvaluation::evaluatedAt))
                .flatMap(evaluation -> reason(evaluation.responsePayload()));
    }

    private Optional<Reason> reason(String response) {
        try {
            for (JsonNode reason : mapper.readTree(response).path("reasons")) {
                if (EntryPriceLimit.EXCEEDED.equals(reason.path("code").asText())) {
                    return Optional.of(mapper.treeToValue(reason, Reason.class));
                }
            }
            return Optional.empty();
        } catch (JsonProcessingException unreadable) {
            // The status already says that the order was refused and not sent.
            return Optional.empty();
        }
    }
}
