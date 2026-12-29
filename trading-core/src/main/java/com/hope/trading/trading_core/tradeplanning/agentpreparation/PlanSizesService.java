package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import com.hope.trading.trading_core.agent.application.AgentAuthorizationService;
import com.hope.trading.trading_core.agent.model.AgentPermission;
import com.hope.trading.trading_core.agent.model.AgentResourceType;
import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.PositionLimitsService.PositionLimits;
import com.hope.trading.trading_core.risk.application.RiskLimitText;
import com.hope.trading.trading_core.security.AgentPrincipal;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

/**
 * Compares possible stop losses before a plan exists (Story 0287). It stores nothing and chooses nothing. The
 * values come from the calculation of a prepared plan, and the official risk evaluation remains the only authority.
 */
@Service
public class PlanSizesService {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final AgentAuthorizationService authorization;
    private final BrokerAccountRepository brokerAccounts;
    private final AccountRepository accounts;
    private final PlanCalculator calculator;

    public PlanSizesService(AgentAuthorizationService authorization, BrokerAccountRepository brokerAccounts,
                            AccountRepository accounts, PlanCalculator calculator) {
        this.authorization = authorization;
        this.brokerAccounts = brokerAccounts;
        this.accounts = accounts;
        this.calculator = calculator;
    }

    public PlanSizes compare(AgentPrincipal agent, UUID brokerAccountId, PlanSizes.Query query,
                             String correlationId) {
        if (!authorization.authorize(agent.agentId(), AgentPermission.PLANS_CREATE, AgentResourceType.BROKER_ACCOUNT,
                brokerAccountId, correlationId).allowed()) {
            throw notAuthorized();
        }
        Account account = brokerAccounts.findByIdAndOwnerId(brokerAccountId, agent.ownerUserId())
                .flatMap(brokerAccount -> accounts.findByBrokerAccountId(brokerAccount.id()))
                .orElseThrow(PlanSizesService::notAuthorized);

        PlanCalculator.requireEntry(query.entryType(), query.entryPrice());
        PlanCalculator.Terms terms = calculator.terms(query.marketId());
        PositionLimits limits = calculator.limits(account.getAccountId(), agent.ownerUserId());
        PlanCalculator.Measure measure =
                calculator.measure(terms, query.direction(), query.entryPrice(), account.getBaseCurrency());
        measure.requirePrecision(measure.entryPrice());
        // The targets are the same for every stop, so a wrong one refuses the whole question.
        query.targets().forEach(target -> {
            measure.requireTargetSide(target);
            measure.requirePrecision(target);
        });
        BigDecimal smallest = RiskAmountSizing.smallestQuantity(terms.contract());
        return new PlanSizes(query.marketId(), terms.market().getSymbol(), query.direction(), query.entryType(),
                text(measure.entryPrice()), text(measure.marketPrice()), measure.marketPriceAt(),
                account.getBaseCurrency(), text(smallest), text(terms.contract().quantityIncrement()),
                money(limits.maximumLoss()), money(limits.maximumValue()), text(query.riskAmount()),
                query.stopLosses().stream().map(stop -> stop(measure, limits, smallest, stop, query)).toList(),
                List.of(PlanSizes.NotIncluded.values()));
    }

    private static PlanSizes.Stop stop(PlanCalculator.Measure measure, PositionLimits limits, BigDecimal smallest,
                                       BigDecimal stopLoss, PlanSizes.Query query) {
        try {
            measure.requireStopSide(stopLoss);
            measure.requirePrecision(stopLoss);
        } catch (AgentOperationException refusal) {
            return new PlanSizes.Stop(text(stopLoss), null, null, null, null, null, null, null, null, null,
                    List.of(), refusal(refusal));
        }
        RiskAmountSizing sizing = measure.sizing(stopLoss);
        RiskAmountSizing.Allowed largest = null;
        BigDecimal quantity = null;
        PlanSizes.Refusal refusal = null;
        try {
            largest = sizing.largestAllowed(limits);
            if (query.riskAmount() != null) quantity = sizing.quantityFor(query.riskAmount(), limits);
        } catch (AgentOperationException tooSmallOrTooLarge) {
            refusal = refusal(tooSmallOrTooLarge);
        }
        BigDecimal sized = quantity;
        BigDecimal distance = measure.entryPrice().subtract(stopLoss).abs();
        return new PlanSizes.Stop(text(stopLoss), text(distance),
                text(distance.multiply(HUNDRED).divide(measure.entryPrice(), MathContext.DECIMAL64)
                        .setScale(2, RoundingMode.HALF_UP)),
                text(measure.plannedRisk(smallest, stopLoss)),
                largest == null ? null : text(largest.quantity()),
                largest == null ? null : text(measure.plannedRisk(largest.quantity(), stopLoss)),
                largest == null ? null : RiskLimitText.name(largest.rule()),
                text(sized), sized == null ? null : text(measure.plannedRisk(sized, stopLoss)),
                sized == null ? null : text(measure.value(sized, stopLoss)),
                query.targets().stream().map(target -> new PlanSizes.Target(text(target),
                        sized == null ? null : text(measure.gain(sized, target)),
                        text(target.subtract(measure.entryPrice()).abs()
                                .divide(distance, 2, RoundingMode.HALF_UP)))).toList(),
                refusal);
    }

    private static PlanSizes.Refusal refusal(AgentOperationException refusal) {
        return new PlanSizes.Refusal(refusal.getMessage(), refusal.detail());
    }

    /** A limit is rounded down, so that the trader never reads more than the account allows. */
    private static String money(BigDecimal limit) {
        return text(limit.setScale(2, RoundingMode.DOWN));
    }

    private static String text(BigDecimal value) {
        if (value == null) return null;
        return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
    }

    private static AgentOperationException notAuthorized() {
        return new AgentOperationException(403, "PLAN_PREPARATION_NOT_AUTHORIZED");
    }
}
