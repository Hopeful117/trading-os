package com.hope.trading.trading_core.challenge.application;

import com.hope.trading.trading_core.challenge.domain.ChallengeStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Read projection; changing progress is not persisted as a second source of truth. */
public record ChallengeProgress(
        UUID challengeId,
        UUID accountId,
        UUID definitionId,
        String definitionVersion,
        ChallengeStatus status,
        BigDecimal startingCapital,
        BigDecimal currentValue,
        BigDecimal targetValue,
        BigDecimal currentProfit,
        BigDecimal targetProgress,
        BigDecimal dailyReferenceBalance,
        BigDecimal dailyLossRemaining,
        BigDecimal totalDrawdownRemaining,
        RiskHeadroom dailyLossHeadroom,
        RiskHeadroom totalLossHeadroom,
        Instant evaluatedAt,
        Instant passedAt,
        Instant breachedAt,
        String terminalReason,
        UUID terminalRiskEvaluationId,
        ChallengeFollowUp followUp
) { }
