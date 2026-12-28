package com.hope.trading.trading_core.agent.api;

import com.hope.trading.trading_core.api.Refusals;
import com.hope.trading.trading_core.agent.application.AgentLifecycleException;
import com.hope.trading.trading_core.agent.application.AgentNotFoundException;
import com.hope.trading.trading_core.agent.application.AgentGrantException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {AgentController.class, ResearchScopeController.class})
public class AgentExceptionHandler {
    @ExceptionHandler(AgentNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(AgentNotFoundException exception) {
        return Refusals.problem(HttpStatus.NOT_FOUND, "AGENT_NOT_FOUND");
    }

    @ExceptionHandler(AgentLifecycleException.class)
    ResponseEntity<ProblemDetail> conflict(AgentLifecycleException exception) {
        return Refusals.problem(HttpStatus.CONFLICT, exception.code());
    }

    @ExceptionHandler(AgentAuthenticationException.class)
    ResponseEntity<ProblemDetail> unauthorized(AgentAuthenticationException exception) {
        return Refusals.problem(HttpStatus.UNAUTHORIZED, "HUMAN_AUTHENTICATION_REQUIRED");
    }

    @ExceptionHandler(AgentTokenAuthenticationException.class)
    ResponseEntity<ProblemDetail> tokenUnauthorized(AgentTokenAuthenticationException exception) {
        return Refusals.problem(HttpStatus.UNAUTHORIZED, "INVALID_AGENT_CREDENTIALS");
    }

    @ExceptionHandler(AgentGrantException.class)
    ResponseEntity<ProblemDetail> grantFailure(AgentGrantException exception) {
        return Refusals.problem(HttpStatus.valueOf(exception.status()), exception.code());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> grantConstraintFailure(DataIntegrityViolationException exception) {
        if (!isActiveGrantConstraint(exception)) {
            throw exception;
        }
        return Refusals.problem(HttpStatus.CONFLICT, "DUPLICATE_ACTIVE_GRANT");
    }

    private boolean isActiveGrantConstraint(DataIntegrityViolationException exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause.getMessage() != null && cause.getMessage().contains("uk_agent_grant_active_scope")) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
