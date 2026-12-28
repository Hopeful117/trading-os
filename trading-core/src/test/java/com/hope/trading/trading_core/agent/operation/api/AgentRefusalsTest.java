package com.hope.trading.trading_core.agent.operation.api;

import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.execution.api.ExecutionExceptionHandler;
import com.hope.trading.trading_core.execution.domain.exception.ExecutionRefusal;
import com.hope.trading.trading_core.execution.domain.exception.InvalidExecutionStateException;
import com.hope.trading.trading_core.executionauthorization.ExecutionAuthorizationController;
import com.hope.trading.trading_core.executionauthorization.ExecutionAuthorizationService;
import com.hope.trading.trading_core.security.AgentPrincipal;
import com.hope.trading.trading_core.tradeplanning.approval.TradePlanApprovalController;
import com.hope.trading.trading_core.tradeplanning.approval.TradePlanApprovalService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** An agent receives the reason of a refusal and its next step (ADR-108), never an empty failure. */
class AgentRefusalsTest {
    private final TradePlanApprovalService approvals = mock(TradePlanApprovalService.class);
    private final ExecutionAuthorizationService executions = mock(ExecutionAuthorizationService.class);
    private final MockMvc api = MockMvcBuilders
            .standaloneSetup(new TradePlanApprovalController(approvals), new ExecutionAuthorizationController(executions))
            .setControllerAdvice(new AgentOperationExceptionHandler(), new ExecutionExceptionHandler())
            .build();
    private final TestingAuthenticationToken agent =
            new TestingAuthenticationToken(mock(AgentPrincipal.class), null);

    @Test
    void aRefusedApprovalRequestGivesItsReason() throws Exception {
        when(approvals.agentGet(any(), any(), any()))
                .thenThrow(new AgentOperationException(409, "CHALLENGE_EXPIRED"));

        api.perform(get("/api/v1/agent/trade-plan-approvals/{id}", UUID.randomUUID()).principal(agent))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHALLENGE_EXPIRED"))
                .andExpect(jsonPath("$.nextStep").value("ACT_FIRST"));
    }

    @Test
    void anOrderRefusedBeforeItIsSentGivesItsReason() throws Exception {
        when(executions.continueApproved(any(), any(), any(), any())).thenThrow(
                new InvalidExecutionStateException(ExecutionRefusal.MARKET_CLOSED, "closed"));

        api.perform(post("/api/v1/agent/execution-authorizations/{id}/continue", UUID.randomUUID())
                        .header("Idempotency-Key", "key").principal(agent))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_CLOSED"))
                .andExpect(jsonPath("$.nextStep").value("RETRY_LATER"));
    }

    @ParameterizedTest
    @CsvSource({"422,STOP_LOSS_ON_WRONG_SIDE,CORRECT_REQUEST", "422,RECENT_PRICE_UNAVAILABLE,RETRY_LATER",
            "422,ACCOUNT_LIMITS_UNAVAILABLE,ACT_FIRST", "503,ACCOUNT_LIMITS_UNAVAILABLE,RETRY_LATER",
            "403,OPERATION_NOT_AUTHORIZED,ACT_FIRST", "503,TRADE_PLAN_UNAVAILABLE,RETRY_LATER",
            "503,DECISION_OUTCOME_UNKNOWN,CHECK_OUTCOME", "409,EXECUTION_INTENT_NOT_FOUND,CHECK_OUTCOME"})
    void everyRefusalHasTheNextStepThatFitsIt(int status, String code, String nextStep) {
        assertThat(new AgentOperationException(status, code).nextStep()).hasToString(nextStep);
    }
}
