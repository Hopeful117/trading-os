package com.hope.trading.trading_core.execution.api;

import java.util.Map;

/**
 * Says in French why an order or a close was not done, from the reason code the broker adapter gave.
 * A reason that is not in the list is shown as unknown, with its code (ADR-108).
 */
public final class BrokerRejectionText {
    private static final String NO_MONEY = "La marge disponible du compte ne suffit pas pour cet ordre.";
    private static final String CLOSED = "Le marché est fermé ou suspendu chez le broker.";
    private static final String QUANTITY = "La quantité ne respecte pas les règles du broker pour ce marché.";
    private static final String PROTECTION = "Le stop loss ou le take profit ne respecte pas les règles du broker.";
    private static final String SYMBOL = "Le broker ne connaît pas ce marché.";
    private static final String RECONNECT =
            "L’autorisation du broker a expiré ou a été retirée. Reconnectez le compte sur la page Comptes.";
    private static final String BUSY = "Le broker est temporairement indisponible.";
    private static final String TRADING_OFF = "Le broker n’autorise pas le trading sur ce compte ou ce marché.";
    private static final String CONTRACT = "Les règles de ce marché sont incomplètes chez le broker.";
    private static final String POSITION_GONE = "Le broker ne trouve pas cette position, ou elle est déjà fermée.";
    private static final String NO_PRICE = "Aucun prix fiable n’est disponible pour ce marché.";

    private static final Map<String, String> REASONS = Map.ofEntries(
            // Answers of cTrader to an order
            Map.entry("CTRADER_REFUSED_NOT_ENOUGH_MONEY", NO_MONEY),
            Map.entry("CTRADER_REFUSED_MARKET_CLOSED", CLOSED),
            Map.entry("CTRADER_REFUSED_SYMBOL_HAS_HOLIDAY", CLOSED),
            Map.entry("CTRADER_REFUSED_NO_QUOTES", NO_PRICE),
            Map.entry("CTRADER_REFUSED_TRADING_BAD_VOLUME", QUANTITY),
            Map.entry("CTRADER_REFUSED_TRADING_BAD_STOPS", PROTECTION),
            Map.entry("CTRADER_REFUSED_PROTECTION_IS_TOO_CLOSE_TO_MARKET",
                    "Le stop loss ou le take profit est trop proche du prix du marché."),
            Map.entry("CTRADER_REFUSED_TRADING_BAD_PRICES", "Le prix de l’ordre ne respecte pas les règles du broker."),
            Map.entry("CTRADER_REFUSED_TRADING_BAD_EXPIRATION_DATE", "La date d’expiration de l’ordre n’est pas valide."),
            Map.entry("CTRADER_REFUSED_MAX_EXPOSURE_REACHED", "L’exposition maximale autorisée par le broker est atteinte."),
            Map.entry("CTRADER_REFUSED_TOO_MANY_POSITIONS", "Le nombre maximal de positions chez le broker est atteint."),
            Map.entry("CTRADER_REFUSED_SHORT_SELLING_NOT_ALLOWED", "Le broker n’autorise pas la vente à découvert sur ce marché."),
            Map.entry("CTRADER_REFUSED_TRADING_DISABLED", TRADING_OFF),
            Map.entry("CTRADER_REFUSED_TRADING_NOT_ALLOWED", TRADING_OFF),
            Map.entry("CTRADER_REFUSED_SYMBOL_NOT_FOUND", SYMBOL),
            Map.entry("CTRADER_REFUSED_UNKNOWN_SYMBOL", SYMBOL),
            Map.entry("CTRADER_REFUSED_POSITION_NOT_FOUND", POSITION_GONE),
            Map.entry("CTRADER_REFUSED_POSITION_NOT_OPEN", POSITION_GONE),
            Map.entry("CTRADER_REFUSED_POSITION_LOCKED", "Une autre action est en cours sur cette position chez le broker."),
            Map.entry("CTRADER_REFUSED_ACCOUNT_NOT_AUTHORIZED", RECONNECT),
            Map.entry("CTRADER_REFUSED_CH_ACCESS_TOKEN_INVALID", RECONNECT),
            Map.entry("CTRADER_REFUSED_OA_AUTH_TOKEN_EXPIRED", RECONNECT),
            Map.entry("CTRADER_REFUSED_REQUEST_FREQUENCY_EXCEEDED", "Trop de demandes ont été envoyées au broker en peu de temps."),
            Map.entry("CTRADER_REFUSED_SERVER_IS_UNDER_MAINTENANCE", "Le serveur du broker est en maintenance."),
            Map.entry("CTRADER_REFUSED_CH_SERVER_NOT_REACHABLE", BUSY),
            Map.entry("CTRADER_REFUSED_ORDER_REJECTED", "Le broker a rejeté l’ordre sans préciser la raison."),
            // Checks of the cTrader adapter before the order is sent
            Map.entry("CTRADER_EXECUTION_IS_DISABLED_BY_SAFETY_POLICY",
                    "L’envoi d’ordres est désactivé dans Trading OS. Aucun ordre n’a été envoyé."),
            Map.entry("CTRADER_DEMO_EXECUTION_IS_NOT_ADMITTED",
                    "Ce compte n’est pas autorisé à recevoir des ordres depuis Trading OS. Aucun ordre n’a été envoyé."),
            Map.entry("CTRADER_CONNECTION_IS_UNAVAILABLE", "Ce compte n’est pas connecté au broker. Aucun ordre n’a été envoyé."),
            Map.entry("CTRADER_AUTHENTICATION_HAS_EXPIRED", RECONNECT),
            Map.entry("CTRADER_AUTHORITATIVE_SNAPSHOT_IS_NOT_FRESH_AND_COMPLETE",
                    "Les données du compte n’ont pas pu être vérifiées chez le broker. Aucun ordre n’a été envoyé."),
            Map.entry("CTRADER_MARKET_TRADABILITY_UNKNOWN",
                    "Trading OS ne sait pas si le marché est ouvert. Aucun ordre n’a été envoyé."),
            Map.entry("CTRADER_MARKET_PROTECTION_REFERENCE_REQUIRED",
                    "Le prix de référence manque pour placer le stop loss ou le take profit. Aucun ordre n’a été envoyé."),
            Map.entry("CTRADER_UNSUPPORTED_TAKE_PROFIT_CONFIGURATION",
                    "Le broker n’accepte pas plusieurs take profits sur un seul ordre. Aucun ordre n’a été envoyé."),
            Map.entry("CTRADER_UNSUPPORTED_ORDER_TYPE", "Ce type d’ordre n’est pas disponible chez ce broker."),
            Map.entry("CTRADER_UNKNOWN_INSTRUMENT", SYMBOL),
            Map.entry("CTRADER_AMBIGUOUS_INSTRUMENT", "Plusieurs marchés du broker correspondent à cet instrument."),
            Map.entry("CTRADER_METADATA_UNAVAILABLE", CONTRACT),
            // Closes
            Map.entry("CTRADER_POSITION_NOT_FOUND", POSITION_GONE),
            Map.entry("CTRADER_AMBIGUOUS_POSITION", "Plusieurs positions du broker correspondent à cette demande."),
            Map.entry("CTRADER_INVALID_POSITION_SCOPE", "La position demandée n’est pas valide."),
            Map.entry("CTRADER_ACCOUNT_MISMATCH", "Cette position appartient à un autre compte."),
            Map.entry("CTRADER_PARTIAL_QUANTITY_MUST_BE_LESS_THAN_POSITION",
                    "La quantité d’une fermeture partielle doit être inférieure à celle de la position."),
            Map.entry("CTRADER_CLOSE_QUANTITY_ABOVE_POSITION", "La quantité à fermer dépasse celle de la position."),
            // Kraken, in broker-neutral terms
            Map.entry("BROKER_AUTHENTICATION_FAILED", "Le broker refuse les clés de ce compte. Vérifiez la connexion du compte."),
            Map.entry("BROKERAUTHORIZATION", "Les clés de ce compte ne permettent pas cette action chez le broker."),
            Map.entry("INVALIDORDER", "Un paramètre de l’ordre ne respecte pas les règles du broker."),
            Map.entry("INSUFFICIENTFUNDS", NO_MONEY),
            // Simulated orders of a PAPER account
            Map.entry("BROKER_ACCOUNT_NOT_FOUND", "Ce compte broker est introuvable."),
            Map.entry("NOT_A_PAPER_ACCOUNT", "Ce compte n’est pas un compte de simulation."),
            Map.entry("EXECUTION_MODE_UNAVAILABLE", "Ce compte ne permet pas d’exécuter un ordre."),
            Map.entry("MARKET_NOT_FOUND", "Ce marché est introuvable."),
            Map.entry("MARKET_DATA_UNAVAILABLE", NO_PRICE),
            Map.entry("INVALID_MARKET_PRICE", NO_PRICE),
            Map.entry("LIMIT_PRICE_NOT_REACHED", "Le marché n’a pas atteint le prix limite de l’ordre."),
            // Results found later, when the order was checked
            Map.entry("ORDER_REJECTED", "Le broker a rejeté l’ordre, sans raison connue."),
            Map.entry("REJECTED", "Le broker a rejeté l’ordre, sans raison connue."),
            Map.entry("ORDER_CANCELLED", "L’ordre a été annulé chez le broker."),
            Map.entry("ORDER_CONFIRMED_ABSENT", "Aucun ordre n’existe chez le broker pour cette demande."));

