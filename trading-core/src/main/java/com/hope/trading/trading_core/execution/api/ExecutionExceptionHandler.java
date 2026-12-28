package com.hope.trading.trading_core.execution.api;

import com.hope.trading.trading_core.api.NextStep;
import com.hope.trading.trading_core.execution.domain.exception.*;
import com.hope.trading.trading_core.executionauthorization.ExecutionAuthorizationController;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes={ExecutionController.class, ExecutionAuthorizationController.class})
public class ExecutionExceptionHandler {
    @ExceptionHandler(ExecutionNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(RuntimeException e){
        return response(HttpStatus.NOT_FOUND,e.getMessage());
    }
    @ExceptionHandler(ExecutionRecoveryException.class)
    ResponseEntity<ProblemDetail> conflict(RuntimeException e){
        return response(HttpStatus.CONFLICT,e.getMessage());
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
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setTitle("Validation Error");
        problem.setProperty("code", e.code());
        return ResponseEntity.status(status).body(problem);
    }
    /** One French sentence and one next step per code (ADR-108). */
    private ResponseEntity<ProblemDetail> refused(ExecutionRefusal refusal){
        return switch (refusal) {
            case MARKET_CLOSED -> refused(refusal, NextStep.RETRY_LATER,
                    "Le marché est fermé. Aucun ordre n’a été envoyé par cette demande. "
                            + "Réessayez quand il sera ouvert.");
            case MARKET_STATE_UNKNOWN -> refused(refusal, NextStep.RETRY_LATER,
                    "Trading OS ne sait pas si le marché est ouvert : son état est absent ou trop ancien. "
                            + "Aucun ordre n’a été envoyé par cette demande. Réessayez dans quelques minutes.");
            case MARKET_AMBIGUOUS -> refused(refusal, NextStep.ACT_FIRST,
                    "Plusieurs marchés cTrader correspondent à cet instrument. "
                            + "Aucun ordre n’a été envoyé par cette demande.");
            case RISK_APPROVAL_REQUIRED -> refused(refusal, NextStep.ACT_FIRST,
                    "Le contrôle du risque fait juste avant l’envoi n’a pas validé cet ordre. "
                            + "Aucun ordre n’a été envoyé par cette demande.");
            case CHALLENGE_REFUSED -> refused(refusal, NextStep.ACT_FIRST,
                    "Le challenge de ce compte n’autorise pas cet ordre. "
                            + "Aucun ordre n’a été envoyé par cette demande.");
            case EXECUTION_EXPIRED -> refused(refusal, NextStep.ACT_FIRST,
                    "Le délai de cette exécution est dépassé. Aucun ordre n’a été envoyé par cette demande.");
            case EXECUTION_ALREADY_EXISTS -> refused(refusal, NextStep.CHECK_OUTCOME,
                    "Une exécution existe déjà pour ce plan. Aucun nouvel ordre n’a été envoyé. "
                            + "Vérifiez le résultat de la première.");
            case EXECUTION_FINISHED -> refused(refusal, NextStep.CHECK_OUTCOME,
                    "Cette exécution est déjà terminée. Aucun nouvel ordre n’a été envoyé. "
                            + "Vérifiez son résultat.");
            case EXECUTION_NOT_RETRYABLE -> refused(refusal, NextStep.CHECK_OUTCOME,
                    "Cette exécution ne peut pas être relancée dans son état actuel. "
                            + "Aucun nouvel ordre n’a été envoyé. Vérifiez son résultat.");
            case RECONCILIATION_REQUIRED -> refused(refusal, NextStep.CHECK_OUTCOME,
                    "Le résultat du premier envoi est inconnu. Aucun nouvel ordre n’a été envoyé. "
                            + "Vérifiez ce résultat avant de recommencer.");
        };
    }
    private ResponseEntity<ProblemDetail> refused(ExecutionRefusal refusal,NextStep nextStep,String detail){
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, detail);
        problem.setProperty("code", refusal.name());
        problem.setProperty("nextStep", nextStep.name());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }
    private ResponseEntity<ProblemDetail> response(HttpStatus status,String message){
        return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status,message));
    }
}
