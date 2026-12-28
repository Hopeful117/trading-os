package com.hope.trading.trading_core.risk.application;

import com.hope.trading.risk.domain.RiskRuleIds;
import com.hope.trading.risk.policy.EffectiveRiskRuleSet;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.port.RiskFactRequirements;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Reads what one new position may lose and be worth on an account, for an early check (ADR-106).
 *
 * It uses the last synchronized facts and never asks the broker for new ones. The official risk
 * evaluation refreshes them, also counts the open positions, and remains the only authority.
 */
@Service
public class PositionLimitsService {
    private final AccountRepository accounts;
    private final BrokerAccountRepository brokerAccounts;
    private final RiskFactsProvider facts;
    private final RiskPersistence persistence;
    private final RiskProfileValidator profiles;
    private final Clock clock;
    private final Duration maxAge;

    public PositionLimitsService(AccountRepository accounts, BrokerAccountRepository brokerAccounts,
                                 RiskFactsProvider facts, RiskPersistence persistence, RiskProfileValidator profiles,
                                 Clock clock,
                                 @Value("${trading-core.risk.position-limits-facts-max-age:PT35M}") Duration maxAge) {
        this.accounts = accounts;
        this.brokerAccounts = brokerAccounts;
        this.facts = facts;
        this.persistence = persistence;
        this.profiles = profiles;
        this.clock = clock;
        this.maxAge = maxAge;
    }

    /** The largest loss at the stop and the largest value of one position, in the currency of the account. */
    public record PositionLimits(BigDecimal maximumLoss, BigDecimal maximumValue) {
    }

    @Transactional(readOnly = true)
    public PositionLimits of(UUID accountId, UUID ownerId) {
        try {
            return read(accountId, ownerId);
        } catch (RiskEvaluationException known) {
            throw known;
        } catch (RuntimeException dependency) {
            throw new RiskEvaluationException("ACCOUNT_LIMITS_UNAVAILABLE",
                    "The account facts or the risk limits cannot be read", 503);
        }
    }

    private PositionLimits read(UUID accountId, UUID ownerId) {
        Account account = accounts.findById(accountId).orElseThrow(PositionLimitsService::unavailable);
        BrokerAccount broker = brokerAccounts.findByIdAndOwnerId(account.getBrokerAccountId(), ownerId)
                .orElseThrow(PositionLimitsService::unavailable);
        RiskPersistence.AccountConfiguration configuration = persistence.configuration(accountId)
                .orElseThrow(PositionLimitsService::unavailable);
        EffectiveRiskRuleSet rules = profiles.validate(
                persistence.assignedProfile(accountId).orElseThrow(PositionLimitsService::unavailable), true);
        RiskFactRequirements requirements = RiskFactRequirements.from(rules);
        Instant now = clock.instant();
        RiskFactsProvider.Snapshot snapshot = facts.load(account, broker, broker.id(), now.minus(maxAge), now,
                requirements);
        String currency = account.getBaseCurrency();
        // No conversion here: an account valued in several currencies is refused, not estimated.
        if (snapshot.account() == null || currency == null
                || !currency.equalsIgnoreCase(configuration.reportingCurrency())
                || !currency.equalsIgnoreCase(snapshot.account().valuationAsset())
                || snapshot.assetBalances() == null
                || snapshot.assetBalances().entrySet().stream().anyMatch(entry -> entry.getValue() == null
                || (entry.getValue().signum() != 0 && !currency.equalsIgnoreCase(entry.getKey())))
                || !positive(snapshot.account().balance()) || !positive(snapshot.account().equity())
                || !RiskFactsProvider.equityAdmissible(snapshot.account(), requirements,
                broker.executionMode() == ExecutionMode.PAPER)) {
            throw unavailable();
        }
        if (snapshot.observedAt() == null || snapshot.observedAt().isBefore(now.minus(maxAge))) {
            throw new RiskEvaluationException("ACCOUNT_FACTS_TOO_OLD",
                    "The account must be synchronized before a quantity can be calculated", 422);
        }
        // The same bases as the official evaluation: the balance for the loss, the equity for the value.
        return new PositionLimits(
                snapshot.account().balance().multiply(maximumRatio(rules, RiskRuleIds.MAX_POSITION_RISK)),
                snapshot.account().equity().multiply(maximumRatio(rules, RiskRuleIds.MAX_EXPOSURE)));
    }

    private static BigDecimal maximumRatio(EffectiveRiskRuleSet rules, String ruleId) {
        return rules.rules().stream().filter(rule -> rule.ruleId().equals(ruleId)).findFirst()
                .orElseThrow(PositionLimitsService::unavailable).requiredParameter("maximumRatio");
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private static RiskEvaluationException unavailable() {
        return new RiskEvaluationException("ACCOUNT_LIMITS_UNAVAILABLE",
                "The balance, the equity or the risk limits of the account are not reliable", 422);
    }
}
