package com.hope.trading.trading_core.agent.operation.api;
import com.hope.trading.trading_core.api.Refusals;
import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.executionauthorization.ExecutionAuthorizationController;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationController;
import com.hope.trading.trading_core.tradeplanning.approval.TradePlanApprovalController;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionController;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestControllerAdvice(assignableTypes = {AgentOperationController.class, ExecutionAuthorizationController.class,
        ClientDecisionController.class, AgentPlanPreparationController.class, TradePlanApprovalController.class})
public class AgentOperationExceptionHandler {
    @ExceptionHandler(AgentOperationException.class)
    ResponseEntity<ProblemDetail> handle(AgentOperationException e) {
        return Refusals.problem(HttpStatus.valueOf(e.status()), e.getMessage(), e.detail());
    }
}
