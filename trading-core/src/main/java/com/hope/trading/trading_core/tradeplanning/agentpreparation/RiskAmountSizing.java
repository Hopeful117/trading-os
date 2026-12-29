package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import com.hope.trading.risk.domain.RiskRuleIds;
import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.risk.application.CfdRiskProjectionService.Proposed;
import com.hope.trading.trading_core.risk.application.PositionLimitsService.PositionLimits;
import com.hope.trading.trading_core.risk.application.RiskLimitText;
import com.hope.trading.trading_core.shared.domain.model.InstrumentFinancialContract;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Turns the amount the trader accepts to lose into a quantity (ADR-106). The loss and the value of a CFD
 * position are proportional to its quantity, so both are measured once, on the smallest quantity.
 */
final class RiskAmountSizing {
    private final BigDecimal smallest;
    private final BigDecimal increment;
    private final Proposed atSmallest;
    private final String currency;

    RiskAmountSizing(InstrumentFinancialContract contract, Proposed atSmallest, String currency) {
        this.smallest = smallestQuantity(contract);
        this.increment = contract.quantityIncrement();
        this.atSmallest = atSmallest;
        this.currency = currency;
    }

    /** The smallest quantity the market accepts, which is also a whole number of increments. */
    static BigDecimal smallestQuantity(InstrumentFinancialContract contract) {
        return contract.minimumQuantity().divide(contract.quantityIncrement(), 0, RoundingMode.CEILING)
                .multiply(contract.quantityIncrement());
    }

    /** The largest quantity that loses at most this amount, or a refusal. The amount is never reduced. */
    BigDecimal quantityFor(BigDecimal amount, PositionLimits limits) {
        BigDecimal wanted = largest(amount, atSmallest.stopRisk().amount());
        if (wanted.compareTo(smallest) < 0) {
            throw refusal("RISK_AMOUNT_TOO_SMALL", "La plus petite quantité de ce marché, " + text(smallest)
                    + ", risque déjà " + risk(smallest) + ".");
        }
        Allowed allowed = allowedBy(limits);
        if (wanted.compareTo(allowed.quantity()) <= 0) return wanted;
        throw refusal("RISK_AMOUNT_ABOVE_" + allowed.rule(), allowed.quantity().compareTo(smallest) < 0
                ? noQuantity(allowed)
                : "La limite « " + RiskLimitText.name(allowed.rule()) + " » du compte autorise au plus "
                + text(allowed.quantity()) + " avec ce stop loss, soit un risque de " + risk(allowed.quantity()) + ".");
    }

    /** The largest quantity of one position, and the limit of the account that sets it. */
    record Allowed(BigDecimal quantity, String rule) {
    }

    /** The largest quantity the account allows, or a refusal when even the smallest one is too large. */
    Allowed largestAllowed(PositionLimits limits) {
        Allowed allowed = allowedBy(limits);
        if (allowed.quantity().compareTo(smallest) < 0) {
            throw refusal("ACCOUNT_LIMIT_ALLOWS_NO_QUANTITY", noQuantity(allowed));
        }
        return allowed;
    }

    private Allowed allowedBy(PositionLimits limits) {
        BigDecimal byLoss = largest(limits.maximumLoss(), atSmallest.stopRisk().amount());
        BigDecimal byValue = largest(limits.maximumValue(), atSmallest.notional().amount());
        return new Allowed(byLoss.min(byValue),
                byValue.compareTo(byLoss) < 0 ? RiskRuleIds.MAX_EXPOSURE : RiskRuleIds.MAX_POSITION_RISK);
    }

    private static String noQuantity(Allowed allowed) {
        return "La limite « " + RiskLimitText.name(allowed.rule())
                + " » du compte n’autorise aucune quantité de ce marché avec ce stop loss.";
    }

    private BigDecimal largest(BigDecimal maximum, BigDecimal valueAtSmallest) {
        return maximum.multiply(smallest).divide(valueAtSmallest.multiply(increment), 0, RoundingMode.DOWN)
                .multiply(increment);
    }

    /** Rounded up to the cent, like the planned risk of a plan. */
    private String risk(BigDecimal quantity) {
        return atSmallest.stopRisk().amount().multiply(quantity).divide(smallest, 2, RoundingMode.CEILING)
                .toPlainString() + " " + currency;
    }

    private static String text(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static AgentOperationException refusal(String code, String detail) {
        return new AgentOperationException(422, code, detail);
    }
}
