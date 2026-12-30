package com.hope.trading.trading_core.challenge.application;

import java.time.LocalDate;
import java.util.UUID;

/** @param evaluationStartedOn day on which the provider started the evaluation, or null when it does not matter */
public record StartChallengeCommand(UUID ownerId, UUID accountId, UUID definitionId, String definitionVersion,
                                    LocalDate evaluationStartedOn) {
    public StartChallengeCommand(UUID ownerId, UUID accountId, UUID definitionId, String definitionVersion) {
        this(ownerId, accountId, definitionId, definitionVersion, null);
    }
}
