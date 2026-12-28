package com.hope.trading.trading_core.controller;

import com.hope.trading.trading_core.api.NextStep;
import com.hope.trading.trading_core.broker.apiClient.BrokerAccountSnapshotV2Client;
import com.hope.trading.trading_core.broker.apiClient.BrokerApiClient;
import com.hope.trading.trading_core.broker.dto.BrokerAccountSnapshotV2Dto;
import com.hope.trading.trading_core.broker.dto.SnapshotCollectionAvailability;
import com.hope.trading.trading_core.dashboard.integration.BrokerAccountFact;
import com.hope.trading.trading_core.dashboard.integration.BrokerDashboardMapper;
import com.hope.trading.trading_core.dashboard.model.OpenPositionDashboardView;
import com.hope.trading.trading_core.dashboard.model.PositionIntelligenceView;
import com.hope.trading.trading_core.dashboard.service.AccountNotLinkedException;
import com.hope.trading.trading_core.dashboard.service.EmptyPositionSnapshotTooOldException;
import com.hope.trading.trading_core.dashboard.service.PositionQueryService;
import com.hope.trading.trading_core.dashboard.service.PositionDataIntegrityException;
import com.hope.trading.trading_core.dashboard.service.PositionDataUnavailableException;
import com.hope.trading.trading_core.dashboard.service.PositionIntelligenceQueryService;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.exception.EntityNotFoundException;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.service.AccountService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
@RequiredArgsConstructor
@Slf4j
public class PositionController {
    private static final String POSITIONS_UNAVAILABLE = "Authoritative position data unavailable";
    /** An old empty snapshot does not prove that no position is open now. */
    private static final Duration EMPTY_SNAPSHOT_MAX_AGE = Duration.ofMinutes(5);
    private static final List<String> OMITTED_POSITION_REASONS = List.of(
            "SYMBOL_MAPPING_UNAVAILABLE", "POSITION_VOLUME_UNAVAILABLE", "POSITION_ENTRY_PRICE_UNAVAILABLE");

    private final AccountService accountService;
    private final BrokerApiClient brokerApiClient;
    private final BrokerDashboardMapper brokerMapper;
    private final PositionQueryService positionQueryService;
    private final PositionIntelligenceQueryService positionIntelligenceQueryService;
    private final BrokerAccountRepository brokerAccountRepository;
    private final BrokerAccountSnapshotV2Client brokerAccountSnapshots;
    @Value("${trading.automatic-synchronization.interval:PT30M}")
    private Duration synchronizationInterval = Duration.ofMinutes(30);

    @GetMapping("/{accountId}/positions")
    public ResponseEntity<List<OpenPositionDashboardView>> findPositions(
            @PathVariable UUID accountId,
            Authentication authentication
    ) {
        UserDto user = (UserDto) authentication.getPrincipal();
        Account account = accountService.getAccountById(accountId, user.getUsername());

        BrokerAccount linkedBrokerAccount = requireLinkedBrokerAccount(account);

        if (linkedBrokerAccount.executionMode() == ExecutionMode.PAPER) {
            return ResponseEntity.ok(positionQueryService.findPaperPositions(account, Instant.now()));
        }
        if (linkedBrokerAccount.executionMode() != ExecutionMode.LIVE) {
            throw new IllegalStateException("Execution mode is unavailable");
        }

        if (isCTrader(linkedBrokerAccount)) {
            BrokerAccountSnapshotV2Dto snapshot = latestCTraderSnapshot(linkedBrokerAccount);
            return ResponseEntity.ok(cTraderPositions(account, snapshot));
        }

        BrokerAccountFact broker;
        try {
            broker = brokerMapper.toFact(brokerApiClient.getAccount());
        } catch (RuntimeException exception) {
            log.warn("Position query broker data unavailable accountId={}", accountId);
            throw new PositionDataUnavailableException(POSITIONS_UNAVAILABLE, exception);
        }

        BigDecimal balance = broker.balances()
                .getOrDefault(account.getBaseCurrency(), BigDecimal.ZERO);

        List<OpenPositionDashboardView> positions = positionQueryService.findPositions(
                accountId, broker.positions(), balance, Instant.now()
        );

        return ResponseEntity.ok(positions);
    }

