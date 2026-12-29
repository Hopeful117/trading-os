package com.hope.trading.trading_core.agent.api;

import com.hope.trading.trading_core.agent.application.AgentAuthorizationService;
import com.hope.trading.trading_core.agent.model.AgentPermission;
import com.hope.trading.trading_core.agent.model.AgentResourceType;
import com.hope.trading.trading_core.challenge.application.ChallengeReadinessService;
import com.hope.trading.trading_core.broker.apiClient.BrokerAccountSnapshotV2Client;
import com.hope.trading.trading_core.risk.infrastructure.client.BrokerCapabilityQueryService;
import com.hope.trading.trading_core.broker.dto.BrokerAccountSnapshotV2Dto;
import com.hope.trading.trading_core.brokeraccount.api.BrokerAccountReadOnlyStatusResponse;
import com.hope.trading.trading_core.brokeraccount.api.BrokerAccountResponse;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountReadOnlyStatusService;
import com.hope.trading.trading_core.broker.service.BrokerSynchronizationService;
import com.hope.trading.trading_core.broker.service.LiveCfdReconciliationService;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.dashboard.integration.BrokerAccountFact;
import com.hope.trading.trading_core.dashboard.integration.BrokerDashboardMapper;
import com.hope.trading.trading_core.dashboard.model.OpenPositionDashboardView;
import com.hope.trading.trading_core.dashboard.service.CompletePositionSnapshot;
import com.hope.trading.trading_core.dashboard.service.PositionQueryService;
import com.hope.trading.trading_core.dto.AccountDto;
import com.hope.trading.trading_core.helper.AccountMapper;
import com.hope.trading.trading_core.ideaoverlap.IdeaOverlap;
import com.hope.trading.trading_core.ideaoverlap.IdeaOverlapService;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.positionfollowup.PositionFollowUp;
import com.hope.trading.trading_core.positionfollowup.PositionFollowUpService;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.security.AgentPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import feign.FeignException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agent/broker-accounts")
public class AgentBusinessController {
    private final BrokerAccountRepository brokerAccounts;
    private final AccountRepository accounts;
    private final AgentAuthorizationService authorization;
    private final BrokerAccountReadOnlyStatusService readOnlyStatus;
    private final PositionQueryService positions;
    private final BrokerAccountSnapshotV2Client broker;
    private final BrokerDashboardMapper brokerMapper;
    private final AccountMapper accountMapper;
    private final ChallengeReadinessService challengeReadiness;
    private final BrokerCapabilityQueryService brokerCapabilityQueryService;
    private final BrokerSynchronizationService synchronization;
    private final IdeaOverlapService ideaOverlaps;
    private final PositionFollowUpService followUps;

    @Autowired
    public AgentBusinessController(BrokerAccountRepository brokerAccounts, AccountRepository accounts,
                                   AgentAuthorizationService authorization,
                                   BrokerAccountReadOnlyStatusService readOnlyStatus,
                                   PositionQueryService positions,
                                   BrokerAccountSnapshotV2Client broker,
                                   BrokerDashboardMapper brokerMapper,
                                   AccountMapper accountMapper,
                                   ChallengeReadinessService challengeReadiness,
                                   BrokerCapabilityQueryService brokerCapabilityQueryService,
                                   BrokerSynchronizationService synchronization,
                                   IdeaOverlapService ideaOverlaps,
                                   PositionFollowUpService followUps) {
        this.brokerAccounts = brokerAccounts;
        this.accounts = accounts;
        this.authorization = authorization;
        this.readOnlyStatus = readOnlyStatus;
        this.positions = positions;
        this.broker = broker;
        this.brokerMapper = brokerMapper;
        this.accountMapper = accountMapper;
        this.challengeReadiness = challengeReadiness;
        this.brokerCapabilityQueryService = brokerCapabilityQueryService;
        this.synchronization = synchronization;
        this.ideaOverlaps = ideaOverlaps;
        this.followUps = followUps;
    }

    public AgentBusinessController(BrokerAccountRepository brokerAccounts, AccountRepository accounts,
                                   AgentAuthorizationService authorization,
                                   BrokerAccountReadOnlyStatusService readOnlyStatus,
                                   PositionQueryService positions,
                                   BrokerAccountSnapshotV2Client broker,
                                   BrokerDashboardMapper brokerMapper) {
        this(brokerAccounts, accounts, authorization, readOnlyStatus, positions, broker, brokerMapper,
                null, null, null, null, null, null);
    }

    @GetMapping
    public ResponseEntity<List<BrokerAccountResponse>> list(
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        AgentPrincipal agent = requireAgent(authentication);
        List<BrokerAccountResponse> result = brokerAccounts.findAllByOwnerIdOrderByCreatedAtDesc(agent.ownerUserId())
                .stream()
                .filter(account -> allowed(agent, AgentPermission.ACCOUNTS_READ, account.id(), correlationId))
                .map(this::map)
                .toList();
        return ResponseEntity.ok(result);
    }

