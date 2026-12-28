package com.hope.trading.trading_core.execution.api;

import com.hope.trading.trading_core.api.Refusals;
import com.hope.trading.trading_core.execution.domain.exception.*;
import com.hope.trading.trading_core.executionauthorization.ExecutionAuthorizationController;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes={ExecutionController.class, ExecutionAuthorizationController.class})
public class ExecutionExceptionHandler {
    @ExceptionHandler(ExecutionNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(RuntimeException e){
        return Refusals.problem(HttpStatus.NOT_FOUND, "EXECUTION_NOT_FOUND");
    }
    @ExceptionHandler(ExecutionRecoveryException.class)
    ResponseEntity<ProblemDetail> conflict(RuntimeException e){
        return Refusals.problem(HttpStatus.CONFLICT, "EXECUTION_STATE_CONFLICT");
    }
    @ExceptionHandler(InvalidExecutionStateException.class)
    ResponseEntity<ProblemDetail> invalidState(InvalidExecutionStateException e){
        return e.refusal().map(this::refused).orElseGet(() -> conflict(e));
    }
    @ExceptionHandler(DuplicateExecutionException.class)
    ResponseEntity<ProblemDetail> duplicate(DuplicateExecutionException e){
        return refused(ExecutionRefusal.EXECUTION_ALREADY_EXISTS);
    }
    @ExceptionHandler(ExecutionExpiredException.class)
    ResponseEntity<ProblemDetail> expired(ExecutionExpiredException e){
        return refused(ExecutionRefusal.EXECUTION_EXPIRED);
    }
    @ExceptionHandler(ExecutionValidationException.class)
    ResponseEntity<ProblemDetail> validation(ExecutionValidationException e){
        HttpStatus status = switch (e.status()) {
            case 403 -> HttpStatus.FORBIDDEN;
            case 404 -> HttpStatus.NOT_FOUND;
            case 409 -> HttpStatus.CONFLICT;
            case 422 -> HttpStatus.UNPROCESSABLE_ENTITY;
            default -> HttpStatus.BAD_REQUEST;
        };
        ResponseEntity<ProblemDetail> response = Refusals.problem(status, e.code());
        response.getBody().setTitle("Validation Error");
        response.getBody().setProperty("message", e.getMessage());
        return response;
    }
    private ResponseEntity<ProblemDetail> refused(ExecutionRefusal refusal){
        return Refusals.problem(HttpStatus.CONFLICT, refusal.name());
    }
}
