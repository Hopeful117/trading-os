package com.hope.trading.trading_core.api;

import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/** Without it, the framework hides the reason of these refusals from the client. */
@RestControllerAdvice
public class ResponseStatusRefusalHandler {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> refused(ResponseStatusException exception) {
        String reason = exception.getReason();
        return Refusals.problem(exception.getStatusCode(), reason != null && Refusals.knows(reason)
                ? reason : "HTTP_" + exception.getStatusCode().value());
    }
}
