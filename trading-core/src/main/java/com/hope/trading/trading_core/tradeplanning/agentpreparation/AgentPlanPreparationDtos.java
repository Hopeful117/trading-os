package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AgentPlanPreparationDtos {
    private AgentPlanPreparationDtos() {
    }

    public enum Direction { LONG, SHORT }

    public enum EntryType { MARKET, LIMIT }

    /**
     * What the agent proposes. It cannot give the current price or the planned risk (ADR-105). It gives
     * either a quantity or the amount the trader accepts to lose, never both (ADR-106).
     */
    public record Request(
            @NotNull UUID brokerAccountId,
            @NotNull UUID marketId,
            @NotNull Direction direction,
            @NotNull EntryType entryType,
            @Positive @Digits(integer = 12, fraction = 12) BigDecimal entryPrice,
            @Positive @Digits(integer = 12, fraction = 12) BigDecimal quantity,
            @NotNull @Positive @Digits(integer = 12, fraction = 12) BigDecimal stopLoss,
            @NotBlank @Size(max = 500) String stopRationale,
            @NotEmpty @Size(max = 5) List<@NotNull @Valid Target> takeProfits,
            @NotBlank @Size(max = 2000) String thesis,
            @NotEmpty @Size(max = 10) List<@NotBlank @Size(max = 300) String> confirmationConditions,
            @NotEmpty @Size(max = 10) List<@NotBlank @Size(max = 300) String> invalidationConditions,
            @Size(max = 10) List<@NotBlank @Size(max = 300) String> managementRules,
            // Absent from the digest when unused, so that a request stored before ADR-106 can be repeated.
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Positive @Digits(integer = 12, fraction = 2) BigDecimal riskAmount,
            // Last price the trader accepts for an entry at market (ADR-116). Absent from the digest when unused.
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Positive @Digits(integer = 12, fraction = 12) BigDecimal entryPriceLimit,
            // The kept idea behind the plan (ADR-119). Absent from the digest when unused.
            @JsonInclude(JsonInclude.Include.NON_NULL) UUID ideaId) {
        public Request {
            entryPrice = strip(entryPrice);
            quantity = strip(quantity);
            stopLoss = strip(stopLoss);
            riskAmount = strip(riskAmount);
            entryPriceLimit = strip(entryPriceLimit);
        }
    }

    public record Target(
            @NotNull @Positive @Digits(integer = 12, fraction = 12) BigDecimal price,
            @NotNull @Positive @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal allocationPercent) {
        public Target {
            price = strip(price);
            allocationPercent = strip(allocationPercent);
        }
    }

    /** 1000 and 1000.0 are the same request. */
    private static BigDecimal strip(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros();
    }

    /** The values stored for the plan. Numbers are plain text, as in the decision form. */
    public record Prepared(UUID tradePlanId, long tradePlanVersion, String instrument, String productType,
                           String direction, String entryType, String entryPrice, String referencePrice,
                           String quantity, String stopLoss, List<String> takeProfits, String monetaryRisk,
                           String riskReward, String currency, Instant planExpiresAt,
                           String requestedRiskAmount, String entryPriceLimit) {
    }

    /** What the web interface and the decision form show about a plan prepared by an agent. */
    public record PreparationRecord(String agentName, Instant preparedAt, String referencePrice) {
    }
}
