package com.hope.trading.trading_core.challenge.domain;

public enum ChallengeStatus {
    ACTIVE,
    PASSED,
    BREACHED,
    /** The follow-up stopped without a result: the period is over, or the trader stopped it. */
    ENDED
}