    @GetMapping("/{brokerAccountId}")
    public ResponseEntity<BrokerAccountResponse> get(
            @PathVariable UUID brokerAccountId,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        AgentPrincipal agent = requireAgent(authentication);
        BrokerAccount account = ownedAccount(agent.ownerUserId(), brokerAccountId);
        requireGrant(agent, AgentPermission.ACCOUNTS_READ, brokerAccountId, correlationId);
        return ResponseEntity.ok(map(account));
    }

    @GetMapping("/{brokerAccountId}/trading-account")
    public ResponseEntity<AccountDto> tradingAccount(
            @PathVariable UUID brokerAccountId,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        AgentPrincipal agent = requireAgent(authentication);
        requireGrant(agent, AgentPermission.ACCOUNTS_READ, brokerAccountId, correlationId);
        Account account = ownedTradingAccount(agent.ownerUserId(), brokerAccountId);
        return ResponseEntity.ok(accountMapper.toDto(account));
    }

    @GetMapping("/{brokerAccountId}/challenge-readiness")
    public ResponseEntity<ChallengeReadinessService.ChallengeReadiness> challengeReadiness(
            @PathVariable UUID brokerAccountId,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        AgentPrincipal agent = requireAgent(authentication);
        requireGrant(agent, AgentPermission.ACCOUNTS_READ, brokerAccountId, correlationId);
        Account account = ownedTradingAccount(agent.ownerUserId(), brokerAccountId);
        return ResponseEntity.ok(challengeReadiness.resolve(agent.ownerUserId(), account.getAccountId()));
    }

    @PostMapping("/{brokerAccountId}/market-capabilities")
    public ResponseEntity<List<BrokerCapabilityQueryService.MarketCapability>> marketCapabilities(
            @PathVariable UUID brokerAccountId,
            @RequestBody AgentMarketCapabilityRequest request,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        AgentPrincipal agent = requireAgent(authentication);
        requireGrant(agent, AgentPermission.ACCOUNTS_READ, brokerAccountId, correlationId);
        Account account = ownedTradingAccount(agent.ownerUserId(), brokerAccountId);
        if (brokerCapabilityQueryService == null) {
            return ResponseEntity.internalServerError().build();
        }
        var user = account.getUser();
        return ResponseEntity.ok(brokerCapabilityQueryService.resolve(
                account.getAccountId(), user.getUsername(), request == null ? List.of() : request.instruments()));
    }

    @GetMapping("/{brokerAccountId}/read-only-status")
    public ResponseEntity<BrokerAccountReadOnlyStatusResponse> readOnlyStatus(
            @PathVariable UUID brokerAccountId,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        AgentPrincipal agent = requireAgent(authentication);
        ownedAccount(agent.ownerUserId(), brokerAccountId);
        requireGrant(agent, AgentPermission.ACCOUNTS_READ, brokerAccountId, correlationId);
        return ResponseEntity.ok(readOnlyStatus.status(agent.ownerUserId(), brokerAccountId));
    }

    @GetMapping("/{brokerAccountId}/reconciliation")
    public ResponseEntity<LiveCfdReconciliationService.Result> reconciliation(
            @PathVariable UUID brokerAccountId,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        AgentPrincipal agent = requireAgent(authentication);
        ownedAccount(agent.ownerUserId(), brokerAccountId);
        requireGrant(agent, AgentPermission.ACCOUNTS_READ, brokerAccountId, correlationId);
        if (synchronization == null) {
            return ResponseEntity.internalServerError().build();
        }
        return ResponseEntity.ok(synchronization.reconcileLiveCfd(agent.ownerUserId(), brokerAccountId));
    }

    @GetMapping("/{brokerAccountId}/positions")
    public ResponseEntity<List<OpenPositionDashboardView>> positions(
            @PathVariable UUID brokerAccountId,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok(openPositions(brokerAccountId, authentication, correlationId).positions());
    }

    /** Says what an idea adds to the open positions. It informs only: it refuses and stores nothing (Story 0282). */
    @GetMapping("/{brokerAccountId}/idea-overlap")
    public ResponseEntity<IdeaOverlap> ideaOverlap(
            @PathVariable UUID brokerAccountId,
            @RequestParam UUID marketId,
            @RequestParam IdeaOverlap.Direction direction,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        OpenPositions open = openPositions(brokerAccountId, authentication, correlationId);
        try {
            return ResponseEntity.ok(ideaOverlaps.check(marketId, direction, open.positions(), open.observedAt()));
        } catch (FeignException unavailable) {
            throw new AgentBusinessDataUnavailableException();
        }
    }

