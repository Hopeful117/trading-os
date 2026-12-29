package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import com.hope.trading.trading_core.api.Refusals;
import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.security.AgentPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;
import java.util.stream.Collectors;

@RestController
public class AgentPlanPreparationController {
    private final AgentPlanPreparationService service;
    private final PlanSizesService sizes;

    public AgentPlanPreparationController(AgentPlanPreparationService service, PlanSizesService sizes) {
        this.service = service;
        this.sizes = sizes;
    }

    @PostMapping("/api/v1/agent/trade-plans/manual")
    public ResponseEntity<AgentPlanPreparationDtos.Prepared> prepare(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AgentPlanPreparationDtos.Request request, Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok(service.prepare(agent(authentication), request, idempotencyKey, correlationId));
    }

    /** Compares possible stop losses before a plan exists. It creates and stores nothing (Story 0287). */
    @GetMapping("/api/v1/agent/broker-accounts/{brokerAccountId}/plan-sizes")
    public ResponseEntity<PlanSizes> sizes(
            @PathVariable UUID brokerAccountId, @Valid @ModelAttribute PlanSizes.Query query,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok(sizes.compare(agent(authentication), brokerAccountId, query, correlationId));
    }

    private static AgentPrincipal agent(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AgentPrincipal agent)) {
            throw new AgentOperationException(403, "AGENT_AUTHENTICATION_REQUIRED");
        }
        return agent;
    }

    /** No content when the plan was not prepared by an agent. */
    @GetMapping("/api/v1/trade-plans/{planId}/agent-preparation")
    public ResponseEntity<AgentPlanPreparationDtos.PreparationRecord> recordOf(@PathVariable UUID planId,
                                                                              Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof UserDto user)) {
            throw new AgentOperationException(403, "HUMAN_AUTHENTICATION_REQUIRED");
        }
        return service.recordOf(user.getUserId(), planId).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }
}

@RestControllerAdvice(assignableTypes = AgentPlanPreparationController.class)
class AgentPlanPreparationRequestHandler {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> invalid(MethodArgumentNotValidException failure) {
        String fields = failure.getFieldErrors().stream().map(FieldError::getField)
                .distinct().sorted().collect(Collectors.joining(", "));
        var response = Refusals.problem(HttpStatus.BAD_REQUEST, "INVALID_PLAN_REQUEST",
                "Une valeur du plan est absente ou n’est pas valide : " + fields + ".");
        response.getBody().setProperty("message", failure.getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .sorted().collect(Collectors.joining("; ")));
        return response;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException failure) {
        return Refusals.problem(HttpStatus.BAD_REQUEST, "INVALID_PLAN_REQUEST");
    }
}
