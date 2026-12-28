package com.hope.trading.broker_service.connection.api;

import com.hope.trading.broker_service.api.Refusals;
import com.hope.trading.broker_service.connection.application.BrokerAccountOwnershipException;
import com.hope.trading.broker_service.connection.application.BrokerConnectionNotFoundException;
import com.hope.trading.broker_service.connection.application.BrokerConnectionRevokedException;
import com.hope.trading.broker_service.connection.application.CredentialRateLimitExceededException;
import com.hope.trading.broker_service.secret.application.ConcurrentCredentialRotationException;
import com.hope.trading.broker_service.secret.application.SecretDecryptionException;
import com.hope.trading.broker_service.secret.application.SecretEncryptionException;
import com.hope.trading.broker_service.secret.application.SecretRevokedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = BrokerCredentialController.class)
public class BrokerCredentialExceptionHandler {
    @ExceptionHandler({BrokerConnectionNotFoundException.class, BrokerAccountOwnershipException.class})
    ResponseEntity<ProblemDetail> notFound(RuntimeException exception) {
        return refused(HttpStatus.NOT_FOUND, "BROKER_ACCOUNT_NOT_FOUND");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> invalidPayload(MethodArgumentNotValidException exception) {
        return refused(HttpStatus.BAD_REQUEST, "INVALID_CREDENTIALS_FORMAT");
    }

    @ExceptionHandler(ConcurrentCredentialRotationException.class)
    ResponseEntity<ProblemDetail> rotationConflict(ConcurrentCredentialRotationException exception) {
        return refused(HttpStatus.CONFLICT, "CREDENTIAL_ROTATION_CONFLICT");
    }

    @ExceptionHandler(SecretRevokedException.class)
    ResponseEntity<ProblemDetail> secretRevoked(SecretRevokedException exception) {
        return refused(HttpStatus.CONFLICT, "CREDENTIAL_REVOKED");
    }

    @ExceptionHandler(BrokerConnectionRevokedException.class)
    ResponseEntity<ProblemDetail> connectionRevoked(BrokerConnectionRevokedException exception) {
        return refused(HttpStatus.CONFLICT, "BROKER_CONNECTION_REVOKED");
    }

    @ExceptionHandler({SecretEncryptionException.class, SecretDecryptionException.class})
    ResponseEntity<ProblemDetail> secretUnavailable(RuntimeException exception) {
        return refused(HttpStatus.SERVICE_UNAVAILABLE, "CREDENTIAL_STORAGE_UNAVAILABLE");
    }

    @ExceptionHandler(CredentialRateLimitExceededException.class)
    ResponseEntity<ProblemDetail> rateLimited(CredentialRateLimitExceededException exception) {
        return refused(HttpStatus.TOO_MANY_REQUESTS, "CREDENTIAL_RATE_LIMITED");
    }

    private ResponseEntity<ProblemDetail> refused(HttpStatus status, String code) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, Refusals.sentence(code));
        problem.setProperty("code", code);
        problem.setProperty("nextStep", Refusals.nextStep(code, status.value()).name());
        return ResponseEntity.status(status).body(problem);
    }
}
