package com.hope.trading.trading_core.agent.operation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hope.trading.trading_core.agent.application.AgentAuthorizationService;
import com.hope.trading.trading_core.agent.operation.infrastructure.AgentOperationAuditEventRepository;
import com.hope.trading.trading_core.agent.operation.model.AgentOperationRequestEntity;
import com.hope.trading.trading_core.agent.operation.model.AgentOperationStatus;
import com.hope.trading.trading_core.agent.operation.model.AgentOperationType;
import com.hope.trading.trading_core.agent.operation.repository.AgentOperationRequestRepository;
import com.hope.trading.trading_core.broker.service.BrokerSynchronizationService;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.security.AgentPrincipal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

class AgentOperationExecutionTest {
    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");

    private final AgentOperationRequestRepository requests = mock(AgentOperationRequestRepository.class);
    private final AgentOperationAuditEventRepository audit = mock(AgentOperationAuditEventRepository.class);
    private final AgentAuthorizationService authorization = mock(AgentAuthorizationService.class);
    private final BrokerAccountRepository accounts = mock(BrokerAccountRepository.class);
    private final BrokerSynchronizationService synchronization = mock(BrokerSynchronizationService.class);
    private final AgentOperationClaimService claims = mock(AgentOperationClaimService.class);
    private final AgentOperationService service = new AgentOperationService(requests, audit, authorization, accounts,
            synchronization, claims, Clock.fixed(NOW, ZoneOffset.UTC));

    private final UUID accountId = UUID.randomUUID();
    private final AgentPrincipal agent = new AgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), null, 0, null);
    private final AgentOperationRequestEntity request = AgentOperationRequestEntity.create(agent.agentId(),
            agent.ownerUserId(), AgentOperationType.ACCOUNT_SYNCHRONIZATION, accountId, NOW, NOW.plusSeconds(300), "c-1");

    @BeforeEach
    void anApprovedRequestThatTheAgentClaims() {
        when(requests.findByIdAndAgentId(request.id(), agent.agentId())).thenReturn(Optional.of(request));
        when(requests.findById(request.id())).thenReturn(Optional.of(request));
        when(accounts.findByIdAndOwnerId(accountId, agent.ownerUserId()))
                .thenReturn(Optional.of(mock(BrokerAccount.class)));
        when(authorization.authorize(eq(agent.agentId()), any(), any(), eq(accountId), any()))
                .thenReturn(new AgentAuthorizationService.Decision(true, null));
        when(claims.claim(request.id(), agent.agentId(), NOW)).thenAnswer(call -> {
            ReflectionTestUtils.setField(request, "status", AgentOperationStatus.EXECUTING);
            return true;
        });
    }

    @Test
    void anAuditOutageNeverLeavesTheRequestExecuting() {
        when(audit.save(any())).thenThrow(new DataAccessResourceFailureException("audit down"));

        service.execute(agent, request.id(), "c-1");

        assertThat(request.status()).isEqualTo(AgentOperationStatus.SUCCEEDED);
        verify(requests).save(request);
    }

    @Test
    void anUnclearBrokerFailureIsNeverReportedAsAFailedOperation() {
        when(synchronization.synchronize(agent.ownerUserId(), accountId))
                .thenThrow(new DataAccessResourceFailureException("no answer"));

        service.execute(agent, request.id(), "c-1");

        assertThat(request.status()).isEqualTo(AgentOperationStatus.OUTCOME_UNKNOWN);
        verify(requests).save(request);
    }
}
