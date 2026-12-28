package com.hope.trading.trading_core.challenge.api;

import com.hope.trading.trading_core.api.Refusals;
import com.hope.trading.trading_core.challenge.application.ChallengeConfigurationException;
import com.hope.trading.trading_core.challenge.application.ChallengeConflictException;
import com.hope.trading.trading_core.challenge.application.ChallengeNotFoundException;
import com.hope.trading.trading_core.challenge.application.ChallengeNotStartedException;
import com.hope.trading.trading_core.challenge.application.ChallengeOwnershipException;
import com.hope.trading.trading_core.challenge.application.ChallengeValidationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {ChallengeLifecycleController.class, ChallengeProgressController.class})
public class ChallengeExceptionHandler {
    @ExceptionHandler({ChallengeNotFoundException.class, ChallengeOwnershipException.class})
    ResponseEntity<ProblemDetail> notFound(RuntimeException exception) {
        return Refusals.problem(HttpStatus.NOT_FOUND, "CHALLENGE_RESOURCE_NOT_FOUND");
    }

    @ExceptionHandler(ChallengeNotStartedException.class)
    ResponseEntity<ProblemDetail> notStarted(ChallengeNotStartedException exception) {
        return Refusals.problem(HttpStatus.NOT_FOUND, "CHALLENGE_NOT_STARTED");
    }

    @ExceptionHandler(ChallengeConflictException.class)
    ResponseEntity<ProblemDetail> conflict(ChallengeConflictException exception) {
        return Refusals.problem(HttpStatus.CONFLICT, exception.code());
    }

    @ExceptionHandler(ChallengeValidationException.class)
    ResponseEntity<ProblemDetail> validation(ChallengeValidationException exception) {
        return Refusals.problem(HttpStatus.BAD_REQUEST, exception.code());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> invalidRequest(Exception exception) {
        return Refusals.problem(HttpStatus.BAD_REQUEST, "CHALLENGE_REQUEST_INVALID");
    }

    @ExceptionHandler(ChallengeConfigurationException.class)
    ResponseEntity<ProblemDetail> configuration(ChallengeConfigurationException exception) {
        return Refusals.problem(HttpStatus.INTERNAL_SERVER_ERROR, "CHALLENGE_CONFIGURATION_UNAVAILABLE");
    }
}
