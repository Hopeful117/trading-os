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
        BigDecimal byLoss = largest(limits.maximumLoss(), atSmallest.stopRisk().amount());
        BigDecimal byValue = largest(limits.maximumValue(), atSmallest.notional().amount());
        BigDecimal allowed = byLoss.min(byValue);
        if (wanted.compareTo(allowed) <= 0) return wanted;
        String rule = byValue.compareTo(byLoss) < 0 ? RiskRuleIds.MAX_EXPOSURE : RiskRuleIds.MAX_POSITION_RISK;
        throw refusal("RISK_AMOUNT_ABOVE_" + rule, allowed.compareTo(smallest) < 0
                ? "La limite « " + RiskLimitText.name(rule) + " » du compte n’autorise aucune quantité de ce marché "
                + "avec ce stop loss."
                : "La limite « " + RiskLimitText.name(rule) + " » du compte autorise au plus " + text(allowed)
                + " avec ce stop loss, soit un risque de " + risk(allowed) + ".");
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
