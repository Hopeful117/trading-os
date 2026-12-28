package com.hope.trading.trading_core.tradeplanning.approval;

import com.hope.trading.trading_core.agent.model.AgentGrant;
import com.hope.trading.trading_core.agent.model.AgentIdentity;
import com.hope.trading.trading_core.agent.model.AgentPermission;
import com.hope.trading.trading_core.agent.model.AgentResourceType;
import com.hope.trading.trading_core.agent.model.AgentType;
import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.agent.repository.AgentGrantRepository;
import com.hope.trading.trading_core.agent.repository.AgentIdentityRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.security.AgentPrincipal;
import com.hope.trading.trading_core.tradeplanning.application.OpportunityTradePlanOrchestrationService;
import com.hope.trading.trading_core.tradeplanning.infrastructure.MarketIntelligenceTradePlanningClient.PlanTransport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The audit event of a decision stays in the database, and the grants of the broker account are the ones checked. */
@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext
class TradePlanApprovalAuthorizationIntegrationTest {
    @Autowired private TradePlanApprovalService approvals;
    @Autowired private AgentIdentityRepository agents;
    @Autowired private AgentGrantRepository grants;
    @Autowired private JdbcTemplate jdbc;

    @MockitoBean private OpportunityTradePlanOrchestrationService plans;
    @MockitoBean private RiskPersistence risk;
    @MockitoBean private AccountRepository accounts;
    @MockitoBean private BrokerAccountRepository brokerAccounts;

    private final UUID owner = UUID.randomUUID();
    private final UUID tradingAccountId = UUID.randomUUID();
    private final UUID brokerAccountId = UUID.randomUUID();
    private final UUID planId = UUID.randomUUID();
    private final UUID evaluationId = UUID.randomUUID();
    private AgentPrincipal agent;

    @BeforeEach
    void anAgentAndAPlan() {
        jdbc.update("insert into users(user_id, username, password, email, role) values (?, ?, 'x', ?, 'ROLE_USER')",
                owner, "approval-" + owner, owner + "@test.local");
        AgentIdentity identity = agents.save(AgentIdentity.register(owner, "Claude", AgentType.OPENCODE, Instant.now()));
        agent = new AgentPrincipal(identity.id(), owner, UUID.randomUUID(), 1, "token");

        User user = mock(User.class);
        when(user.getUserId()).thenReturn(owner);
        Account account = Account.builder().accountId(tradingAccountId).brokerAccountId(brokerAccountId).user(user).build();
        when(accounts.findById(tradingAccountId)).thenReturn(Optional.of(account));
        when(accounts.findByBrokerAccountId(brokerAccountId)).thenReturn(Optional.of(account));
        when(brokerAccounts.findByIdAndOwnerId(brokerAccountId, owner)).thenReturn(Optional.of(mock(BrokerAccount.class)));

        PlanTransport plan = mock(PlanTransport.class);
        when(plan.id()).thenReturn(planId);
        when(plan.version()).thenReturn(1L);
        when(plan.tradingAccountId()).thenReturn(tradingAccountId);
        when(plan.takeProfits()).thenReturn(List.of());
        when(plans.load(owner, planId, 1)).thenReturn(plan);
        RiskPersistence.StoredEvaluation evaluation = mock(RiskPersistence.StoredEvaluation.class, RETURNS_DEEP_STUBS);
        when(evaluation.id()).thenReturn(evaluationId);
        when(evaluation.tradePlanId()).thenReturn(planId);
        when(evaluation.tradePlanVersion()).thenReturn(1L);
        when(evaluation.accountId()).thenReturn(tradingAccountId);
        when(evaluation.evaluationMode()).thenReturn("PRE_TRADE");
        when(evaluation.status()).thenReturn("COMPLETED");
        when(evaluation.response().approved()).thenReturn(true);
        when(risk.evaluationById(evaluationId)).thenReturn(Optional.of(evaluation));
    }

    @Test
    void aRefusedReadLeavesItsAuditEvent() {
        assertThatThrownBy(() -> approvals.agentPlan(agent, brokerAccountId, planId, 1, "read-refused"))
                .isInstanceOf(AgentOperationException.class);

        assertThat(decisions("read-refused")).containsExactly("DENIED");
    }

    @Test
    void anAllowedReadLeavesItsAuditEvent() {
        grant(AgentPermission.TRADE_PLAN_APPROVAL_STATUS_READ);

        approvals.agentPlan(agent, brokerAccountId, planId, 1, "read-allowed");

        assertThat(decisions("read-allowed")).containsExactly("ALLOWED");
    }

    @Test
    void aRefusedApprovalRequestLeavesItsAuditEventAndNoRequest() {
        assertThatThrownBy(this::request).isInstanceOf(AgentOperationException.class).hasMessage("APPROVAL_NOT_AUTHORIZED");

        assertThat(decisions("request")).containsExactly("DENIED");
        assertThat(jdbc.queryForObject("select count(*) from trade_plan_approval_challenge where agent_id = ?",
                Integer.class, agent.agentId())).isZero();
    }

    @Test
    void theGrantsOfTheBrokerAccountAllowARequestAndTheReadOfItsStatus() {
        grant(AgentPermission.TRADE_PLAN_APPROVAL_REQUEST);
        grant(AgentPermission.TRADE_PLAN_APPROVAL_STATUS_READ);

        TradePlanApprovalDtos.Response requested = request();

        assertThat(requested.status()).isEqualTo(TradePlanApprovalStatus.PENDING);
        UUID challengeId = jdbc.queryForObject("select id from trade_plan_approval_challenge where agent_id = ?",
                UUID.class, agent.agentId());
        assertThat(approvals.agentGet(agent, challengeId, "status").status()).isEqualTo(TradePlanApprovalStatus.PENDING);
    }

    @Test
    void aPlanOfAnotherOwnerIsRefused() {
        grant(AgentPermission.TRADE_PLAN_APPROVAL_REQUEST);
        User other = mock(User.class);
        when(other.getUserId()).thenReturn(UUID.randomUUID());
        when(accounts.findById(tradingAccountId)).thenReturn(Optional.of(
                Account.builder().accountId(tradingAccountId).brokerAccountId(brokerAccountId).user(other).build()));

        assertThatThrownBy(this::request).hasMessage("APPROVAL_NOT_AUTHORIZED");
    }

    private TradePlanApprovalDtos.Response request() {
        return approvals.request(agent, new TradePlanApprovalDtos.Request(planId, 1, evaluationId), "key", "request");
    }

    private void grant(AgentPermission permission) {
        grants.saveAndFlush(AgentGrant.create(agent.agentId(), permission, AgentResourceType.BROKER_ACCOUNT,
                brokerAccountId, owner, Instant.now().minusSeconds(1), null));
    }

    private List<String> decisions(String correlationId) {
        return jdbc.queryForList("select decision from agent_authorization_audit_event where agent_id = ? and correlation_id = ?",
                String.class, agent.agentId(), correlationId);
    }
}
