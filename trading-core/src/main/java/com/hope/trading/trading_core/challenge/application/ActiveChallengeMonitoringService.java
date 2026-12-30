package com.hope.trading.trading_core.challenge.application;

import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.challenge.domain.ChallengeStatus;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.AccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Triggers existing Challenge/Risk reevaluation. A PAPER Challenge is evaluated in each cycle, a LIVE one after each
 * synchronization of its account, from the facts already read: no cycle asks the broker for more.
 */
@Service
public class ActiveChallengeMonitoringService {
    private static final Logger log = LoggerFactory.getLogger(ActiveChallengeMonitoringService.class);

    private static final Duration READING_USABLE_FOR = Duration.ofMinutes(5);
    private static final Duration RETRY_AFTER = Duration.ofMinutes(1);

    private final ChallengeInstanceRepository challenges;
    private final AccountRepository accounts;
    private final BrokerAccountRepository brokerAccounts;
    private final ChallengeReevaluationService reevaluation;
    private final EndChallengeService endings;
    private final Map<UUID, Attempt> liveAttempts = new ConcurrentHashMap<>();
    private final ChallengeMonitoringProperties properties;
    private final Clock clock;

    public ActiveChallengeMonitoringService(ChallengeInstanceRepository challenges,
                                            AccountRepository accounts,
                                            BrokerAccountRepository brokerAccounts,
                                            ChallengeReevaluationService reevaluation,
                                            EndChallengeService endings,
                                            ChallengeMonitoringProperties properties,
                                            Clock clock) {
        this.challenges = challenges;
        this.accounts = accounts;
        this.brokerAccounts = brokerAccounts;
        this.reevaluation = reevaluation;
        this.endings = endings;
        this.properties = properties;
        this.clock = clock;
    }

    public MonitoringCycle monitor() {
        Instant startedAt = clock.instant();
        int discovered = 0;
        int evaluated = 0;
        int skipped = 0;
        int failed = 0;
        Instant afterStartedAt = null;
        UUID afterId = null;

        log.info("active_challenge_monitoring_cycle_started");
        while (true) {
            var page = PageRequest.of(0, properties.batchSize());
            var batch = afterStartedAt == null
                    ? challenges.findFirstPageByStatus(ChallengeStatus.ACTIVE, page)
                    : challenges.findNextPageByStatus(ChallengeStatus.ACTIVE, afterStartedAt, afterId, page);
            if (batch.isEmpty()) break;
            afterStartedAt = batch.getLast().startedAt();
            afterId = batch.getLast().id();

            for (var challenge : batch) {
                discovered++;
                try {
                    if (challenge.periodOver(clock.instant()) && endings.endWhenPeriodIsOver(challenge.id())) {
                        skipped++;
                        liveAttempts.remove(challenge.id());
                        log.info("active_challenge_ended challengeId={} reason=PERIOD_OVER", challenge.id());
                        continue;
                    }
                    Account account = accounts.findById(challenge.accountId()).orElse(null);
                    if (account == null || account.getBrokerAccountId() == null) {
                        skipped++;
                        log.warn("active_challenge_monitoring_skipped challengeId={} reason=ACCOUNT_UNAVAILABLE",
                                challenge.id());
                        continue;
                    }
                    var broker = brokerAccounts.findById(account.getBrokerAccountId()).orElse(null);
                    if (broker == null) {
                        skipped++;
                        log.info("active_challenge_monitoring_skipped challengeId={} reason=BROKER_ACCOUNT_UNAVAILABLE",
                                challenge.id());
                        continue;
                    }
                    boolean live = broker.executionMode() == ExecutionMode.LIVE;
                    if (live && !claimLiveEvaluation(challenge.id(), broker.lastSynchronizedAt())) {
                        skipped++;
                        log.debug("active_challenge_monitoring_skipped challengeId={} reason=NO_NEW_ACCOUNT_READING",
                                challenge.id());
                        continue;
                    }
                    ChallengeStatus status = reevaluation.reevaluate(challenge.id());
                    if (live) liveAttempts.computeIfPresent(challenge.id(), (id, attempt) -> attempt.succeeded());
                    if (status == null) {
                        skipped++;
                        log.info("active_challenge_monitoring_skipped challengeId={} reason=NO_LONGER_AVAILABLE",
                                challenge.id());
                        continue;
                    }
                    evaluated++;
                    log.info("active_challenge_evaluated challengeId={} status={}", challenge.id(), status);
                } catch (RuntimeException failure) {
                    failed++;
                    log.error("active_challenge_monitoring_failed challengeId={}", challenge.id(), failure);
                }
            }
        }

        MonitoringCycle result = new MonitoringCycle(discovered, evaluated, skipped, failed,
                startedAt, clock.instant());
        log.info("active_challenge_monitoring_cycle_completed discovered={} evaluated={} skipped={} failed={} durationMs={}",
                discovered, evaluated, skipped, failed, result.durationMillis());
        return result;
    }

    /** One evaluation per account reading, and a new try after a failure while that reading is still usable. */
    private boolean claimLiveEvaluation(UUID challengeId, Instant synchronizedAt) {
        Instant now = clock.instant();
        if (synchronizedAt == null || synchronizedAt.isBefore(now.minus(READING_USABLE_FOR))) return false;
        Attempt previous = liveAttempts.get(challengeId);
        if (previous != null && previous.synchronizedAt().equals(synchronizedAt)
                && (previous.done() || now.isBefore(previous.triedAt().plus(RETRY_AFTER)))) return false;
        liveAttempts.put(challengeId, new Attempt(synchronizedAt, now, false));
        return true;
    }

    private record Attempt(Instant synchronizedAt, Instant triedAt, boolean done) {
        Attempt succeeded() {
            return new Attempt(synchronizedAt, triedAt, true);
        }
    }

    public record MonitoringCycle(int discovered, int evaluated, int skipped, int failed,
                                  Instant startedAt, Instant completedAt) {
        public long durationMillis() {
            return completedAt.toEpochMilli() - startedAt.toEpochMilli();
        }
    }
}
