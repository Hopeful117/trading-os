package com.hope.trading.trading_core.broker.synchronization;

import com.hope.trading.trading_core.api.NextStep;
import feign.FeignException;

import java.util.List;

/** Reads the reason the Broker Service gives when it refuses an account snapshot. */
public final class BrokerRefusal {
    public static final String SNAPSHOT_DEFERRED = "BROKER_SNAPSHOT_DEFERRED";
    public static final String AUTOMATIC_LIMIT_REACHED = "BROKER_AUTOMATIC_LIMIT_REACHED";
    public static final String AUTHORIZATION_REQUIRED = "BROKER_AUTHORIZATION_REQUIRED";
    public static final String OTHER = "BROKER_PROVIDER_CONFLICT";

    private static final List<String> KNOWN =
            List.of(SNAPSHOT_DEFERRED, AUTOMATIC_LIMIT_REACHED, AUTHORIZATION_REQUIRED);

    private BrokerRefusal() {
    }

    /** One French sentence per code (ADR-108). */
    public static String sentence(String code) {
        return switch (code) {
            case SNAPSHOT_DEFERRED -> "Une synchronisation du compte est en cours ou date de moins de deux minutes. "
                    + "Réessayez dans deux minutes.";
            case AUTOMATIC_LIMIT_REACHED -> "Le nombre de synchronisations automatiques de ce compte est atteint "
                    + "pour le moment. Réessayez plus tard.";
            case AUTHORIZATION_REQUIRED -> "L’autorisation du broker a expiré. Reconnectez le compte sur la page Comptes.";
            default -> "Le broker a refusé la synchronisation du compte, sans raison connue.";
        };
    }

    public static NextStep nextStep(String code) {
        return switch (code) {
            case SNAPSHOT_DEFERRED, AUTOMATIC_LIMIT_REACHED -> NextStep.RETRY_LATER;
            default -> NextStep.ACT_FIRST;
        };
    }

    public static String codeOf(Throwable failure) {
        if (!(failure instanceof FeignException.Conflict conflict)) return OTHER;
        String content = conflict.contentUTF8();
        if (content == null) return OTHER;
        return KNOWN.stream().filter(code -> content.contains('"' + code + '"')).findFirst().orElse(OTHER);
    }
}
