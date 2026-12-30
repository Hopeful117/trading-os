package com.hope.trading.trading_core.challenge.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Facts that let the trader compare the follow-up with the provider. An unknown fact is null, never zero. */
public record ChallengeFollowUp(
        String phaseKey,
        /* Equity under which each limit is breached. */
        BigDecimal dailyEquityFloor,
        BigDecimal totalEquityFloor,
        Integer tradingDays,
        Integer minimumTradingDays,
        LocalDate evaluationStartedOn,
        LocalDate endsOn,
        Long daysRemaining,
        Instant endedAt,
        /* The account is read from the broker, so the provider's own figures are the reference. */
        boolean brokerAccount,
        Instant accountReadAt,
        boolean accountReadingOld,
        /* Equity behind the margins when Trading OS had to estimate it, because a position is open. */
        BigDecimal estimatedEquity,
        /* The account was read again since, but the margins could not be calculated. */
        boolean marginsOutdated
) { }
