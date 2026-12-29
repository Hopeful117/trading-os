package com.hope.trading.trading_core.positionclose.application.service;

import com.hope.trading.trading_core.helper.TradeStatus;
import java.util.Set;
import com.hope.trading.trading_core.positionclose.domain.model.PositionCloseStatus;
import com.hope.trading.trading_core.positionclose.application.port.BrokerPositionClosePort;
import com.hope.trading.trading_core.positionclose.domain.model.ReconciliationCloseResult;
import com.hope.trading.trading_core.positionclose.domain.model.PositionCloseCommand;
import com.hope.trading.trading_core.positionclose.domain.repository.PositionCloseCommandRepositoryPort;
import com.hope.trading.trading_core.positionclose.domain.service.PositionCloseLifecycleService;
import com.hope.trading.trading_core.repository.AccountRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Closes a position held by the broker. The request is committed before the broker is called, so that it
 * survives a stop of this service. No transaction is open during a call to the broker.
 */
@Service
@Slf4j
public class PositionCloseService {
    private final PositionCloseCommandRepositoryPort repository;
    private final BrokerPositionClosePort brokerPort;
    private final AccountRepository accounts;
    private final TransactionOperations transactions;

    public PositionCloseService(PositionCloseCommandRepositoryPort repository, BrokerPositionClosePort brokerPort,
                                AccountRepository accounts, TransactionOperations transactions) {
        this.repository = repository;
        this.brokerPort = brokerPort;
        this.accounts = accounts;
        this.transactions = transactions;
    }

    public PositionCloseCommand close(UUID userId, UUID accountId, String brokerPositionReference, String idempotencyKey) {
        return close(userId, accountId, brokerPositionReference, null, idempotencyKey);
    }

    public PositionCloseCommand close(UUID userId, UUID accountId, String brokerPositionReference,
                                      java.math.BigDecimal closeQuantity, String idempotencyKey) {
        UUID brokerAccountId = requireOwnedBrokerAccount(userId, accountId);
        Optional<PositionCloseCommand> repeated = findRepeated(accountId, brokerPositionReference, closeQuantity,
                idempotencyKey);
        if (repeated.isPresent()) return repeated.get();

        BrokerPositionClosePort.ResolveTargetResponse target;
        try {
            target = brokerPort.resolveTarget(brokerAccountId, brokerPositionReference);
        } catch (RuntimeException exception) {
            log.warn("position_close_not_sent brokerAccountId={} failureType={}", brokerAccountId,
                    exception.getClass().getSimpleName());
            throw PositionCloseRefusedException.notSent(exception);
        }

        PositionCloseCommand submitted;
        try {
            submitted = transactions.execute(status -> recordSubmission(PositionCloseLifecycleService.create(
                    UUID.randomUUID(), accountId, target.brokerAccountId(), brokerPositionReference,
                    target.resolvedMutationScope(), closeQuantity, idempotencyKey, Instant.now())));
        } catch (DataIntegrityViolationException exception) {
            // Another request for this position was recorded at the same time.
            return findRepeated(accountId, brokerPositionReference, closeQuantity, idempotencyKey)
                    .orElseThrow(() -> new PositionCloseConflictException("Active close command already exists"));
        }
        PositionCloseCommand answered = send(submitted);
        return transactions.execute(status -> repository.save(answered));
    }

    public List<PositionCloseCommand> findUnfinished(UUID userId, UUID accountId) {
        requireOwnedBrokerAccount(userId, accountId);
        return repository.findActiveByAccountId(accountId);
    }

    public PositionCloseCommand reconcile(UUID userId, UUID commandId) {
        PositionCloseCommand command = repository.findById(commandId)
                .orElseThrow(PositionCloseRefusedException::commandNotFound);
        requireOwnedBrokerAccount(userId, command.accountId);
        if (!command.isReconcilable(Instant.now())) {
            throw new PositionCloseConflictException("Command is not in a reconcilable state: " + command.status);
        }

        PositionCloseCommand checked = check(command);
        return transactions.execute(status -> repository.save(checked));
    }

    /**
     * Ends the requests whose position the last synchronization proved closed: the broker no longer lists it,
     * and its deals close the whole position. It never contacts the broker.
     */
    public void endConfirmedCloses(UUID brokerAccountId, Set<String> openPositionReferences) {
        transactions.executeWithoutResult(status -> accounts.findByBrokerAccountId(brokerAccountId)
                .ifPresent(account -> repository.findActiveByAccountId(account.getAccountId()).stream()
                        .filter(command -> command.status == PositionCloseStatus.ACKNOWLEDGED
                                || command.status == PositionCloseStatus.UNKNOWN)
                        .filter(command -> !openPositionReferences.contains(command.brokerPositionReference))
                        .filter(command -> account.getTrades().stream()
                                .anyMatch(trade -> trade.getTradeStatus() == TradeStatus.CLOSED
                                        && command.brokerPositionReference.equals(trade.getBrokerPositionReference())))
                        .forEach(command -> repository.save(PositionCloseLifecycleService.reconcile(command,
                                ReconciliationCloseResult.EXPOSURE_CONFIRMED_ABSENT, Instant.now())))));
    }

