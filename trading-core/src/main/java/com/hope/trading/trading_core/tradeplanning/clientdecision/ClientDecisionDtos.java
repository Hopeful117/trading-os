package com.hope.trading.trading_core.tradeplanning.clientdecision;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.hope.trading.trading_core.api.NextStep;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionEntity.Decision;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ClientDecisionDtos {
    private ClientDecisionDtos() {
    }

    public record FormRequest(UUID brokerAccountId) {
    }

    /** Everything the form shows. Numbers are plain text, so that they are shown as they are compared.
     *  {@code preparedBy} is the agent that prepared the plan (ADR-105), or null. */
    public record Content(UUID tradePlanId, long tradePlanVersion, String accountName, String externalAccountId,
                          String executionMode, String instrument, String productType, String direction,
                          String entryType, String entryPrice, String quantity, String stopLoss,
                          List<String> takeProfits, String monetaryRisk, String riskReward, String currency,
                          Instant planExpiresAt, String origin, String thesis, String preparedBy,
                          // Absent from the digest when unused, so that a form opened before ADR-115 stays valid.
                          @JsonInclude(JsonInclude.Include.NON_NULL) String entryPriceLimit) {
    }

    public record Form(UUID formId, Instant answerBefore, Content content) {
    }

    public record DecisionRequest(Decision decision) {
    }

    public record Result(Decision decision, UUID tradePlanId, long tradePlanVersion, Risk risk) {
    }

    /** The failure fields are set when the plan is accepted but its risk could not be evaluated. */
    public record Risk(boolean evaluated, boolean approved, List<Reason> reasons, List<Reason> warnings,
                       String failure, String failureDetail, NextStep failureNextStep) {
    }

    /** {@code detail} is the sentence for the trader; {@code metrics} are the values of the evaluation. */
    public record Reason(String code, String message, String detail, Map<String, BigDecimal> metrics) {
    }

    /** What the web interface shows about a decision taken in an agent's client. */
    public record DecisionRecord(Decision decision, String agentName, Instant decidedAt) {
    }
}