    private static final String UNKNOWN_OUTCOME =
            "Le résultat de l’ordre est inconnu. Vérifiez chez le broker avant de recommencer.";

    private BrokerRejectionText() {
    }

    public static boolean knows(String code) {
        return REASONS.containsKey(code);
    }

    public static String sentence(String code) {
        String known = REASONS.get(code);
        if (known != null) return known;
        // The adapter checks the values of the order against the rules of the market before it sends it.
        if (code.startsWith("CTRADER_INVALID_STOP") || code.startsWith("CTRADER_INVALID_TAKE")
                || code.endsWith("_DISTANCE") || code.startsWith("CTRADER_DISTANCE_UNIT")) return PROTECTION;
        if (code.endsWith("_VOLUME") || code.equals("CTRADER_INVALID_QUANTITY")
                || code.equals("CTRADER_INVALID_VOLUME_STEP")) return QUANTITY;
        return "Raison inconnue de Trading OS (code " + code + ").";
    }

    /** Like {@link #sentence}, and says where to close when Trading OS may not send the close. */
    public static String ofClose(String code) {
        return "CTRADER_EXECUTION_IS_DISABLED_BY_SAFETY_POLICY".equals(code)
                ? sentence(code) + " Fermez la position dans cTrader." : sentence(code);
    }

    /** The reason of an execution attempt, or null when there is nothing to explain. */
    public static String ofAttempt(String resultCode) {
        if (resultCode == null) return null;
        return switch (resultCode) {
            case "ACKNOWLEDGED", "ORDER_ACKNOWLEDGED", "ORDER_PARTIALLY_FILLED", "ORDER_FILLED" -> null;
            case "TIMEOUT", "OUTCOME_UNKNOWN", "ORDER_UNKNOWN" -> UNKNOWN_OUTCOME;
            default -> sentence(resultCode);
        };
    }
}
