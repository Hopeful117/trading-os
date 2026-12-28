package com.hope.trading.trading_core.agent.application;

import com.hope.trading.trading_core.agent.api.AgentGrantRequest;
import com.hope.trading.trading_core.agent.model.AgentPermission;
import com.hope.trading.trading_core.agent.model.AgentResourceType;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.market_data.apiClient.MarketDataClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Every permission must fit in the database: in the grant, and in the record of each check. */
@SpringBootTest
@ActiveProfiles("test")
class AgentPermissionPersistenceTest {
    @Autowired AgentGrantService grants;
    @Autowired AgentAuthorizationService authorization;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean BrokerAccountRepository brokerAccounts;
    @MockitoBean MarketDataClient markets;

    private final UUID ownerId = UUID.randomUUID();
    private final UUID agentId = UUID.randomUUID();
    private final UUID accountId = UUID.randomUUID();

    @BeforeEach
    void agent() {
        jdbc.update("insert into users(user_id, username, password, email, role) values (?, ?, ?, ?, 'TRADER')",
                ownerId, "permission-" + ownerId, "password", ownerId + "@example.com");
        jdbc.update("insert into agent_identity(id, owner_user_id, display_name, agent_type, status, "
                + "created_at, updated_at, version) values (?, ?, 'permission-agent', 'OPENCODE', 'ACTIVE', "
                + "current_timestamp, current_timestamp, 0)", agentId, ownerId);
        when(brokerAccounts.findByIdAndOwnerId(accountId, ownerId))
                .thenReturn(Optional.of(mock(BrokerAccount.class)));
    }

    @ParameterizedTest
    @EnumSource(AgentPermission.class)
    void refusesThenAllowsOnceGranted(AgentPermission permission) {
        assumeTrue(AgentGrantCompatibility.supports(permission, AgentResourceType.BROKER_ACCOUNT));

        assertThat(authorize(permission).denialReason()).isEqualTo("MISSING_OR_INEFFECTIVE_GRANT");
        grants.create(ownerId, agentId,
                new AgentGrantRequest(permission, AgentResourceType.BROKER_ACCOUNT, accountId, null), null);
        assertThat(authorize(permission).allowed()).isTrue();
    }

    private AgentAuthorizationService.Decision authorize(AgentPermission permission) {
        return authorization.authorize(agentId, permission, AgentResourceType.BROKER_ACCOUNT, accountId, "c");
    }
}