    @GetMapping("/{accountId}/positions/{positionId}/intelligence")
    public ResponseEntity<PositionIntelligenceView> findPositionIntelligence(
            @PathVariable UUID accountId,
            @PathVariable String positionId,
            Authentication authentication
    ) {
        UserDto user = (UserDto) authentication.getPrincipal();
        Account account = accountService.getAccountById(accountId, user.getUsername());
        BrokerAccount linkedBrokerAccount = requireLinkedBrokerAccount(account);

        List<OpenPositionDashboardView> positions;
        BigDecimal balance;
        BigDecimal equity;
        if (linkedBrokerAccount.executionMode() == ExecutionMode.PAPER) {
            balance = paperBalance(account);
            equity = account.getEquity();
            positions = positionQueryService.findPaperPositions(account, equity, Instant.now());
        } else if (linkedBrokerAccount.executionMode() == ExecutionMode.LIVE
                && isCTrader(linkedBrokerAccount)) {
            BrokerAccountSnapshotV2Dto snapshot = latestCTraderSnapshot(linkedBrokerAccount);
            balance = snapshot.balances() == null ? null : snapshot.balances().get(account.getBaseCurrency());
            equity = snapshot.account() == null ? null : snapshot.account().equity();
            positions = cTraderPositions(account, snapshot);
        } else if (linkedBrokerAccount.executionMode() == ExecutionMode.LIVE) {
            BrokerAccountFact broker;
            try {
                broker = brokerMapper.toFact(brokerApiClient.getAccount());
            } catch (RuntimeException exception) {
                throw new PositionDataUnavailableException(POSITIONS_UNAVAILABLE, exception);
            }
            balance = broker.balancesAvailable()
                    ? broker.balances().get(account.getBaseCurrency()) : null;
            equity = broker.brokerEquity();
            positions = positionQueryService.findPositions(accountId, broker.positions(), equity, Instant.now(),
                    account.getBaseCurrency());
        } else {
            throw new IllegalStateException("Execution mode is unavailable");
        }

        OpenPositionDashboardView position = positions.stream()
                .filter(candidate -> candidate.positionId().equals(positionId))
                .findFirst()
                .orElseThrow(() -> new EntityNotFoundException("Open position not found"));
        return ResponseEntity.ok(positionIntelligenceQueryService.query(user.getUserId(), account, position,
                balance, equity));
    }

    private boolean isCTrader(BrokerAccount brokerAccount) {
        return BrokerAccountService.CTRADER_PROVIDER.equals(brokerAccount.providerRegistrationReference());
    }

    /** Reads the stored snapshot only: it neither calls cTrader nor uses the synchronization slot. */
    private BrokerAccountSnapshotV2Dto latestCTraderSnapshot(BrokerAccount brokerAccount) {
        BrokerAccountSnapshotV2Dto snapshot;
        try {
            snapshot = brokerAccountSnapshots.getLatestAccountSnapshot(brokerAccount.id());
        } catch (RuntimeException exception) {
            log.warn("Stored cTrader snapshot unavailable brokerAccountId={}", brokerAccount.id());
            throw new PositionDataUnavailableException(POSITIONS_UNAVAILABLE, exception);
        }
        if (snapshot == null || !brokerAccount.id().equals(snapshot.brokerAccountId())
                || snapshot.observedAt() == null || snapshot.positions() == null
                || snapshot.positionAvailability() == SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT
                || snapshot.positionAvailability() == SnapshotCollectionAvailability.TRUNCATED
                || omitsPositions(snapshot)) {
            log.warn("Stored cTrader snapshot has no complete position list brokerAccountId={}", brokerAccount.id());
            throw new PositionDataUnavailableException(POSITIONS_UNAVAILABLE);
        }
        Instant tooOld = Instant.now().minus(EMPTY_SNAPSHOT_MAX_AGE);
        if (snapshot.positions().isEmpty() && snapshot.observedAt().isBefore(tooOld)) {
            throw new EmptyPositionSnapshotTooOldException(snapshot.observedAt(),
                    snapshot.observedAt().isBefore(tooOld.minus(synchronizationInterval)));
        }
        return snapshot;
    }

