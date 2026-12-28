package com.hope.trading.trading_core.tradeplanning.approval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.trading_core.agent.application.AgentAuthorizationService;
import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.security.AgentPrincipal;
import com.hope.trading.trading_core.tradeplanning.application.OpportunityTradePlanOrchestrationService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TradePlanApprovalRefusalTest {
    private final AgentAuthorizationService authorization = mock(AgentAuthorizationService.class);
    private final OpportunityTradePlanOrchestrationService plans = mock(OpportunityTradePlanOrchestrationService.class);
    private final TradePlanApprovalService service = new TradePlanApprovalService(
            mock(TradePlanApprovalChallengeRepository.class), authorization, plans, mock(RiskPersistence.class),
            mock(AccountRepository.class), new ObjectMapper(), Clock.systemUTC());

    @Test
    void aRefusedReadOfAPlanDoesNotSpeakOfAnApprovalRequest() {
        AgentAuthorizationService.Decision denied = mock(AgentAuthorizationService.Decision.class);
        when(authorization.authorize(any(), any(), any(), any(), any())).thenReturn(denied);
        AgentPrincipal agent = new AgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, "token");

        assertThatThrownBy(() -> service.agentPlan(agent, UUID.randomUUID(), UUID.randomUUID(), 1, "correlation"))
                .isInstanceOfSatisfying(AgentOperationException.class, refusal -> {
                    assertThat(refusal.getMessage()).isEqualTo("APPROVAL_NOT_AUTHORIZED");
                    assertThat(refusal.detail())
                            .contains("lire ce plan", "« Suivre l’approbation d’un plan »")
                            .doesNotContain("demander une approbation");
                });
        verifyNoInteractions(plans);
    }
}
