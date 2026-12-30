package com.hope.trading.trading_core.challenge.application;

import com.hope.trading.trading_core.challenge.domain.ChallengeInstance;
import com.hope.trading.trading_core.challenge.domain.ChallengeStatus;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.AccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/** Ends the follow-up of a Challenge without a result. The Challenge stays in the history. */
@Service
public class EndChallengeService {
    private final AccountRepository accounts;
    private final ChallengeInstanceRepository instances;
    private final Clock clock;

    public EndChallengeService(AccountRepository accounts, ChallengeInstanceRepository instances, Clock clock) {
        this.accounts = accounts;
        this.instances = instances;
        this.clock = clock;
    }

    @Transactional
    public ChallengeInstance end(UUID ownerId, UUID accountId, String reason) {
        Account account = accounts.findById(accountId)
                .orElseThrow(() -> new ChallengeNotFoundException("Account does not exist"));
        if (account.getUser() == null || !ownerId.equals(account.getUser().getUserId())) {
            throw new ChallengeOwnershipException("Account is not owned by the caller");
        }
        ChallengeInstance challenge = instances.findByAccountIdAndStatus(accountId, ChallengeStatus.ACTIVE)
                .orElseThrow(() -> new ChallengeNotStartedException("Account has no active Challenge"));
        challenge.end(clock.instant(), reason);
        return instances.save(challenge);
    }

    /** @return whether the Challenge is ended because its evaluation period is over */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean endWhenPeriodIsOver(UUID challengeId) {
        ChallengeInstance challenge = instances.findById(challengeId).orElse(null);
        if (challenge == null || challenge.status() != ChallengeStatus.ACTIVE
                || !challenge.periodOver(clock.instant())) return false;
        challenge.end(clock.instant(), "La durée de l’évaluation est terminée.");
        instances.save(challenge);
        return true;
    }
}