    /** Broker Service leaves out a position it cannot map and records why. */
    private boolean omitsPositions(BrokerAccountSnapshotV2Dto snapshot) {
        return snapshot.unavailabilityReasons() != null && snapshot.unavailabilityReasons().stream()
                .anyMatch(reason -> reason != null && OMITTED_POSITION_REASONS.stream().anyMatch(reason::startsWith));
    }

    private List<OpenPositionDashboardView> cTraderPositions(Account account, BrokerAccountSnapshotV2Dto snapshot) {
        BigDecimal equity = snapshot.account() == null ? null : snapshot.account().equity();
        return positionQueryService.findCTraderPositions(account.getAccountId(),
                        brokerMapper.toPositionFacts(snapshot), equity, Instant.now(), account.getBaseCurrency())
                .stream()
                .map(position -> withContractIssue(position, account))
                .toList();
    }

    private OpenPositionDashboardView withContractIssue(OpenPositionDashboardView position, Account account) {
        return account.getTrades().stream()
                .filter(trade -> trade.getContractIssue() != null
                        && position.positionId().equals(trade.getBrokerPositionReference()))
                .findFirst()
                .map(trade -> position.withContractIssue(trade.getContractIssue()))
                .orElse(position);
    }

    private BigDecimal paperBalance(Account account) {
        if (account.getRealizedBalance() != null) return account.getRealizedBalance();
        if (account.getBalances() == null) return null;
        return account.getBalances().stream()
                .filter(value -> value != null && value.getAsset() != null
                        && account.getBaseCurrency().equalsIgnoreCase(value.getAsset()))
                .map(value -> value.getAmount())
                .filter(value -> value != null)
                .findFirst()
                .orElse(null);
    }

    private BrokerAccount requireLinkedBrokerAccount(Account account) {
        if (account.getBrokerAccountId() == null) throw new AccountNotLinkedException();
        BrokerAccount linkedBrokerAccount =
                brokerAccountRepository.findById(account.getBrokerAccountId()).orElse(null);
        if (linkedBrokerAccount == null || linkedBrokerAccount.ownerId() == null
                || account.getUser() == null
                || !linkedBrokerAccount.ownerId().equals(account.getUser().getUserId())) {
            throw new PositionDataIntegrityException("Account to BrokerAccount relation is invalid");
        }
        return linkedBrokerAccount;
    }

    @ExceptionHandler(PositionDataIntegrityException.class)
    public ResponseEntity<String> handlePositionDataIntegrity(PositionDataIntegrityException exception) {
        log.error("Position data integrity failure: {}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body("Position data integrity failure");
    }

    @ExceptionHandler(AccountNotLinkedException.class)
    public ResponseEntity<ProblemDetail> handleAccountNotLinked(AccountNotLinkedException exception) {
        return refused(HttpStatus.CONFLICT, "ACCOUNT_NOT_LINKED", NextStep.ACT_FIRST,
                "Ce compte n’est relié à aucun compte broker. Trading OS ne peut pas lire ses positions, "
                        + "et attendre n’y changera rien.");
    }

    @ExceptionHandler(EmptyPositionSnapshotTooOldException.class)
    public ResponseEntity<ProblemDetail> handleEmptySnapshotTooOld(EmptyPositionSnapshotTooOldException exception) {
        var response = refused(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage(),
                exception.late() ? NextStep.ACT_FIRST : NextStep.RETRY_LATER, exception.late()
                        ? "La synchronisation automatique du compte est arrêtée ou en retard. "
                        + "Vérifiez le compte sur la page Comptes."
                        : "La prochaine synchronisation automatique mettra cette information à jour.");
        response.getBody().setProperty("observedAt", exception.observedAt().toString());
        response.getBody().setProperty("late", exception.late());
        return response;
    }

    private static ResponseEntity<ProblemDetail> refused(HttpStatus status, String code, NextStep nextStep,
                                                         String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        problem.setProperty("nextStep", nextStep.name());
        return ResponseEntity.status(status).body(problem);
    }

    @ExceptionHandler(PositionDataUnavailableException.class)
    public ResponseEntity<String> handlePositionDataUnavailable(PositionDataUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(exception.getMessage());
    }
}
