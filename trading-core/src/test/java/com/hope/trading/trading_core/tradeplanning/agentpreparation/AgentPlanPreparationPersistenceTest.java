package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import com.hope.trading.trading_core.agent.model.AgentIdentity;
import com.hope.trading.trading_core.agent.model.AgentType;
import com.hope.trading.trading_core.agent.repository.AgentIdentityRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class AgentPlanPreparationPersistenceTest {
    @Autowired AgentPlanPreparationRepository preparations;
    @Autowired AgentPlanPreparationService service;
    @Autowired AgentIdentityRepository agents;
    @Autowired JdbcTemplate jdbc;

    @Test
    void namesTheAgentBeforeTheCreationIsConfirmedAndKeepsOneRowPerKey() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UUID ownerId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                ownerId, "preparation-user", "x", "preparation@test.local", "ROLE_USER");
        AgentIdentity agent = agents.save(AgentIdentity.register(ownerId, "Claude", AgentType.OPENCODE, now));
        preparations.saveAndFlush(preparation(agent.id(), ownerId, planId, now));

        assertThat(service.recordOf(ownerId, planId)).hasValueSatisfying(value -> {
            assertThat(value.agentName()).isEqualTo("Claude");
            assertThat(value.preparedAt()).isEqualTo(now);
            assertThat(value.referencePrice()).isEqualTo("1.0686");
        });
        assertThat(preparations.findFirstByOwnerUserIdAndTradePlanId(ownerId, planId)).hasValueSatisfying(value -> {
            assertThat(value.riskAmount()).isEqualByComparingTo("4");
            assertThat(value.quantity()).isEqualByComparingTo("1000");
        });
        assertThat(service.recordOf(UUID.randomUUID(), planId)).isEmpty();
        assertThatThrownBy(() -> preparations.saveAndFlush(preparation(agent.id(), ownerId, UUID.randomUUID(), now)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static AgentPlanPreparationEntity preparation(UUID agentId, UUID ownerId, UUID planId, Instant now) {
        return new AgentPlanPreparationEntity(UUID.randomUUID(), planId, agentId, UUID.randomUUID(), UUID.randomUUID(),
                ownerId, UUID.randomUUID(), UUID.randomUUID(), "key", "d".repeat(64), new BigDecimal("1.0686"),
                new BigDecimal("3.90"), new BigDecimal("4"), new BigDecimal("1000"), null, now);
    }
}
