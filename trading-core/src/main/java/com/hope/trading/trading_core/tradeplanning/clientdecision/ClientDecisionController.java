package com.hope.trading.trading_core.tradeplanning.clientdecision;

import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.security.AgentPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class ClientDecisionController {
    private final ClientDecisionService service;

    public ClientDecisionController(ClientDecisionService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/agent/trade-plans/{planId}/versions/{version}/decision-forms")
    public ResponseEntity<ClientDecisionDtos.Form> open(
            @PathVariable UUID planId, @PathVariable long version,
            @RequestBody ClientDecisionDtos.FormRequest request, Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok(service.open(agent(authentication), planId, version, request.brokerAccountId(),
                correlationId));
    }

    @PostMapping("/api/v1/agent/trade-plan-decision-forms/{formId}/decision")
    public ResponseEntity<ClientDecisionDtos.Result> decide(
            @PathVariable UUID formId, @RequestBody ClientDecisionDtos.DecisionRequest request,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok(service.decide(agent(authentication), formId, request.decision(), correlationId));
    }

    /** No content when the plan was not decided in an agent's client. */
    @GetMapping("/api/v1/trade-plans/{planId}/client-decision")
    public ResponseEntity<ClientDecisionDtos.DecisionRecord> recordOf(@PathVariable UUID planId,
                                                                     Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof UserDto user)) {
            throw new AgentOperationException(403, "HUMAN_AUTHENTICATION_REQUIRED");
        }
        return service.recordOf(user.getUserId(), planId).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    private static AgentPrincipal agent(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AgentPrincipal agent)) {
            throw new AgentOperationException(403, "AGENT_AUTHENTICATION_REQUIRED");
        }
        return agent;
    }
}
