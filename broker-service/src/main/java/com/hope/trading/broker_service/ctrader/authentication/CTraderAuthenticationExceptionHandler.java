package com.hope.trading.broker_service.ctrader.authentication;

import com.hope.trading.broker_service.api.Refusals;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;

@RestControllerAdvice
public class CTraderAuthenticationExceptionHandler {
    private static final String AUTHORIZATION_REQUIRED = "BROKER_AUTHORIZATION_REQUIRED";
    /** Provider answers that only a new authorization by the user can resolve. */
    private static final Set<String> AUTHORIZATION_ERROR_CODES = Set.of(
            "OA_AUTH_TOKEN_EXPIRED", "CH_ACCESS_TOKEN_INVALID", "ACCOUNT_NOT_AUTHORIZED");

    @ExceptionHandler(CTraderAuthenticationException.class)
    public ResponseEntity<Map<String, String>> handle(CTraderAuthenticationException exception) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("message", exception.getMessage());
        CTraderAuthenticationException.ProviderDiagnostic diagnostic = exception.diagnostic();
        if (exception instanceof CTraderAuthorizationRequiredException || refusesAuthorization(diagnostic)) {
            refusal(body, AUTHORIZATION_REQUIRED);
        } else {
            refusal(body, "CTRADER_REQUEST_REFUSED");
        }
        if (diagnostic != null) {
            put(body, "stage", diagnostic.stage());
            put(body, "requestPayloadType", diagnostic.requestPayloadType());
            put(body, "requestMessage", diagnostic.requestMessage());
            put(body, "responsePayloadType", diagnostic.responsePayloadType());
            put(body, "responseMessage", diagnostic.responseMessage());
            put(body, "providerErrorCode", diagnostic.providerErrorCode());
            put(body, "providerReason", safeText(diagnostic.providerReason()));
            put(body, "providerDescription", safeText(diagnostic.providerDescription()));
            put(body, "correlationId", diagnostic.correlationId());
        }
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    private void refusal(Map<String, String> body, String code) {
        body.put("code", code);
        body.put("detail", Refusals.sentence(code));
        body.put("nextStep", Refusals.nextStep(code, HttpStatus.CONFLICT.value()).name());
    }

    private boolean refusesAuthorization(CTraderAuthenticationException.ProviderDiagnostic diagnostic) {
        if (diagnostic == null) return false;
        if (diagnostic.providerErrorCode() != null) {
            return AUTHORIZATION_ERROR_CODES.contains(diagnostic.providerErrorCode());
        }
        // An account disconnect event carries no error code, only this reason.
        return "Access Token is expired".equalsIgnoreCase(diagnostic.providerReason());
    }

    private void put(Map<String, String> body, String key, Object value) {
        if (value != null) body.put(key, value.toString());
    }

    private String safeText(String value) {
        if (value == null || value.isBlank()) return null;
        String redacted = value.replaceAll(
                "(?i)(access[_ -]?token|refresh[_ -]?token|client[_ -]?secret|authorization)"
                        + "\\s*[:=]\\s*(?:Bearer\\s+)?[^\\s,;]+", "$1=[REDACTED]");
        redacted = redacted.replaceAll("[\\p{Cntrl}]", " ")
                .replaceAll("\\s+", " ").trim();
        return redacted.length() <= 256 ? redacted : redacted.substring(0, 256);
    }

    @ExceptionHandler(CTraderSnapshotDeferredException.class)
    public ResponseEntity<Map<String, String>> handleSnapshotDeferred(
            CTraderSnapshotDeferredException exception) {
        return Refusals.body(HttpStatus.CONFLICT.value(), "BROKER_SNAPSHOT_DEFERRED", exception.getMessage());
    }

    @ExceptionHandler(CTraderAutomaticBudgetException.class)
    public ResponseEntity<Map<String, String>> handleAutomaticBudget(CTraderAutomaticBudgetException exception) {
        return Refusals.body(HttpStatus.CONFLICT.value(), "BROKER_AUTOMATIC_LIMIT_REACHED", exception.getMessage());
    }
}
