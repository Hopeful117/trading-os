package com.hope.trading.trading_core.broker.synchronization;

import com.hope.trading.trading_core.broker.service.BrokerSynchronizationService;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerConnectionStatus;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.execution.infrastructure.persistence.JpaBrokerOrderRepository;
import com.hope.trading.trading_core.positionclose.infrastructure.persistence.JpaPositionCloseCommandRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Keeps the facts of connected cTrader accounts recent without any user action. It only reads the
 * broker account: it never sends, changes or closes an order.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AutomaticAccountSynchronizationService {
    /** A synchronization completed just after an order or a close may have read the account just before it. */
    private static final Duration SNAPSHOT_DURATION_MARGIN = Duration.ofSeconds(30);

    private final BrokerAccountRepository brokerAccounts;
    private final AutomaticSynchronizationAttemptRepository attempts;
    private final JpaBrokerOrderRepository orders;
    private final JpaPositionCloseCommandRepository closes;
    private final BrokerSynchronizationService synchronization;
    private final AutomaticSynchronizationProperties properties;
    private final Clock clock;

    public void synchronizeDueAccounts() {
        if (!properties.enabled()) return;
        for (BrokerAccount account : brokerAccounts.findSynchronizedAccounts(
                BrokerAccountService.CTRADER_PROVIDER, ExecutionMode.LIVE, BrokerConnectionStatus.CONNECTED)) {
            if (isDue(account, attempts.findById(account.id()).orElse(null))) synchronize(account);
        }
    }

    /** What the owner sees for each of their cTrader accounts. */
    public List<AutomaticSynchronizationStatus> statuses(UUID ownerId) {
        return brokerAccounts.findAllByOwnerIdOrderByCreatedAtDesc(ownerId).stream()
                .filter(account -> BrokerAccountService.CTRADER_PROVIDER
                        .equals(account.providerRegistrationReference()))
                .filter(account -> account.executionMode() == ExecutionMode.LIVE)
                .filter(account -> account.connectionStatus() != BrokerConnectionStatus.REVOKED)
                .map(account -> status(account, attempts.findById(account.id()).orElse(null)))
                .toList();
    }

    private boolean isDue(BrokerAccount account, AutomaticSynchronizationAttempt attempt) {
        if (needsNewAuthorization(account, attempt)) return false;
        Instant now = clock.instant();
        Instant last = lastActivity(account, attempt);
        if (!now.isBefore(last.plus(properties.interval()))) return true;

        Acceptance accepted = lastAcceptance(account);
        if (accepted == null || isCovered(accepted.at(), account, attempt)) return false;
        return !now.isBefore(dueAfter(accepted, last));
    }

    private record Acceptance(AutomaticSynchronizationStatus.Cause cause, Instant at) { }

    private Acceptance lastAcceptance(BrokerAccount account) {
        return Stream.of(
                        orders.findLatestAcknowledgement(account.id())
                                .map(at -> new Acceptance(AutomaticSynchronizationStatus.Cause.ORDER, at)),
                        closes.findLatestAcceptance(account.id())
                                .map(at -> new Acceptance(AutomaticSynchronizationStatus.Cause.CLOSE, at)))
                .flatMap(Optional::stream).max(Comparator.comparing(Acceptance::at)).orElse(null);
    }

    private Instant dueAfter(Acceptance accepted, Instant last) {
        Instant filled = accepted.at().plus(properties.orderDelay());
        Instant allowed = last.plus(properties.minimumDelay());
        return filled.isAfter(allowed) ? filled : allowed;
    }

    /** What the account facts do not show yet, also when the reading after it failed. */
    private AutomaticSynchronizationStatus.PendingReading pendingReading(BrokerAccount account,
                                                                         AutomaticSynchronizationAttempt attempt,
                                                                         boolean active) {
        if (account.lastSynchronizedAt() == null) return null;
        Acceptance accepted = lastAcceptance(account);
        if (accepted == null || isShown(accepted.at(), account, attempt)) return null;
        Instant expectedAt = null;
        if (active) {
            Instant last = lastActivity(account, attempt);
            if (!isCovered(accepted.at(), account, attempt)) {
                expectedAt = dueAfter(accepted, last);
            } else if (attempt.lastOutcome() == AutomaticSynchronizationOutcome.STARTED
                    && clock.instant().isBefore(attempt.lastAttemptAt().plus(properties.minimumDelay()))) {
                expectedAt = attempt.lastAttemptAt();
            } else {
                expectedAt = last.plus(properties.interval());
            }
        }
        return new AutomaticSynchronizationStatus.PendingReading(accepted.cause(), accepted.at(), expectedAt);
    }

    private boolean isShown(Instant acceptedAt, BrokerAccount account, AutomaticSynchronizationAttempt attempt) {
        return isReadAfter(acceptedAt, account)
                || attempt != null && attempt.lastOutcome() == AutomaticSynchronizationOutcome.SUCCEEDED
                && !acceptedAt.isAfter(attempt.lastAttemptAt());
    }

    private boolean isReadAfter(Instant acceptedAt, BrokerAccount account) {
        return !acceptedAt.isAfter(account.lastSynchronizedAt().minus(SNAPSHOT_DURATION_MARGIN));
    }

    private boolean isCovered(Instant acceptedAt, BrokerAccount account, AutomaticSynchronizationAttempt attempt) {
        return attempt != null && !acceptedAt.isAfter(attempt.lastAttemptAt())
                || isReadAfter(acceptedAt, account);
    }

    private void synchronize(BrokerAccount account) {
        Instant startedAt = clock.instant();
        // Recorded first, so that a crash during the synchronization does not repeat it on restart.
        record(account, startedAt, AutomaticSynchronizationOutcome.STARTED);
        AutomaticSynchronizationOutcome outcome;
        try {
            synchronization.synchronizeAutomatically(account.ownerId(), account.id());
            outcome = AutomaticSynchronizationOutcome.SUCCEEDED;
        } catch (RuntimeException exception) {
            outcome = outcomeOf(exception);
            log.warn("automatic_synchronization_not_completed brokerAccountId={} outcome={} failureType={}",
                    account.id(), outcome, exception.getClass().getSimpleName());
        }
        record(account, startedAt, outcome);
    }

    private void record(BrokerAccount account, Instant startedAt, AutomaticSynchronizationOutcome outcome) {
        attempts.save(new AutomaticSynchronizationAttempt(account.id(), startedAt, outcome));
    }

    private AutomaticSynchronizationOutcome outcomeOf(RuntimeException exception) {
        return switch (BrokerRefusal.codeOf(exception)) {
            case BrokerRefusal.SNAPSHOT_DEFERRED -> AutomaticSynchronizationOutcome.DEFERRED;
            case BrokerRefusal.AUTOMATIC_LIMIT_REACHED -> AutomaticSynchronizationOutcome.DAILY_LIMIT_REACHED;
            case BrokerRefusal.AUTHORIZATION_REQUIRED -> AutomaticSynchronizationOutcome.AUTHORIZATION_REQUIRED;
            default -> AutomaticSynchronizationOutcome.FAILED;
        };
    }

    /** The pause ends when the account is connected again, or when a synchronization by the user succeeds. */
    private boolean needsNewAuthorization(BrokerAccount account, AutomaticSynchronizationAttempt attempt) {
        return attempt != null
                && attempt.lastOutcome() == AutomaticSynchronizationOutcome.AUTHORIZATION_REQUIRED
                && isLatest(attempt, account.lastValidatedAt())
                && isLatest(attempt, account.lastSynchronizedAt());
    }

    private boolean isLatest(AutomaticSynchronizationAttempt attempt, Instant other) {
        return other == null || !other.isAfter(attempt.lastAttemptAt());
    }

    private Instant lastActivity(BrokerAccount account, AutomaticSynchronizationAttempt attempt) {
        return attempt == null || attempt.lastAttemptAt().isBefore(account.lastSynchronizedAt())
                ? account.lastSynchronizedAt() : attempt.lastAttemptAt();
    }

    private AutomaticSynchronizationStatus status(BrokerAccount account, AutomaticSynchronizationAttempt attempt) {
        if (!properties.enabled()) return stopped(account, attempt, "DISABLED", null);
        if (account.connectionStatus() == BrokerConnectionStatus.TEMPORARILY_UNAVAILABLE) {
            return stopped(account, attempt, "PAUSED", "CONNECTION_UNAVAILABLE");
        }
        if (account.connectionStatus() != BrokerConnectionStatus.CONNECTED
                || account.lastSynchronizedAt() != null && needsNewAuthorization(account, attempt)) {
            return stopped(account, attempt, "PAUSED", "AUTHORIZATION_REQUIRED");
        }
        if (account.lastSynchronizedAt() == null) {
            return stopped(account, attempt, "PAUSED", "FIRST_SYNCHRONIZATION_REQUIRED");
        }
        Instant next = lastActivity(account, attempt).plus(properties.interval());
        boolean attemptIsLatest = attempt != null && isLatest(attempt, account.lastSynchronizedAt());
        if (attemptIsLatest && attempt.lastOutcome() == AutomaticSynchronizationOutcome.DAILY_LIMIT_REACHED) {
            return new AutomaticSynchronizationStatus(account.id(), "PAUSED", "DAILY_LIMIT_REACHED",
                    account.lastSynchronizedAt(), next, pendingReading(account, attempt, true));
        }
        boolean failed = attemptIsLatest
                && (attempt.lastOutcome() == AutomaticSynchronizationOutcome.FAILED
                || attempt.lastOutcome() == AutomaticSynchronizationOutcome.DEFERRED);
        return new AutomaticSynchronizationStatus(account.id(), "ACTIVE", failed ? "LAST_ATTEMPT_FAILED" : null,
                account.lastSynchronizedAt(), next, pendingReading(account, attempt, true));
    }

    private AutomaticSynchronizationStatus stopped(BrokerAccount account, AutomaticSynchronizationAttempt attempt,
                                                   String state, String reason) {
        return new AutomaticSynchronizationStatus(account.id(), state, reason, account.lastSynchronizedAt(), null,
                pendingReading(account, attempt, false));
    }
}
