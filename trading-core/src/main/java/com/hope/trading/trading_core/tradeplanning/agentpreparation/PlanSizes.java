package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.Direction;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.EntryType;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What each possible stop loss of an idea would mean on one account (Story 0287). Numbers are plain text, as
 * in a prepared plan, and money is in the currency of the account.
 *
 * @param entryPrice    the price the distances are measured from
 * @param marketPrice   the current price, which differs from the entry price of a limit order
 * @param maximumLoss   the largest loss at the stop loss that the account allows for one position
 * @param maximumValue  the largest value that the account allows for one position
 * @param notIncluded   what the gains, the risks and the limits above leave out
 */
public record PlanSizes(UUID marketId, String instrument, Direction direction, EntryType entryType,
                        String entryPrice, String marketPrice, Instant marketPriceAt, String currency,
                        String smallestQuantity, String quantityIncrement, String maximumLoss, String maximumValue,
                        String requestedRiskAmount, List<Stop> stops, List<NotIncluded> notIncluded) {

    public enum NotIncluded { COMMISSION, OVERNIGHT_FEES, SLIPPAGE, OPEN_POSITIONS, DAILY_LOSS, TOTAL_LOSS }

    /**
     * One stop loss. The values that could not be calculated are null, and {@code refusal} says why.
     *
     * @param limitedBy     the limit of the account that sets the largest quantity
     * @param quantity      only with an amount to risk, like {@code plannedRisk} and {@code positionValue}
     */
    public record Stop(String stopLoss, String distance, String distancePercent, String smallestQuantityRisk,
                       String largestQuantity, String largestQuantityRisk, String limitedBy, String quantity,
                       String plannedRisk, String positionValue, List<Target> targets, Refusal refusal) {
    }

    /** The gain needs a quantity, the ratio does not. */
    public record Target(String price, String gain, String riskReward) {
    }

    public record Refusal(String code, String detail) {
    }

    /** The question: the amount is the one the trader stated, or nothing (ADR-106). */
    public record Query(
            @NotNull UUID marketId,
            @NotNull Direction direction,
            @NotNull EntryType entryType,
            @Positive @Digits(integer = 12, fraction = 12) BigDecimal entryPrice,
            @NotEmpty @Size(max = 5)
            List<@NotNull @Positive @Digits(integer = 12, fraction = 12) BigDecimal> stopLosses,
            @Size(max = 5) List<@NotNull @Positive @Digits(integer = 12, fraction = 12) BigDecimal> targets,
            @Positive @Digits(integer = 12, fraction = 2) BigDecimal riskAmount) {
        public Query {
            targets = targets == null ? List.of() : targets;
        }
    }
}
