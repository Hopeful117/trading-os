package com.hope.trading.trading_core.agent.api;

import com.hope.trading.trading_core.api.Refusals;
import com.hope.trading.trading_core.ideaoverlap.IdeaMarketNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = AgentBusinessController.class)
public class AgentBusinessExceptionHandler {
    @ExceptionHandler(AgentBusinessAuthorizationException.class)
    ResponseEntity<ProblemDetail> authorizationDenied(AgentBusinessAuthorizationException exception,
                                                       HttpServletRequest request) {
        return response(HttpStatus.FORBIDDEN, "ACCOUNT_ACCESS_DENIED", request);
    }

    @ExceptionHandler(AgentBusinessDataUnavailableException.class)
    ResponseEntity<ProblemDetail> dataUnavailable(AgentBusinessDataUnavailableException exception,
                                                  HttpServletRequest request) {
        return response(HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE", request);
    }

    @ExceptionHandler(IdeaMarketNotFoundException.class)
    ResponseEntity<ProblemDetail> ideaMarketNotFound(IdeaMarketNotFoundException exception,
                                                     HttpServletRequest request) {
        return response(HttpStatus.NOT_FOUND, "MARKET_NOT_FOUND", request);
    }

    private ResponseEntity<ProblemDetail> response(HttpStatus status, String code, HttpServletRequest request) {
        ResponseEntity<ProblemDetail> response = Refusals.problem(status, code);
        String correlationId = request.getHeader("X-Correlation-ID");
        if (correlationId != null && !correlationId.isBlank()) {
            response.getBody().setProperty("correlationId", correlationId.strip());
        }
        return response;
    }
}
