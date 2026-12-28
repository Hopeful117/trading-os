package com.hope.trading.market_data.exception;

import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.hope.trading.market_data.exception.NextStep.ACT_FIRST;
import static com.hope.trading.market_data.exception.NextStep.RETRY_LATER;

/**
 * The French sentence and the next step of every refusal code of this service (ADR-108).
 * {@code RefusalsTest} fails when a code raised in the sources is missing here.
 */
public final class Refusals {
    private record Refusal(NextStep nextStep, String sentence) { }

    private static final Map<String, Refusal> KNOWN = new HashMap<>();

    static {
        // Market data
        add("PROVIDER_TIMEOUT", RETRY_LATER, "Le fournisseur de données de marché n’a pas répondu à temps.");
        add("ORDER_BOOK_REPLAY_UNAVAILABLE", ACT_FIRST,
                "L’historique du carnet d’ordres n’est pas disponible pour cette période.");
        add("MARKET_DATA_NOT_SUPPORTED", ACT_FIRST, "Ces données ne sont pas disponibles pour ce marché.");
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
