package com.hope.trading.trading_core.challenge.application;

import com.hope.trading.trading_core.challenge.domain.ChallengeDefinition;
import com.hope.trading.trading_core.challenge.domain.ChallengeDefinitionKey;
import com.hope.trading.trading_core.challenge.domain.ChallengeInstance;
import com.hope.trading.trading_core.challenge.domain.ChallengeStatus;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class StartChallengeService {
    private final AccountRepository accounts;
    private final ChallengeDefinitionRepository definitions;
    private final ChallengeInstanceRepository instances;
    private final RiskPersistence riskPersistence;
    private final Clock clock;

    public StartChallengeService(AccountRepository accounts, ChallengeDefinitionRepository definitions,
                                 ChallengeInstanceRepository instances, RiskPersistence riskPersistence,
                                 Clock clock) {
        this.accounts = accounts;
        this.definitions = definitions;
        this.instances = instances;
        this.riskPersistence = riskPersistence;
        this.clock = clock;
    }

    @Transactional
    public ChallengeInstance start(StartChallengeCommand command) {
        Objects.requireNonNull(command, "command");
        Account account = accounts.findById(command.accountId())
                .orElseThrow(() -> new ChallengeNotFoundException("Account does not exist"));
        if (account.getUser() == null || !command.ownerId().equals(account.getUser().getUserId())) {
            throw new ChallengeOwnershipException("Account is not owned by the caller");
        }
        if (instances.existsByAccountIdAndStatus(account.getAccountId(), ChallengeStatus.ACTIVE)) {
            throw new ChallengeConflictException("CHALLENGE_ALREADY_ACTIVE",
                    "Account already has an ACTIVE Challenge");
        }

        ChallengeDefinition definition = definitions.findById(
                        new ChallengeDefinitionKey(command.definitionId(), command.definitionVersion()))
                .orElseThrow(() -> new ChallengeNotFoundException("Challenge definition does not exist"));
        if (definition.requiredSettlementModel() != null
                && definition.requiredSettlementModel() != account.getSettlementModel()) {
            throw new ChallengeValidationException("CHALLENGE_SETTLEMENT_MISMATCH",
                    "Account settlement model does not match Challenge requirement");
        }
        RiskPersistence.Profile required = riskPersistence.profile(definition.riskPolicyId(),
                        definition.riskPolicyVersion())
                .orElseThrow(() -> new ChallengeConfigurationException("Challenge Risk Policy does not exist"));
        if (riskPersistence.assignedProfile(account.getAccountId())
                .filter(assigned -> !ChallengePolicyStrictness.atLeastAsStrict(assigned, required)).isPresent()) {
            throw new ChallengeValidationException("CHALLENGE_POLICY_LESS_STRICT",
                    "Account Risk Policy is less strict than the Challenge");
        }
        if (definition.riskTimeZone() != null) {
            RiskPersistence.AccountConfiguration configuration = riskPersistence.configuration(account.getAccountId())
                    .orElseThrow(() -> new ChallengeConfigurationException("Challenge Risk-day configuration is missing"));
            if (!definition.riskTimeZone().equals(configuration.riskTimeZone())
                    || !definition.riskDayResetTime().equals(java.time.LocalTime.parse(configuration.riskDayResetTime()))) {
                throw new ChallengeValidationException("CHALLENGE_RISK_DAY_MISMATCH",
                        "Account Risk-day configuration does not match Challenge definition");
            }
        }

        BigDecimal accountStartingBalance = account.getStartingBalance();
        if (accountStartingBalance == null || accountStartingBalance.signum() <= 0) {
            throw new ChallengeValidationException("CHALLENGE_STARTING_BALANCE_INVALID",
                    "Account starting balance must be positive");
        }
        if (!definition.capitalCurrency().equalsIgnoreCase(account.getBaseCurrency())) {
            throw new ChallengeValidationException("CHALLENGE_CURRENCY_MISMATCH",
                    "Challenge capital currency does not match Account currency");
        }
        if (accountStartingBalance.compareTo(definition.startingCapital()) != 0) {
            throw new ChallengeValidationException("CHALLENGE_CAPITAL_MISMATCH",
                    "Account starting balance does not match Challenge capital");
        }

        Instant now = clock.instant();
        ChallengeInstance challenge = ChallengeInstance.start(UUID.randomUUID(), account.getAccountId(), definition,
                definition.startingCapital(), now, command.evaluationStartedOn());
        validateEvaluationPeriod(definition, challenge, now);
        return instances.save(challenge);
    }

    private void validateEvaluationPeriod(ChallengeDefinition definition, ChallengeInstance challenge, Instant now) {
        if (challenge.evaluationStartedOn() == null) {
            if (definition.evaluationStartRequired()) {
                throw new ChallengeValidationException("CHALLENGE_START_DATE_REQUIRED",
                        "The provider start date of the evaluation is required");
            }
            return;
        }
        if (challenge.evaluationStartedOn().isAfter(challenge.today(now))) {
            throw new ChallengeValidationException("CHALLENGE_START_DATE_INVALID",
                    "The provider start date of the evaluation is in the future");
        }
        if (challenge.periodOver(now)) {
            throw new ChallengeValidationException("CHALLENGE_PERIOD_OVER", "The evaluation period is over");
        }
    }
}
