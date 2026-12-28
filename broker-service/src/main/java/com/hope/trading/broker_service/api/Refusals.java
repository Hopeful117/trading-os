package com.hope.trading.broker_service.api;

import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.hope.trading.broker_service.api.NextStep.ACT_FIRST;
import static com.hope.trading.broker_service.api.NextStep.CORRECT_REQUEST;
import static com.hope.trading.broker_service.api.NextStep.RETRY_LATER;

/**
 * The French sentence and the next step of every refusal code of this service (ADR-108).
 * {@code RefusalsTest} fails when a code raised in the sources is missing here.
 */
public final class Refusals {
    private record Refusal(NextStep nextStep, String sentence) { }

    private static final Map<String, Refusal> KNOWN = new HashMap<>();

    static {
        // Broker operations
        add("BROKER_AUTHENTICATION_FAILED", ACT_FIRST,
                "Le broker refuse les clés de ce compte. Vérifiez la connexion du compte.");
        add("BROKER_AUTHORIZATION_FAILED", ACT_FIRST,
                "Les clés de ce compte ne permettent pas cette action chez le broker.");
        add("INVALID_BROKER_ORDER", CORRECT_REQUEST, "Un paramètre de l’ordre ne respecte pas les règles du broker.");
        add("INSUFFICIENT_BROKER_FUNDS", ACT_FIRST, "La marge disponible du compte ne suffit pas pour cet ordre.");
        add("BROKER_ORDER_NOT_FOUND", CORRECT_REQUEST, "Cet ordre est introuvable chez le broker.");
        add("BROKER_RATE_LIMITED", RETRY_LATER, "Trop de demandes ont été envoyées au broker en peu de temps.");
        add("BROKER_UNAVAILABLE", RETRY_LATER, "Le broker est temporairement indisponible.");
        add("BROKER_PROTOCOL_ERROR", RETRY_LATER, "La réponse du broker est incompréhensible.");
        add("INVALID_BROKER_REQUEST", CORRECT_REQUEST, "La demande au broker n’est pas valide.");

        // Connection of an account
        add("BROKER_ACCOUNT_NOT_FOUND", CORRECT_REQUEST, "Ce compte broker est introuvable.");
        add("INVALID_CREDENTIALS_FORMAT", CORRECT_REQUEST, "Le format des clés API n’est pas valide.");
        add("CREDENTIAL_ROTATION_CONFLICT", ACT_FIRST,
                "Les clés de ce compte viennent d’être changées par une autre action. Rechargez la page.");
        add("CREDENTIAL_REVOKED", ACT_FIRST, "Les clés de ce compte ont été supprimées. Reconnectez le compte.");
        add("BROKER_CONNECTION_REVOKED", ACT_FIRST, "Ce compte a été déconnecté. Reconnectez-le.");
        add("CREDENTIAL_STORAGE_UNAVAILABLE", RETRY_LATER,
                "Le stockage protégé des clés est indisponible. Les clés n’ont pas été enregistrées.");
        add("CREDENTIAL_RATE_LIMITED", RETRY_LATER,
                "Trop d’essais de connexion en peu de temps. Attendez avant de recommencer.");

        // cTrader
        add("BROKER_AUTHORIZATION_REQUIRED", ACT_FIRST,
                "L’autorisation du broker a expiré ou a été retirée. Reconnectez le compte sur la page Comptes.");
        add("BROKER_SNAPSHOT_DEFERRED", RETRY_LATER,
                "Une synchronisation du compte est en cours ou date de moins de deux minutes. Réessayez dans deux minutes.");
        add("BROKER_AUTOMATIC_LIMIT_REACHED", RETRY_LATER,
                "Le nombre de synchronisations automatiques de ce compte est atteint pour le moment. Réessayez plus tard.");
        add("CTRADER_REQUEST_REFUSED", RETRY_LATER, "La demande à cTrader n’a pas abouti. Réessayez plus tard.");
    }

    private Refusals() {
    }

    private static void add(String code, NextStep nextStep, String sentence) {
        if (KNOWN.put(code, new Refusal(nextStep, sentence)) != null) {
            throw new IllegalStateException("Refusal code declared twice: " + code);
        }
    }

    public static boolean knows(String code) {
        return KNOWN.containsKey(code);
    }

    /** An unknown reason is said to be unknown, with its code. */
    public static String sentence(String code) {
        Refusal known = KNOWN.get(code);
        return known != null ? known.sentence()
                : "Trading OS a refusé cette demande sans donner de raison connue (code " + code + ").";
    }

    /** A failure of the service itself can be tried again, unless an order may have been sent. */
    public static NextStep nextStep(String code, int status) {
        Refusal known = KNOWN.get(code);
        if (known != null) {
            return status >= 500 && known.nextStep() != NextStep.CHECK_OUTCOME
                    ? NextStep.RETRY_LATER : known.nextStep();
        }
        return switch (status) {
            case 400, 404, 422 -> NextStep.CORRECT_REQUEST;
            default -> status >= 500 ? NextStep.RETRY_LATER : NextStep.ACT_FIRST;
        };
    }

    /** {@code message} keeps the technical message for the clients that already read it. */
    public static ResponseEntity<Map<String, String>> body(int status, String code, String message) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("code", code);
        if (message != null) body.put("message", message);
        body.put("detail", sentence(code));
        body.put("nextStep", nextStep(code, status).name());
        return ResponseEntity.status(status).body(body);
    }
}