    /** Compares the open positions with their markets. It advises and changes nothing (Story 0283). */
    @GetMapping("/{brokerAccountId}/position-follow-up")
    public ResponseEntity<PositionFollowUp> positionFollowUp(
            @PathVariable UUID brokerAccountId,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        OpenPositions open = openPositions(brokerAccountId, authentication, correlationId);
        return ResponseEntity.ok(followUps.follow(open.positions(), open.observedAt()));
    }

    private record OpenPositions(List<OpenPositionDashboardView> positions, Instant observedAt) { }

    private OpenPositions openPositions(UUID brokerAccountId, Authentication authentication, String correlationId) {
        AgentPrincipal agent = requireAgent(authentication);
        requireGrant(agent, AgentPermission.POSITIONS_READ, brokerAccountId, correlationId);
        BrokerAccount brokerAccount = ownedAccount(agent.ownerUserId(), brokerAccountId);
        Account account = ownedTradingAccount(agent.ownerUserId(), brokerAccountId);

        Instant now = Instant.now();
        if (brokerAccount.executionMode() == ExecutionMode.PAPER) {
            return new OpenPositions(positions.findPaperPositions(account, now), now);
        }
        if (brokerAccount.executionMode() != ExecutionMode.LIVE) {
            throw new AgentBusinessDataUnavailableException();
        }

        try {
            BrokerAccountSnapshotV2Dto snapshot = snapshotForPositions(brokerAccountId);
            if (snapshot == null) {
                throw new AgentBusinessDataUnavailableException();
            }
            if (BrokerAccountService.CTRADER_PROVIDER.equals(brokerAccount.providerRegistrationReference())) {
                CompletePositionSnapshot.require(snapshot, brokerAccountId, Duration.ZERO);
                BigDecimal equity = snapshot.account() == null ? null : snapshot.account().equity();
                return new OpenPositions(positions.findCTraderPositions(account.getAccountId(),
                        brokerMapper.toPositionFacts(snapshot), equity, now, account.getBaseCurrency()),
                        snapshot.observedAt());
            }
            BrokerAccountFact facts = brokerMapper.toFact(snapshot,
                    brokerAccount.providerRegistrationReference().toString(), account.getBaseCurrency());
            BigDecimal balance = facts.balances().getOrDefault(account.getBaseCurrency(), BigDecimal.ZERO);
            return new OpenPositions(positions.findPositions(account.getAccountId(), facts.positions(), balance, now),
                    snapshot.observedAt());
        } catch (RuntimeException unavailable) {
            if (unavailable instanceof AgentBusinessDataUnavailableException) {
                throw unavailable;
            }
            throw new AgentBusinessDataUnavailableException();
        }
    }

    private BrokerAccountSnapshotV2Dto snapshotForPositions(UUID brokerAccountId) {
        try {
            return broker.getAccountSnapshot(brokerAccountId);
        } catch (FeignException.Conflict deferred) {
            if (!deferred.contentUTF8().contains("BROKER_SNAPSHOT_DEFERRED")) {
                throw deferred;
            }
            return broker.getLatestAccountSnapshot(brokerAccountId);
        }
    }

    private AgentPrincipal requireAgent(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AgentPrincipal agent)) {
            throw new AgentBusinessAuthorizationException();
        }
        return agent;
    }

    private void requireGrant(AgentPrincipal agent, AgentPermission permission, UUID resourceId,
                              String correlationId) {
        if (!allowed(agent, permission, resourceId, correlationId)) {
            throw new AgentBusinessAuthorizationException();
        }
    }

    private boolean allowed(AgentPrincipal agent, AgentPermission permission, UUID resourceId,
                            String correlationId) {
        return authorization.authorize(agent.agentId(), permission, AgentResourceType.BROKER_ACCOUNT,
                resourceId, correlationId).allowed();
    }

    private BrokerAccount ownedAccount(UUID ownerId, UUID brokerAccountId) {
        return brokerAccounts.findByIdAndOwnerId(brokerAccountId, ownerId)
                .orElseThrow(AgentBusinessAuthorizationException::new);
    }

    private Account ownedTradingAccount(UUID ownerId, UUID brokerAccountId) {
        return accounts.findByBrokerAccountId(brokerAccountId)
                .filter(value -> value.getUser() != null && ownerId.equals(value.getUser().getUserId()))
                .orElseThrow(AgentBusinessAuthorizationException::new);
    }

    public record AgentMarketCapabilityRequest(List<String> instruments) { }

    private BrokerAccountResponse map(BrokerAccount account) {
        return new BrokerAccountResponse(account.id(), account.providerRegistrationReference(),
                account.executionMode(), account.displayName(), account.externalAccountId(),
                account.connectionStatus(), account.lastValidatedAt(), account.lastSynchronizedAt(),
                account.createdAt(), account.updatedAt());
    }
}
