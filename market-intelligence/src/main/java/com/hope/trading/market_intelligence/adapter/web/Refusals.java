package com.hope.trading.market_intelligence.adapter.web;

import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.hope.trading.market_intelligence.adapter.web.NextStep.ACT_FIRST;
import static com.hope.trading.market_intelligence.adapter.web.NextStep.CORRECT_REQUEST;
import static com.hope.trading.market_intelligence.adapter.web.NextStep.RETRY_LATER;

/**
 * The French sentence and the next step of every refusal code of this service (ADR-108).
 * {@code RefusalsTest} fails when a code raised in the sources is missing here.
 */
public final class Refusals {
    private record Refusal(NextStep nextStep, String sentence) { }

    private static final Map<String, Refusal> KNOWN = new HashMap<>();

    static {
        // Identity and rights
        add("AUTHENTICATION_REQUIRED", ACT_FIRST, "Connectez-vous à Trading OS avant de recommencer.");
        add("DELEGATED_ACTOR_REQUIRED", ACT_FIRST, "La demande n’indique pas pour quel utilisateur elle est faite.");
        add("DELEGATED_ACTOR_MISMATCH", ACT_FIRST, "La demande concerne un autre utilisateur.");
        add("AUTHORIZATION_UNAVAILABLE", RETRY_LATER,
                "Les accès de l’agent ne peuvent pas être vérifiés pour le moment.");
        add("SCAN_NOT_AUTHORIZED", ACT_FIRST,
                "L’agent n’a pas l’autorisation de lancer un scan sur ce compte ou sur ces marchés.");
        add("RESEARCH_NOT_AUTHORIZED", ACT_FIRST, "L’agent n’a pas l’autorisation de faire cette recherche.");
        add("RESEARCH_SCOPE_REQUIRED", CORRECT_REQUEST, "Choisissez le périmètre de recherche de l’agent.");

        // Market scans
        add("ACTIVE_SCAN_NOT_FOUND", CORRECT_REQUEST, "Ce scan est introuvable.");
        add("ACTIVE_SCAN_MARKET_NOT_FOUND", CORRECT_REQUEST, "Ce marché ne fait pas partie de ce scan.");
        add("ACTIVE_SCAN_ACCOUNT_NOT_FOUND_OR_FORBIDDEN", CORRECT_REQUEST,
                "Ce compte de trading est introuvable ou ne vous est pas accessible.");
        add("ACTIVE_SCAN_SCOPE_UNAVAILABLE", RETRY_LATER,
                "Les données du compte ou des marchés sont temporairement indisponibles. Le scan n’a pas commencé.");
        add("INVALID_ACTIVE_SCAN_SCOPE", CORRECT_REQUEST, "Le choix des marchés de ce scan n’est pas valide.");
        add("INELIGIBLE_MARKET_SCOPE", CORRECT_REQUEST,
                "Aucun des marchés choisis ne peut être analysé pour ce compte.");
        add("ACCOUNT_UNAVAILABLE", ACT_FIRST,
                "Ce compte ne vous est pas accessible ou n’est relié à aucun compte broker.");
        add("CHALLENGE_NOT_ACTIVE", ACT_FIRST, "Les règles du challenge de ce compte sont introuvables.");
        add("ACCOUNT_BALANCE_MISMATCH", ACT_FIRST,
                "Le solde de départ ou la devise du compte ne correspond pas à son challenge.");
        add("RISK_POLICY_MISMATCH", ACT_FIRST,
                "Les réglages de risque du compte ne correspondent pas à son challenge.");
        add("BROKER_NOT_READY", ACT_FIRST,
                "Le compte broker du challenge n’est pas connecté. Vérifiez-le sur la page Comptes.");
        add("PROVIDER_MISMATCH", CORRECT_REQUEST,
                "Ce broker ou ces marchés ne conviennent pas au challenge du compte.");
        add("NO_COMPATIBLE_MARKETS", ACT_FIRST, "Aucun marché n’est disponible pour le challenge de ce compte.");
        add("PASSIVE_CANDIDATE_REFERENCE_INCOMPLETE", CORRECT_REQUEST,
                "La référence de l’opportunité à analyser est incomplète.");
        add("PASSIVE_CANDIDATE_REFERENCE_INVALID", CORRECT_REQUEST,
                "La référence de l’opportunité à analyser n’est pas valide.");
        add("PASSIVE_CANDIDATE_NOT_FOUND", CORRECT_REQUEST, "Cette opportunité à analyser est introuvable.");
        add("PASSIVE_CANDIDATE_INVALID_ORIGIN", CORRECT_REQUEST,
                "Cette opportunité ne vient pas de la surveillance des marchés.");
        add("PASSIVE_CANDIDATE_MARKET_MISMATCH", CORRECT_REQUEST,
                "Le scan doit porter seulement sur le marché de cette opportunité.");
        add("PASSIVE_CANDIDATE_SUPERSEDED", ACT_FIRST,
                "Une version plus récente remplace cette opportunité. Rechargez la page.");
        add("PASSIVE_CANDIDATE_NOT_CURRENT", ACT_FIRST, "Cette opportunité n’est plus actuelle. Rechargez la page.");
        add("PASSIVE_CANDIDATE_IDENTITY_UNAVAILABLE", RETRY_LATER,
                "Le marché de cette opportunité ne peut pas être vérifié pour le moment.");
        add("PASSIVE_CANDIDATE_VALIDATION_UNAVAILABLE", RETRY_LATER,
                "Cette opportunité ne peut pas être vérifiée pour le moment.");

        // Analyses and opportunities
        add("ANALYSIS_NOT_FOUND", CORRECT_REQUEST, "Cette analyse est introuvable.");
        add("ANALYSIS_NOT_COMPLETE", RETRY_LATER, "L’analyse n’est pas terminée. Réessayez dans un instant.");
        add("ANALYSIS_STATE_CONFLICT", ACT_FIRST,
                "Cette analyse ne permet pas cette action dans son état actuel. Rechargez la page.");
        add("PIPELINE_NOT_COMPLETE", RETRY_LATER, "L’analyse n’est pas terminée. Réessayez dans un instant.");
        add("RUNNING", RETRY_LATER, "L’analyse n’est pas terminée. Réessayez dans un instant.");
        add("COMPLETED_NO_SIGNAL", ACT_FIRST, "L’analyse n’a trouvé aucune opportunité sur ce marché.");
        add("OPPORTUNITY_NOT_ELIGIBLE", ACT_FIRST, "Cette opportunité n’est plus active.");
        add("OPPORTUNITY_SELECTION_REQUIRED", CORRECT_REQUEST, "Choisissez une opportunité de cette analyse.");
        add("OPPORTUNITY_ACCOUNT_MISMATCH", ACT_FIRST, "Cette opportunité concerne un autre compte.");
        add("OPPORTUNITY_MARKET_MISMATCH", ACT_FIRST,
                "Le marché de cette opportunité a changé. Lancez une nouvelle analyse.");
        add("OPPORTUNITY_VERSION_NOT_FOUND", CORRECT_REQUEST, "Cette opportunité est introuvable.");
        add("OPPORTUNITY_VERSION_SUPERSEDED", ACT_FIRST,
                "Une version plus récente remplace cette opportunité. Rechargez la page.");
        add("OPPORTUNITY_NOT_AUTHORIZED", CORRECT_REQUEST,
                "Cette opportunité est introuvable ou ne vous est pas accessible.");
        add("OPPORTUNITY_ACCOUNT_MISSING", ACT_FIRST, "Cette opportunité n’est liée à aucun compte.");
        add("OPPORTUNITY_REFERENCES_INCOHERENT", ACT_FIRST,
                "Les données de cette opportunité sont incohérentes. Lancez une nouvelle analyse.");
        add("OPPORTUNITY_BLOCKER_NOT_DIAGNOSABLE", ACT_FIRST,
                "Trading OS ne peut pas expliquer ce qui bloque cette opportunité.");
        add("EVALUATION_CUTOFF_UNSUPPORTED", CORRECT_REQUEST,
                "Une date d’évaluation ne peut pas être choisie pour cette interprétation.");
        add("MARKET_IDENTITY_MISSING", ACT_FIRST, "Le marché de cette opportunité est inconnu.");
        add("MARKET_THESIS_NOT_FOUND", CORRECT_REQUEST, "L’analyse détaillée de cette opportunité est introuvable.");
        add("MARKET_THESIS_LINEAGE_UNAVAILABLE", ACT_FIRST,
                "L’analyse détaillée de cette opportunité est introuvable. Lancez une nouvelle analyse.");
        add("MARKET_THESIS_UNAVAILABLE", ACT_FIRST,
                "L’analyse détaillée de cette opportunité est introuvable. Lancez une nouvelle analyse.");
        add("MARKET_THESIS_EXPIRED", ACT_FIRST,
                "L’analyse de cette opportunité est trop ancienne. Lancez une nouvelle analyse.");
        add("MARKET_THESIS_NOT_YET_VALID", RETRY_LATER, "L’analyse de cette opportunité n’est pas encore valable.");
        add("MARKET_THESIS_FRESHNESS_INVALID", ACT_FIRST,
                "Les dates de l’analyse de cette opportunité sont incohérentes. Lancez une nouvelle analyse.");
        add("MARKET_THESIS_OPPORTUNITY_MISMATCH", ACT_FIRST,
                "L’analyse ne va plus dans le sens de cette opportunité. Lancez une nouvelle analyse.");
        add("MARKET_THESIS_PREPARATION_BLOCKED_NO_TRADE", ACT_FIRST,
                "L’analyse conclut qu’il ne faut pas prendre ce trade. Aucun plan n’a été préparé.");
        add("MARKET_THESIS_PREPARATION_BLOCKED_WATCH", ACT_FIRST,
                "L’analyse conclut qu’il faut encore attendre sur ce marché. Aucun plan n’a été préparé.");

        // Trade plans
        add("TRADE_PLAN_NOT_FOUND", CORRECT_REQUEST, "Ce plan est introuvable.");
        add("TRADE_PLAN_FORBIDDEN", ACT_FIRST, "Ce plan ne vous est pas accessible.");
        add("STALE_TRADE_PLAN_VERSION", ACT_FIRST, "Ce plan a changé. Rechargez-le avant de recommencer.");
        add("TRADE_PLAN_NOT_PROPOSED", ACT_FIRST, "Une décision a déjà été prise pour ce plan, ou il a expiré.");
        add("PLANNING_CONTEXT_NOT_FOUND", ACT_FIRST, "Les données de préparation de ce plan sont introuvables.");
        add("PLANNING_CONTEXT_FORBIDDEN", ACT_FIRST,
                "Les données de préparation de ce plan appartiennent à un autre utilisateur ou à un autre compte.");
        add("TRADE_PLAN_RISK_SNAPSHOT_NOT_FOUND", CORRECT_REQUEST, "Ce plan est introuvable.");
        add("RISK_DECISION_NOT_APPROVED", ACT_FIRST, "Le contrôle du risque n’autorise pas ce trade.");
        add("TRADE_PLAN_NOT_ACCEPTED", ACT_FIRST, "Ce plan n’a pas été accepté.");
        add("TRADE_PLAN_NOT_READY", ACT_FIRST, "Ce plan n’est pas prêt à être exécuté.");
        add("TRADING_CONTEXT_MISMATCH", ACT_FIRST, "Les données du compte ont changé depuis la préparation de ce plan.");
        add("POSITION_SIZING_CURRENCY_MISMATCH", ACT_FIRST, "Le plan et le compte n’utilisent pas la même devise.");
        add("RISK_EVALUATION_ALREADY_LINKED", ACT_FIRST, "Un autre contrôle du risque est déjà lié à ce plan.");
        add("RISK_VALIDATION_ACKNOWLEDGMENT_CONFLICT", ACT_FIRST,
                "Un autre résultat de contrôle du risque est déjà enregistré pour ce plan.");
        add("GENERATION_IN_PROGRESS", RETRY_LATER, "Ce plan est déjà en préparation. Réessayez dans un instant.");
        add("DEPENDENCY_UNAVAILABLE", RETRY_LATER, "Une donnée nécessaire au plan est temporairement indisponible.");
        add("INSUFFICIENT_DATA", RETRY_LATER, "Les données ne suffisent pas pour préparer un plan.");
        add("INCOMPATIBLE_OPPORTUNITIES", ACT_FIRST, "Les opportunités choisies se contredisent.");
        add("POLICY_CONFLICT", ACT_FIRST, "Vos préférences de trading se contredisent pour ce plan.");
        add("INVALID_TRADING_CONTEXT", ACT_FIRST, "Le profil de trading du compte est incomplet ou n’est pas valide.");
        add("DOMAIN_INVARIANT", ACT_FIRST, "Les prix de ce plan sont incohérents. Aucun plan n’a été préparé.");

        // Markets
        add("MARKET_READING_UNAVAILABLE", RETRY_LATER,
                "Les prix passés de ce marché ne peuvent pas être lus pour le moment. Aucune lecture n’a été faite.");
        add("FORECAST_NOT_ENOUGH_CANDLES", ACT_FIRST,
                "L’historique de ce marché est trop court pour faire une prévision.");
        add("FORECAST_OLD_CANDLES", RETRY_LATER,
                "Les derniers prix de ce marché sont trop anciens pour une prévision. Le marché est peut-être fermé.");
        add("FORECAST_MARKET_CLOSES", RETRY_LATER,
                "Ce marché ferme ou fait une pause dans les quatre prochaines heures. Aucune prévision n’est faite.");
        add("ECONOMIC_CALENDAR_UNAVAILABLE", RETRY_LATER,
                "Le calendrier économique ne peut pas être lu pour le moment. Vérifiez les annonces ailleurs.");
        add("ENTRY_PRICE_REQUIRED", CORRECT_REQUEST, "Une entrée à cours limité demande un prix d’entrée.");
        add("MARKET_ENTRY_PRICE_FORBIDDEN", CORRECT_REQUEST,
                "Une entrée au marché ne doit pas avoir de prix d’entrée.");
        add("WATCH_START_IN_THE_FUTURE", CORRECT_REQUEST, "Le début de la période demandée est dans le futur.");
        add("WATCH_LIST_FULL", ACT_FIRST, "Dix marchés sont déjà suivis. Retirez-en un pour en ajouter un autre.");
        add("WATCH_CHANGE_RESERVED_TO_TRADER", ACT_FIRST,
                "Seul le trader peut choisir les marchés suivis, sur le site.");
        add("MARKET_NOT_WATCHABLE", CORRECT_REQUEST, "Ce marché ne peut pas être suivi.");
        add("MARKET_CATALOGUE_UNAVAILABLE", RETRY_LATER,
                "La liste des marchés ne peut pas être lue pour le moment. Rien n’a changé.");
        add("IDEA_ORIGIN_RESERVED", CORRECT_REQUEST,
                "Seul le service Market Intelligence peut donner une idée à son nom.");
        add("STOP_LOSS_ON_WRONG_SIDE", CORRECT_REQUEST, "Le stop loss est du mauvais côté du prix d’entrée.");
        add("TAKE_PROFIT_ON_WRONG_SIDE", CORRECT_REQUEST, "Un take profit est du mauvais côté du prix d’entrée.");
        add("MARKET_NOT_FOUND", CORRECT_REQUEST, "Ce marché est introuvable.");
        add("MARKET_IDENTITY_AMBIGUOUS", ACT_FIRST, "Plusieurs marchés correspondent à cet instrument.");
        add("MARKET_PRICE_UNAVAILABLE", RETRY_LATER, "Aucun prix fiable n’est disponible pour ce marché.");
        add("MARKET_PRICE_STALE", RETRY_LATER,
                "Le dernier prix de ce marché est trop ancien. Le marché est peut-être fermé.");
        add("MARKET_PRICE_SIDE_UNAVAILABLE", RETRY_LATER, "Le prix d’achat ou de vente de ce marché est indisponible.");
        add("INSTRUMENT_PRODUCT_IDENTITY_UNAVAILABLE", RETRY_LATER,
                "Trading OS ne connaît pas le type de produit de ce marché.");

        // Research
        add("RESEARCH_NOT_FOUND", CORRECT_REQUEST, "Cette recherche est introuvable.");
        add("INVALID_RESEARCH_SCOPE", CORRECT_REQUEST, "Le marché ou la période de cette recherche n’est pas valide.");
        add("INVALID_MARKET_SCOPE", CORRECT_REQUEST, "Une comparaison demande exactement deux marchés différents.");
        add("MARKET_CONSTRAINT_MISMATCH", CORRECT_REQUEST,
                "Le broker ou le type de produit demandé ne correspond pas à ce marché.");
        add("INVALID_OBJECTIVE", CORRECT_REQUEST, "L’objectif de la recherche doit avoir entre 1 et 500 caractères.");
        add("INVALID_RESEARCH_DEPTH", CORRECT_REQUEST, "La profondeur de la recherche doit être STANDARD ou DEEP.");
        add("INVALID_READINESS_REQUEST", CORRECT_REQUEST, "La demande sur l’historique des données n’est pas valide.");
        add("INVALID_EXPORT_REQUEST", CORRECT_REQUEST, "La demande d’export n’est pas valide.");
        add("INVALID_POPULATION", CORRECT_REQUEST, "La liste de marchés ou la période de l’export n’est pas valide.");
        add("INVALID_ML01_POPULATION", CORRECT_REQUEST,
                "La liste de marchés ou la période de l’export n’est pas valide.");
        add("EXPORT_NOT_FOUND", CORRECT_REQUEST, "Cet export est introuvable.");

        // Requests
        add("INVALID_REQUEST", CORRECT_REQUEST, "Une valeur de la demande est absente ou n’est pas valide.");
        add("INVALID_IDEMPOTENCY_KEY", CORRECT_REQUEST, "La clé de répétition de la demande n’est pas valide.");
        add("IDEMPOTENCY_KEY_REQUIRED", CORRECT_REQUEST, "La demande n’a pas de clé de répétition.");
        add("IDEMPOTENCY_KEY_INVALID", CORRECT_REQUEST, "La clé de répétition de la demande n’est pas valide.");
        add("IDEMPOTENCY_IN_PROGRESS", RETRY_LATER, "La même demande est déjà en cours. Réessayez dans un instant.");
        add("IDEMPOTENCY_CONFLICT", ACT_FIRST, "Cette clé de répétition a déjà servi pour une autre demande.");
        add("IDEMPOTENCY_STATE_INVALID", ACT_FIRST, "Le plan de cette demande est introuvable.");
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

    /** {@code error} keeps the technical message for the clients that already read it. */
    public static ResponseEntity<Map<String, String>> body(int status, String code, String error) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("code", code);
        if (error != null) body.put("error", error);
        body.put("detail", sentence(code));
        body.put("nextStep", nextStep(code, status).name());
        return ResponseEntity.status(status).body(body);
    }
}