    private PositionCloseCommand recordSubmission(PositionCloseCommand command) {
        if (!repository.findActiveForPosition(command.brokerAccountId, command.brokerPositionReference,
                command.resolvedMutationScope).isEmpty()) {
            throw new PositionCloseConflictException("Active close command already exists for this position");
        }
        return repository.save(PositionCloseLifecycleService.transitionToSubmitted(
                repository.save(command), Instant.now()));
    }

    private PositionCloseCommand send(PositionCloseCommand command) {
        try {
            var response = brokerPort.executeClose(command.brokerAccountId, command.resolvedMutationScope,
                    command.closeQuantity, command.idempotencyKey);
            return mapBrokerResult(command, response, Instant.now());
        } catch (RuntimeException exception) {
            return PositionCloseLifecycleService.transitionToUnknown(command,
                    exception.getClass().getSimpleName().replace("Exception", "").toUpperCase(), Instant.now());
        }
    }

    private PositionCloseCommand check(PositionCloseCommand command) {
        BrokerPositionClosePort.BrokerReconcileResponse response;
        try {
            response = brokerPort.reconcileClose(command.brokerAccountId, command.resolvedMutationScope,
                    command.idempotencyKey, command.attemptedAt);
        } catch (RuntimeException exception) {
            log.warn("position_close_check_failed commandId={} failureType={}", command.id,
                    exception.getClass().getSimpleName());
            return PositionCloseLifecycleService.reconcile(command,
                    ReconciliationCloseResult.RECONCILIATION_INCONCLUSIVE, Instant.now());
        }
        ReconciliationCloseResult result = mapReconciliationResult(response);
        if (result == ReconciliationCloseResult.COMMAND_CONFIRMED_NOT_EXECUTED && response.settled()) {
            return PositionCloseLifecycleService.endNotExecuted(command, Instant.now());
        }
        return PositionCloseLifecycleService.reconcile(command, result, response.remainingQuantity(), Instant.now());
    }

    /** The same request sent again. A key that belongs to another close is refused, without saying whose it is. */
    private Optional<PositionCloseCommand> findRepeated(UUID accountId, String brokerPositionReference,
                                                        java.math.BigDecimal closeQuantity, String idempotencyKey) {
        Optional<PositionCloseCommand> existing = repository.findByIdempotencyKey(idempotencyKey);
        existing.filter(command -> !command.accountId.equals(accountId)
                        || !command.brokerPositionReference.equals(brokerPositionReference)
                        || !sameQuantity(command.closeQuantity, closeQuantity))
                .ifPresent(command -> {
                    throw PositionCloseRefusedException.keyAlreadyUsed();
                });
        return existing;
    }

    private static boolean sameQuantity(java.math.BigDecimal first, java.math.BigDecimal second) {
        return first == null || second == null ? first == second : first.compareTo(second) == 0;
    }

    /** Broker Service knows the broker account, which has its own id. */
    private UUID requireOwnedBrokerAccount(UUID userId, UUID accountId) {
        return transactions.execute(status -> accounts.findById(accountId)
                .filter(account -> account.getUser() != null && userId.equals(account.getUser().getUserId()))
                .map(account -> account.getBrokerAccountId() == null ? accountId : account.getBrokerAccountId())
                .orElseThrow(PositionCloseRefusedException::notOwned));
    }

    private PositionCloseCommand mapBrokerResult(PositionCloseCommand command, BrokerPositionClosePort.BrokerCloseResponse response, Instant now) {
        return switch (response.outcome()) {
            case "ACKNOWLEDGED" -> PositionCloseLifecycleService.transitionToAcknowledged(command, response.externalOrderId(), now);
            case "REJECTED" -> PositionCloseLifecycleService.transitionToRejected(command, response.reasonCode(), now);
            case "UNKNOWN" -> PositionCloseLifecycleService.transitionToUnknown(command, response.reasonCode(), now);
            default -> PositionCloseLifecycleService.transitionToUnknown(command, "UNEXPECTED_OUTCOME", now);
        };
    }

    private ReconciliationCloseResult mapReconciliationResult(BrokerPositionClosePort.BrokerReconcileResponse response) {
        return switch (response.reconciliationResult() == null ? "" : response.reconciliationResult()) {
            case "EXPOSURE_CONFIRMED_ABSENT" -> ReconciliationCloseResult.EXPOSURE_CONFIRMED_ABSENT;
            case "EXPOSURE_CONFIRMED_PARTIAL" -> ReconciliationCloseResult.EXPOSURE_CONFIRMED_PARTIAL;
            case "COMMAND_CONFIRMED_NOT_EXECUTED" -> ReconciliationCloseResult.COMMAND_CONFIRMED_NOT_EXECUTED;
            default -> ReconciliationCloseResult.RECONCILIATION_INCONCLUSIVE;
        };
    }
}
