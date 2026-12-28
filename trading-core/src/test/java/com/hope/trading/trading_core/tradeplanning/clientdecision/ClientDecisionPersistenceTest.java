package com.hope.trading.trading_core.tradeplanning.clientdecision;

import com.hope.trading.trading_core.agent.model.AgentIdentity;
import com.hope.trading.trading_core.agent.model.AgentType;
import com.hope.trading.trading_core.agent.repository.AgentIdentityRepository;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionEntity.Decision;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionEntity.Status;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class ClientDecisionPersistenceTest {
    @Autowired ClientDecisionRepository forms;
    @Autowired ClientDecisionService service;
    @Autowired AgentIdentityRepository agents;
    @Autowired JdbcTemplate jdbc;

    @Test
    void answersAFormOnceAndKeepsWhoSubmittedIt() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UUID ownerId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                ownerId, "decision-user", "x", "decision@test.local", "ROLE_USER");
        AgentIdentity agent = agents.save(AgentIdentity.register(ownerId, "Claude", AgentType.OPENCODE, now));
        ClientDecisionEntity open = forms.save(form(agent.id(), ownerId, planId, now, now.plusSeconds(240)));
        ClientDecisionEntity expired = forms.save(form(agent.id(), ownerId, planId, now, now.minusSeconds(1)));

        assertThat(service.recordOf(ownerId, planId)).isEmpty();
        assertThat(forms.claim(open.id(), Decision.ACCEPT, now)).isEqualTo(1);
        assertThat(forms.claim(open.id(), Decision.REJECT, now)).isZero();
        assertThat(forms.claim(expired.id(), Decision.ACCEPT, now)).isZero();

        ClientDecisionEntity claimed = forms.findById(open.id()).orElseThrow();
        assertThat(claimed.status()).isEqualTo(Status.RECORDING);
        assertThat(claimed.decision()).isEqualTo(Decision.ACCEPT);
        claimed.recorded(2, now);
        forms.save(claimed);

        assertThat(service.recordOf(ownerId, planId)).hasValueSatisfying(value -> {
            assertThat(value.agentName()).isEqualTo("Claude");
            assertThat(value.decision()).isEqualTo(Decision.ACCEPT);
            assertThat(value.decidedAt()).isEqualTo(now);
        });
        assertThat(service.recordOf(UUID.randomUUID(), planId)).isEmpty();
    }

    private static ClientDecisionEntity form(UUID agentId, UUID ownerId, UUID planId, Instant now, Instant expiresAt) {
        return new ClientDecisionEntity(agentId, UUID.randomUUID(), UUID.randomUUID(), ownerId, UUID.randomUUID(),
                UUID.randomUUID(), planId, 1, "d".repeat(64), now, expiresAt);
    }
}
