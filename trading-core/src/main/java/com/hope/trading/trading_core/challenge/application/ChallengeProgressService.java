package com.hope.trading.trading_core.challenge.application;

import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.challenge.domain.ChallengeDefinition;
import com.hope.trading.trading_core.challenge.domain.ChallengeDefinitionKey;
import com.hope.trading.trading_core.challenge.domain.ChallengeInstance;
import com.hope.trading.trading_core.challenge.domain.ChallengePhaseDefinition;
import com.hope.trading.trading_core.challenge.domain.ChallengeStatus;
import com.hope.trading.trading_core.challenge.domain.DailyLossBasis;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class ChallengeProgressService {
    private final AccountRepository accounts;
    private final ChallengeInstanceRepository instances;
    private final ChallengeDefinitionRepository definitions;
    /** The account is read automatically every 30 minutes. */
    private static final Duration ACCOUNT_READING_OLD_AFTER = Duration.ofMinutes(35);

    /** The margins follow a reading within seconds, and a failed calculation is tried again after a minute. */
    private static final Duration MARGINS_EXPECTED_WITHIN = Duration.ofMinutes(2);

    private final RiskPersistence riskPersistence;
    private final Clock clock;
    private final BrokerAccountRepository brokerAccounts;
    private final ExecutedTradingEvidenceReader evidenceReader;
    private final ChallengeProgressionValueResolver progressionValues = new ChallengeProgressionValueResolver();

    public ChallengeProgressService(AccountRepository accounts, ChallengeInstanceRepository instances,
                                    ChallengeDefinitionRepository definitions) {
        this(accounts, instances, definitions, null);
    }

    public ChallengeProgressService(AccountRepository accounts, ChallengeInstanceRepository instances,
                                    ChallengeDefinitionRepository definitions, RiskPersistence riskPersistence) {
        this(accounts, instances, definitions, riskPersistence, Clock.systemUTC());
    }

    public ChallengeProgressService(AccountRepository accounts, ChallengeInstanceRepository instances,
                                    ChallengeDefinitionRepository definitions, RiskPersistence riskPersistence,
                                    Clock clock) {
        this(accounts, instances, definitions, riskPersistence, clock, null, null);
    }

    @Autowired
    public ChallengeProgressService(AccountRepository accounts, ChallengeInstanceRepository instances,
                                    ChallengeDefinitionRepository definitions, RiskPersistence riskPersistence,
                                    Clock clock, BrokerAccountRepository brokerAccounts,
                                    ExecutedTradingEvidenceReader evidenceReader) {
        this.accounts = accounts;
        this.instances = instances;
        this.definitions = definitions;
        this.riskPersistence = riskPersistence;
        this.clock = clock;
        this.brokerAccounts = brokerAccounts;
        this.evidenceReader = evidenceReader;
    }

    @Transactional(readOnly = true, noRollbackFor = ChallengeNotStartedException.class)
    public ChallengeProgress get(UUID accountId, UUID ownerId) {
        Account account = accounts.findById(accountId)
                .orElseThrow(() -> new ChallengeNotFoundException("Account does not exist"));
        if (account.getUser() == null || !ownerId.equals(account.getUser().getUserId())) {
            throw new ChallengeOwnershipException("Account is not owned by the caller");
        }
        ChallengeInstance challenge = instances.findTopByAccountIdOrderByStartedAtDesc(accountId)
                .orElseThrow(() -> new ChallengeNotStartedException("Account has no Challenge"));
        ChallengeDefinition definition = definitions.findById(
                        new ChallengeDefinitionKey(challenge.definitionId(), challenge.definitionVersion()))
                .orElseThrow(() -> new ChallengeConfigurationException("Challenge definition does not exist"));
        ChallengePhaseDefinition phase = definition.effectivePhases().stream()
                .filter(candidate -> challenge.currentPhaseKey() == null
                        ? candidate.phaseOrder() == 1
                        : candidate.phaseKey().equals(challenge.currentPhaseKey()))
                .findFirst()
                .orElseThrow(() -> new ChallengeConfigurationException("Challenge current phase does not exist"));
        BigDecimal current = phase.profitTargetRatio() == null ? null
                : progressionValues.resolve(account, definition, phase.progressionValueSource()).orElse(null);
        BigDecimal target = phase.profitTargetRatio() == null ? null : definition.startingCapital()
                .add(definition.startingCapital().multiply(phase.profitTargetRatio()));
        BigDecimal profit = current == null ? null : current.subtract(challenge.startingCapital());
        BigDecimal progress = current == null || target == null ? null : target.compareTo(challenge.startingCapital()) == 0
                ? BigDecimal.ONE : profit.divide(target.subtract(challenge.startingCapital()), 12,
                java.math.RoundingMode.HALF_UP).max(BigDecimal.ZERO).min(BigDecimal.ONE);
        RiskPersistence.AccountMonitoringEvaluation evaluation = riskPersistence == null ? null
                : riskPersistence.latestAccountMonitoringEvaluation(accountId, challenge.id(),
                challenge.startedAt(), clock.instant().minus(Duration.ofHours(24)), clock.instant()).orElse(null);
        Instant now = clock.instant();
        // The limit of an earlier day says nothing about this one, until the account is read again.
        boolean earlierDay = evaluation != null && challenge.status() == ChallengeStatus.ACTIVE
                && challenge.dailyLossBasis() == DailyLossBasis.INITIAL_CAPITAL
                && challenge.today(evaluation.evaluatedAt()).isBefore(challenge.today(now));
        RiskHeadroom dailyHeadroom = earlierDay
                ? RiskHeadroom.unavailable("RISK_DAY_NOT_EVALUATED", evaluation.evaluatedAt())
                : headroom(challenge, evaluation, true);
        RiskHeadroom totalHeadroom = headroom(challenge, evaluation, false);
        BigDecimal dailyReferenceBalance = riskPersistence == null
                ? null : evaluation == null || earlierDay ? null : evaluation.dailyReferenceBalance();
        return new ChallengeProgress(challenge.id(), accountId, challenge.definitionId(), challenge.definitionVersion(),
                challenge.status(), challenge.startingCapital(),
                current, target, profit, progress, dailyReferenceBalance,
                dailyHeadroom.remaining(), totalHeadroom.remaining(),
                dailyHeadroom, totalHeadroom,
                switch (challenge.status()) {
                    case PASSED -> challenge.passedAt();
                    case BREACHED -> challenge.breachedAt();
                    case ACTIVE, ENDED -> evaluation == null ? null : evaluation.evaluatedAt();
                },
                challenge.passedAt(), challenge.breachedAt(), challenge.terminalReason(),
                challenge.terminalRiskEvaluationId(),
                followUp(account, challenge, phase, dailyReferenceBalance, dailyHeadroom, totalHeadroom, evaluation, now));
    }

    private ChallengeFollowUp followUp(Account account, ChallengeInstance challenge, ChallengePhaseDefinition phase,
                                       BigDecimal dailyReferenceBalance, RiskHeadroom daily, RiskHeadroom total,
                                       RiskPersistence.AccountMonitoringEvaluation evaluation, Instant now) {
        var broker = brokerAccounts == null || account.getBrokerAccountId() == null ? null
                : brokerAccounts.findById(account.getBrokerAccountId()).orElse(null);
        boolean live = broker != null && broker.executionMode() == ExecutionMode.LIVE;
        Instant readAt = live ? broker.lastSynchronizedAt() : null;
        boolean active = challenge.status() == ChallengeStatus.ACTIVE;
        Instant lastMoment = switch (challenge.status()) {
            case ACTIVE -> now;
            case PASSED -> challenge.passedAt();
            case BREACHED -> challenge.breachedAt();
            case ENDED -> challenge.endedAt();
        };
        var trading = evidenceReader == null ? null : evidenceReader.read(challenge, lastMoment);
        return new ChallengeFollowUp(phase.phaseKey(),
                dailyReferenceBalance == null || daily.limit() == null ? null
                        : dailyReferenceBalance.subtract(daily.limit()),
                total.limit() == null ? null : challenge.startingCapital().subtract(total.limit()),
                trading == null || !trading.complete() ? null : trading.qualifyingTradingDays().size(),
                phase.minimumTradingDays(), challenge.evaluationStartedOn(), challenge.endsOn(),
                active && challenge.endsOn() != null
                        ? Math.max(0, ChronoUnit.DAYS.between(challenge.today(now), challenge.endsOn())) : null,
                challenge.endedAt(), live, readAt,
                live && active && (readAt == null || readAt.isBefore(now.minus(ACCOUNT_READING_OLD_AFTER))),
                active && evaluation != null ? evaluation.estimatedEquity() : null,
                live && active && readAt != null && evaluation != null && evaluation.evaluatedAt().isBefore(readAt)
                        && readAt.isBefore(now.minus(MARGINS_EXPECTED_WITHIN)));
    }

    private RiskHeadroom headroom(ChallengeInstance challenge,
                                  RiskPersistence.AccountMonitoringEvaluation evaluation,
                                  boolean daily) {
        if (evaluation == null) return RiskHeadroom.unavailable("RISK_EVALUATION_UNAVAILABLE", null);
        if (!"COMPLETED".equals(evaluation.status()) || evaluation.result() == null
                || evaluation.result().evaluationStatus()
                != com.hope.trading.risk.domain.RiskTypes.EvaluationStatus.COMPLETED) {
            return RiskHeadroom.unavailable("RISK_EVALUATION_INCOMPLETE", evaluation.evaluatedAt());
        }
        if (!challenge.accountId().equals(evaluation.accountId())
                || !evaluation.id().equals(evaluation.result().trace().evaluationId())) {
            return RiskHeadroom.unavailable("RISK_EVALUATION_CONTEXT_MISMATCH", evaluation.evaluatedAt());
        }
        if (!challenge.activeRiskPolicyVersion().equals(
                evaluation.result().trace().policyVersions().get(challenge.activeRiskPolicyId().toString()))) {
            return RiskHeadroom.unavailable("RISK_POLICY_VERSION_MISMATCH", evaluation.evaluatedAt());
        }
        BigDecimal limit = daily ? evaluation.dailyLossLimit() : evaluation.totalDrawdownLimit();
        BigDecimal used = daily ? evaluation.dailyLossUsed() : evaluation.totalDrawdownUsed();
        BigDecimal remaining = daily ? evaluation.dailyLossRemaining() : evaluation.totalDrawdownRemaining();
        if (limit == null || used == null || remaining == null) {
            return RiskHeadroom.unavailable("RISK_HEADROOM_FACTS_INCOMPLETE", evaluation.evaluatedAt());
        }
        return new RiskHeadroom(RiskHeadroom.Status.AVAILABLE, limit, used, remaining,
                evaluation.evaluatedAt(), "");
    }
}
