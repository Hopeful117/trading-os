package com.hope.trading.trading_core.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.hope.trading.trading_core.api.NextStep.ACT_FIRST;
import static com.hope.trading.trading_core.api.NextStep.CHECK_OUTCOME;
import static com.hope.trading.trading_core.api.NextStep.CORRECT_REQUEST;
import static com.hope.trading.trading_core.api.NextStep.RETRY_LATER;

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
        add("HUMAN_AUTHENTICATION_REQUIRED", ACT_FIRST,
                "Seul le trader connecté à Trading OS peut faire cette action.");
        add("AGENT_AUTHENTICATION_REQUIRED", ACT_FIRST, "Seul un agent connecté à Trading OS peut faire cette demande.");
        add("INVALID_AGENT_CREDENTIALS", ACT_FIRST,
                "La clé de l’agent est invalide, expirée ou révoquée. Créez-en une nouvelle sur la page Agents.");
        add("STEP_UP_AUTHENTICATION_FAILED", CORRECT_REQUEST,
                "Mot de passe incorrect. Aucune décision n’a été enregistrée.");
        add("OWNER_MISMATCH", ACT_FIRST, "Cette demande appartient à un autre utilisateur.");
        add("OPERATION_NOT_AUTHORIZED", ACT_FIRST, "L’agent n’a pas l’autorisation de faire cette opération.");
        add("AGENT_BUSINESS_AUTHORIZATION_DENIED", ACT_FIRST,
                "L’agent n’a pas l’autorisation d’utiliser ce compte. Donnez-lui cet accès sur la page Agents.");
        add("ACCOUNT_ACCESS_DENIED", ACT_FIRST,
                "L’agent n’a pas l’autorisation d’utiliser ce compte. Donnez-lui cet accès sur la page Agents.");
        add("RISK_EVALUATION_NOT_AUTHORIZED", ACT_FIRST,
                "L’agent n’a pas l’autorisation d’évaluer le risque sur ce compte.");
        add("APPROVAL_NOT_AUTHORIZED", ACT_FIRST,
                "L’agent n’a pas l’autorisation de demander une approbation pour ce compte.");
        add("PLAN_PREPARATION_NOT_AUTHORIZED", ACT_FIRST,
                "L’agent n’a pas l’autorisation de préparer un plan sur ce compte.");
        add("TRADE_PLAN_DECISION_NOT_AUTHORIZED", ACT_FIRST,
                "L’agent n’a pas l’autorisation de présenter une décision sur ce compte.");
        add("EXECUTION_AUTHORIZATION_NOT_AUTHORIZED", ACT_FIRST,
                "L’agent n’a pas l’autorisation de demander l’exécution d’un ordre sur ce compte.");
        add("EXECUTION_STATUS_NOT_AUTHORIZED", ACT_FIRST,
                "L’agent n’a pas l’autorisation de lire le résultat de cette exécution.");

        // Accounts
        add("NOT_FOUND", CORRECT_REQUEST, "Cette demande est introuvable.");
        add("ACCOUNT_NOT_FOUND", CORRECT_REQUEST, "Ce compte de trading est introuvable.");
        add("TRADING_ACCOUNT_NOT_FOUND", CORRECT_REQUEST, "Ce compte de trading est introuvable.");
        add("BROKER_ACCOUNT_NOT_FOUND", CORRECT_REQUEST, "Ce compte broker est introuvable.");
        add("ACCOUNT_FORBIDDEN", ACT_FIRST, "Ce compte de trading ne vous est pas accessible.");
        add("BROKER_ACCOUNT_FORBIDDEN", ACT_FIRST, "Ce compte broker ne vous est pas accessible.");
        add("ACCOUNT_MISMATCH", ACT_FIRST, "Le plan n’appartient pas à ce compte.");
        add("TRADING_ACCOUNT_MISMATCH", ACT_FIRST,
                "Le plan et le contrôle du risque ne concernent pas le même compte.");
        add("ACCOUNT_NOT_LINKED", ACT_FIRST,
                "Ce compte n’est relié à aucun compte broker. Trading OS ne peut pas lire ses positions, "
                        + "et attendre n’y changera rien.");
        add("ACCOUNT_CURRENCY_MISMATCH", ACT_FIRST, "Le plan et le compte n’utilisent pas la même devise.");
        add("ACCOUNT_FACTS_TOO_OLD", RETRY_LATER,
                "Les données du compte sont trop anciennes. Synchronisez le compte, puis recommencez.");
        add("ACCOUNT_LIMITS_UNAVAILABLE", ACT_FIRST,
                "Le solde, l’équité ou les limites de risque du compte ne sont pas fiables. "
                        + "Vérifiez le compte sur la page Comptes.");
        add("ACCOUNT_RISK_CONFIGURATION_MISSING", ACT_FIRST, "Ce compte n’a pas de réglages de risque.");
        add("BROKER_CONNECTION_STATE_CONFLICT", ACT_FIRST,
                "La connexion du compte ne permet pas cette action dans son état actuel. Rechargez la page Comptes.");
        add("BROKER_ACCOUNT_SNAPSHOT_INCOMPLETE", RETRY_LATER,
                "Le broker a renvoyé des données incomplètes pour ce compte. Réessayez dans deux minutes.");
        add("UPSTREAM_UNAVAILABLE", RETRY_LATER, "Les données du compte sont temporairement indisponibles.");

        // Positions
        add("POSITIONS_UNAVAILABLE", RETRY_LATER, "Les données des positions sont temporairement indisponibles.");
        add("POSITION_DATA_INVALID", ACT_FIRST,
                "Les données enregistrées de ce compte sont incohérentes. Ses positions ne peuvent pas être affichées.");
        add("POSITION_NOT_FOUND", ACT_FIRST, "Cette position est introuvable sur ce compte.");
        add("POSITION_NOT_OWNED", ACT_FIRST, "Ce compte n’est pas accessible.");
        add("POSITION_ALREADY_CLOSED", ACT_FIRST, "Cette position est déjà fermée.");
        add("POSITION_CLOSE_IN_PROGRESS", CHECK_OUTCOME,
                "Une fermeture de cette position est déjà enregistrée. Vérifiez son résultat avant de recommencer.");
        add("POSITION_CLOSE_NOT_SENT", RETRY_LATER,
                "La position n’a pas pu être vérifiée chez le broker. Aucune demande de fermeture n’a été envoyée. "
                        + "Vérifiez que la position est toujours ouverte, puis réessayez.");
        add("POSITION_CLOSE_NOT_FOUND", CORRECT_REQUEST, "Cette demande de fermeture est introuvable.");
        add("POSITION_CLOSE_CONFLICT", CHECK_OUTCOME,
                "Une autre action a modifié cette position en même temps. Vérifiez la position avant de recommencer.");
        add("EXECUTION_MODE_MISMATCH", ACT_FIRST, "Ce compte n’est pas un compte de simulation.");
        add("CANONICAL_RELATION_MISSING", ACT_FIRST, "Ce compte n’est relié à aucun compte broker.");
        add("IDEMPOTENCY_KEY_CONFLICT", ACT_FIRST, "Cette demande a déjà servi pour une autre fermeture.");

        // Risk policy
        add("RISK_POLICY_CHANGE_NOT_SUPPORTED", ACT_FIRST,
                "La politique de risque d’un compte de simulation ne peut pas être changée.");
        add("RISK_POLICY_SET_BY_CHALLENGE", ACT_FIRST, "Un challenge en cours fixe la politique de ce compte.");
        add("RISK_POLICY_CHANGED_MEANWHILE", ACT_FIRST,
                "La politique a changé depuis son affichage. Vérifiez-la avant de recommencer.");
        add("RISK_POLICY_UNCHANGED", ACT_FIRST, "Le compte utilise déjà cette politique.");
        add("RISK_POLICY_NOT_ELIGIBLE", CORRECT_REQUEST, "Cette politique n’est plus disponible.");
        add("RISK_POLICY_MISSING", ACT_FIRST, "Ce compte n’a pas de politique de risque.");
        add("INVALID_RISK_POLICY_CHANGE", CORRECT_REQUEST,
                "Le changement demande la politique actuelle, la nouvelle politique et une raison.");

        // Trading preferences
        add("PLANNING_PROFILE_NOT_FOUND", CORRECT_REQUEST, "Ce profil de trading est introuvable.");
        add("PLANNING_PROFILE_MISSING", ACT_FIRST, "Ce compte n’a pas de profil de trading.");
        add("PLANNING_PROFILE_FORBIDDEN", ACT_FIRST, "Ce profil de trading ne vous est pas accessible.");
        add("INVALID_PLANNING_PROFILE", CORRECT_REQUEST, "Une valeur du profil de trading n’est pas valide.");
        add("PROFILE_CURRENCY_MISMATCH", ACT_FIRST,
                "Le profil de trading et le compte n’utilisent pas la même devise.");
        add("PLANNING_CONTEXT_INCOMPLETE", ACT_FIRST,
                "Le profil de trading et le compte n’utilisent pas la même devise.");

        // Trade plans
        add("TRADE_PLAN_NOT_FOUND", CORRECT_REQUEST, "Ce plan est introuvable.");
        add("TRADE_PLAN_FORBIDDEN", ACT_FIRST, "Ce plan ne vous est pas accessible.");
        add("TRADE_PLAN_VERSION_MISMATCH", ACT_FIRST, "Ce plan a changé. Rechargez-le avant de recommencer.");
        add("VERSION_MISMATCH", ACT_FIRST,
                "Ce plan a changé depuis le contrôle du risque. Rechargez-le avant de recommencer.");
        add("TRADE_PLAN_MISMATCH", ACT_FIRST, "Le contrôle du risque concerne un autre plan.");
        add("TRADE_PLAN_NOT_PROPOSED", ACT_FIRST, "Ce plan n’est plus en attente de décision.");
        add("TRADE_PLAN_NOT_ACCEPTED", ACT_FIRST, "Ce plan n’a pas été accepté.");
        add("TRADE_PLAN_NOT_READY", ACT_FIRST, "Ce plan n’est pas prêt à être exécuté.");
        add("TRADE_PLAN_EXPIRED", ACT_FIRST, "Ce plan a expiré. Préparez un nouveau plan.");
        add("TRADE_PLAN_CHANGED", ACT_FIRST, "Ce plan a changé depuis l’ouverture du formulaire. Aucune décision "
                + "n’a été enregistrée. Demandez un nouveau formulaire.");
        add("TRADE_PLAN_ALREADY_DECIDED_OR_REPLACED", ACT_FIRST,
                "Une décision existe déjà pour ce plan, ou une version plus récente le remplace.");
        add("TRADE_PLAN_DECISION_REFUSED", ACT_FIRST, "La décision a été refusée. Rechargez le plan.");
        add("TRADE_PLAN_COMMAND_REJECTED", ACT_FIRST,
                "Ce plan ne permet pas cette action dans son état actuel. Rechargez-le.");
        add("TRADE_PLAN_UNAVAILABLE", RETRY_LATER, "Le plan est temporairement indisponible.");
        add("MARKET_INTELLIGENCE_REJECTED", ACT_FIRST,
                "Le service d’analyse a refusé cette demande sur le plan. Rechargez la page avant de recommencer.");
        add("CONTINUATION_IN_PROGRESS", RETRY_LATER, "Ce plan est déjà en préparation. Réessayez dans un instant.");
        add("RISK_PREFLIGHT_REJECTED", CORRECT_REQUEST,
                "Ce trade dépasse les limites de risque actuelles. Consultez les règles bloquantes.");
        add("RISK_PREFLIGHT_UNAVAILABLE", RETRY_LATER, "Les données nécessaires au contrôle du risque sont "
                + "indisponibles. Aucun plan n’a été préparé.");

        // Values of a plan
        add("INVALID_MANUAL_TRADE", CORRECT_REQUEST, "Une valeur du plan est absente ou n’est pas valide.");
        add("INVALID_PLAN_REQUEST", CORRECT_REQUEST, "Une valeur du plan est absente ou n’est pas valide.");
        add("INVALID_DIRECTION", CORRECT_REQUEST, "Le sens du plan doit être LONG ou SHORT.");
        add("UNSUPPORTED_ENTRY_TYPE", CORRECT_REQUEST, "Seules les entrées au marché et à cours limité sont possibles.");
        add("ENTRY_PRICE_REQUIRED", CORRECT_REQUEST, "Une entrée à cours limité demande un prix d’entrée.");
        add("MARKET_ENTRY_PRICE_FORBIDDEN", CORRECT_REQUEST, "Une entrée au marché ne doit pas avoir de prix d’entrée.");
        add("ENTRY_PRICE_LIMIT_ONLY_AT_MARKET", CORRECT_REQUEST,
                "Le prix limite d’entrée est réservé à une entrée au marché.");
        add("ENTRY_PRICE_LIMIT_ALREADY_PASSED", CORRECT_REQUEST,
                "Le prix du marché a déjà dépassé le prix limite d’entrée.");
        add("ENTRY_PRICE_LIMIT_BEYOND_TARGET", CORRECT_REQUEST,
                "Le prix limite d’entrée doit être avant le take profit.");
        add("STOP_RATIONALE_REQUIRED", CORRECT_REQUEST, "Indiquez la raison du stop loss.");
        add("STOP_LOSS_ON_WRONG_SIDE", CORRECT_REQUEST, "Le stop loss est du mauvais côté du prix d’entrée.");
        add("TAKE_PROFIT_ON_WRONG_SIDE", CORRECT_REQUEST, "Un take profit est du mauvais côté du prix d’entrée.");
        add("TAKE_PROFIT_ALLOCATION_INVALID", CORRECT_REQUEST, "Les parts des take profits dépassent 100 % en tout.");
        add("PRICE_PRECISION_NOT_ALLOWED", CORRECT_REQUEST, "Un prix a trop de décimales pour ce marché.");
        add("QUANTITY_NOT_ALLOWED", CORRECT_REQUEST,
                "La quantité ne respecte pas le minimum, le maximum ou le pas de ce marché.");
        add("QUANTITY_OR_RISK_AMOUNT_REQUIRED", CORRECT_REQUEST,
                "Donnez soit une quantité, soit un montant de risque, mais pas les deux.");
        add("RISK_AMOUNT_TOO_SMALL", CORRECT_REQUEST,
                "La plus petite quantité de ce marché perd plus que le montant de risque demandé.");
        add("ACCOUNT_LIMIT_ALLOWS_NO_QUANTITY", CORRECT_REQUEST,
                "Une limite du compte n’autorise aucune quantité de ce marché avec ce stop loss.");
        add("NOTIONAL_INVALID", CORRECT_REQUEST, "La valeur du plan doit être positive.");
        add("PLAN_PREPARATION_IN_PROGRESS", RETRY_LATER, "Ce plan est déjà en préparation. Réessayez dans un instant.");
        add("PLAN_PREPARATION_ALREADY_REFUSED", ACT_FIRST,
                "Cette préparation de plan a déjà été refusée. Faites une nouvelle demande.");
        add("PLAN_CREATION_OUTCOME_UNKNOWN", RETRY_LATER, "Trading OS ne sait pas encore si le plan a été créé. "
                + "La même demande, avec la même clé, ne créera pas un second plan.");
        add("IDEA_NOT_FOUND", CORRECT_REQUEST, "Cette idée est introuvable. Aucun plan n’a été créé.");
        add("IDEA_DOES_NOT_MATCH_PLAN", CORRECT_REQUEST,
                "L’idée et le plan n’ont pas le même marché ou le même sens. Aucun plan n’a été créé.");
        add("IDEA_ENDED", CORRECT_REQUEST,
                "Cette idée est terminée. Vérifiez-la à nouveau, ou préparez le plan sans idée.");
        add("IDEA_UNAVAILABLE", RETRY_LATER, "L’idée ne peut pas être lue pour le moment. Aucun plan n’a été créé.");
        add("PLANNED_RISK_UNAVAILABLE", RETRY_LATER, "Le risque de ce plan ne peut pas être calculé pour le moment.");

        // Markets
        add("MARKET_NOT_FOUND", CORRECT_REQUEST, "Ce marché est introuvable.");
        add("MARKET_NOT_SUPPORTED", CORRECT_REQUEST, "Ce marché n’est pas disponible pour ce compte.");
        add("MARKET_NOT_TRADABLE", RETRY_LATER, "Ce marché n’est pas ouvert au trading actuellement.");
        add("MARKET_DATA_UNAVAILABLE", RETRY_LATER, "Les données de marché sont temporairement indisponibles.");
        add("RECENT_PRICE_UNAVAILABLE", RETRY_LATER, "Aucun prix récent n’est disponible pour ce marché.");
        add("MARKET_CONTRACT_UNAVAILABLE", ACT_FIRST, "Les caractéristiques du contrat de ce marché sont incomplètes.");
        add("INSTRUMENT_PRODUCT_IDENTITY_UNAVAILABLE", ACT_FIRST,
                "Trading OS ne connaît pas le type de produit de ce marché.");

        // Decisions, approvals and requests of an agent
        add("INVALID_COMMAND", CORRECT_REQUEST, "La demande est incomplète ou une de ses valeurs n’est pas valide.");
        add("INVALID_OPERATION_REQUEST", CORRECT_REQUEST, "La demande d’opération est incomplète ou n’est pas valide.");
        add("ACTIVE_REQUEST_EXISTS", ACT_FIRST, "Une demande identique attend déjà votre décision sur la page Agents.");
        add("REQUEST_NOT_PENDING", ACT_FIRST, "Cette demande n’attend plus de décision.");
        add("INVALID_APPROVAL_REQUEST", CORRECT_REQUEST, "La demande d’approbation est incomplète ou n’est pas valide.");
        add("CHALLENGE_NOT_PENDING", ACT_FIRST, "Cette demande d’approbation n’attend plus de décision.");
        add("CHALLENGE_EXPIRED", ACT_FIRST, "Cette demande d’approbation a expiré. Faites-en une nouvelle.");
        add("PARAMETERS_CHANGED", ACT_FIRST,
                "Le plan a changé depuis la demande d’approbation. Aucune décision n’a été enregistrée.");
        add("RISK_EVALUATION_NOT_APPROVING", ACT_FIRST, "Le contrôle du risque n’autorise pas ce trade.");
        add("RISK_EVALUATION_NOT_FOUND", CORRECT_REQUEST, "Ce contrôle du risque est introuvable.");
        add("RISK_EVALUATION_UNAVAILABLE", RETRY_LATER, "Le contrôle du risque est temporairement indisponible.");
        add("INVALID_DECISION_FORM_REQUEST", CORRECT_REQUEST, "La demande de formulaire est incomplète ou n’est pas valide.");
        add("DECISION_REQUIRED", CORRECT_REQUEST, "Choisissez une décision.");
        add("DECISION_FORM_NOT_FOUND", CORRECT_REQUEST, "Ce formulaire de décision est introuvable.");
        add("DECISION_FORM_ALREADY_USED", ACT_FIRST, "Ce formulaire de décision a déjà été utilisé.");
        add("DECISION_FORM_EXPIRED", ACT_FIRST,
                "Ce formulaire de décision a expiré. Aucune décision n’a été enregistrée. Demandez-en un nouveau.");
        add("DECISION_OUTCOME_UNKNOWN", CHECK_OUTCOME,
                "Trading OS ne sait pas si la décision a été enregistrée. Vérifiez l’état du plan avant de recommencer.");
        add("OPPORTUNITY_NOT_FOUND", CORRECT_REQUEST, "Cette opportunité est introuvable.");
        add("OPPORTUNITY_AUTHORITY_UNAVAILABLE", RETRY_LATER, "L’opportunité est temporairement indisponible.");
        add("OPPORTUNITY_ACCOUNT_MISMATCH", ACT_FIRST, "Cette opportunité concerne un autre compte.");
        add("MARKET_THESIS_LINEAGE_MISMATCH", ACT_FIRST,
                "L’analyse de cette opportunité a changé. Rechargez-la avant de recommencer.");

        // Execution
        add("INVALID_EXECUTION_AUTHORIZATION_REQUEST", CORRECT_REQUEST,
                "La demande d’exécution est incomplète ou n’est pas valide.");
        add("EXECUTION_AUTHORIZATION_NOT_AVAILABLE", ACT_FIRST, "L’exécution demandée par un agent est désactivée.");
        add("EXECUTION_AUTHORIZATION_EXPIRED", ACT_FIRST,
                "Cette demande d’exécution a expiré. Aucun ordre n’a été envoyé par cette demande.");
        add("EXECUTION_AUTHORIZATION_NOT_PENDING", ACT_FIRST, "Cette demande d’exécution n’attend plus de décision.");
        add("EXECUTION_AUTHORIZATION_NOT_APPROVED", ACT_FIRST,
                "Cette demande d’exécution n’a pas été approuvée. Aucun ordre n’a été envoyé par cette demande.");
        add("EXECUTION_AUTHORIZATION_NOT_REVOCABLE", CHECK_OUTCOME,
                "Cette demande d’exécution ne peut plus être annulée. Vérifiez son résultat.");
        add("EXECUTION_INTENT_NOT_FOUND", CHECK_OUTCOME,
                "L’exécution de cette demande est introuvable. Vérifiez chez le broker si un ordre existe.");
        add("EXECUTION_INTENT_MISMATCH", CHECK_OUTCOME,
                "Une autre exécution existe déjà pour ce plan. Vérifiez son résultat.");
        add("EXECUTION_MARKET_IDENTITY_UNAVAILABLE", RETRY_LATER,
                "Trading OS ne peut pas identifier le marché de ce plan pour le moment.");
        add("RISK_OR_PLAN_MISMATCH", ACT_FIRST, "Le plan a changé depuis son contrôle du risque. Rechargez-le.");
        add("EVALUATION_NOT_FOUND", CORRECT_REQUEST, "Ce contrôle du risque est introuvable.");
        add("RISK_EVALUATION_NOT_LINKED", ACT_FIRST,
                "Le plan n’est pas lié à ce contrôle du risque. Aucun ordre n’a été envoyé. "
                        + "Rechargez la page du plan avant de recommencer.");
        add("EVALUATION_NOT_COMPLETED", ACT_FIRST, "Le contrôle du risque n’est pas terminé.");
        add("EVALUATION_MODE_NOT_AUTHORIZED", ACT_FIRST, "Ce contrôle du risque ne permet pas d’exécuter un ordre.");
        add("DECISION_NOT_AUTHORIZED", ACT_FIRST, "Le contrôle du risque n’autorise pas ce trade.");
        add("EXECUTION_PARAMETER_GAP", ACT_FIRST, "Il manque une donnée dans le plan pour préparer l’ordre.");
        add("UNSUPPORTED_ENTRY_INTENT", ACT_FIRST, "Trading OS ne sait pas encore envoyer un ordre stop d’entrée.");
        add("EXECUTION_NOT_FOUND", CORRECT_REQUEST, "Cette exécution est introuvable.");
        add("EXECUTION_STATE_CONFLICT", CHECK_OUTCOME,
                "Cette exécution ne permet pas cette action dans son état actuel. Vérifiez son résultat.");
        add("MARKET_CLOSED", RETRY_LATER, "Le marché est fermé. Aucun ordre n’a été envoyé par cette demande. "
                + "Réessayez quand il sera ouvert.");
        add("MARKET_STATE_UNKNOWN", RETRY_LATER, "Trading OS ne sait pas si le marché est ouvert : son état est absent "
                + "ou trop ancien. Aucun ordre n’a été envoyé par cette demande. Réessayez dans quelques minutes.");
        add("MARKET_AMBIGUOUS", ACT_FIRST, "Plusieurs marchés cTrader correspondent à cet instrument. "
                + "Aucun ordre n’a été envoyé par cette demande.");
        add("RISK_APPROVAL_REQUIRED", ACT_FIRST, "Le contrôle du risque fait juste avant l’envoi n’a pas validé cet "
                + "ordre. Aucun ordre n’a été envoyé par cette demande.");
        add("CHALLENGE_REFUSED", ACT_FIRST, "Le challenge de ce compte n’autorise pas cet ordre. "
                + "Aucun ordre n’a été envoyé par cette demande.");
        add("EXECUTION_EXPIRED", ACT_FIRST,
                "Le délai de cette exécution est dépassé. Aucun ordre n’a été envoyé par cette demande.");
        add("EXECUTION_ALREADY_EXISTS", CHECK_OUTCOME, "Une exécution existe déjà pour ce plan. "
                + "Aucun nouvel ordre n’a été envoyé. Vérifiez le résultat de la première.");
        add("EXECUTION_FINISHED", CHECK_OUTCOME,
                "Cette exécution est déjà terminée. Aucun nouvel ordre n’a été envoyé. Vérifiez son résultat.");
        add("EXECUTION_NOT_RETRYABLE", CHECK_OUTCOME, "Cette exécution ne peut pas être relancée dans son état actuel. "
                + "Aucun nouvel ordre n’a été envoyé. Vérifiez son résultat.");
        add("RECONCILIATION_REQUIRED", CHECK_OUTCOME, "Le résultat du premier envoi est inconnu. "
                + "Aucun nouvel ordre n’a été envoyé. Vérifiez ce résultat avant de recommencer.");

        add("INVALID_PERIOD", CORRECT_REQUEST, "Le début de la période doit être avant sa fin.");
        add("TRADE_OUTCOME_NOT_FOUND", CORRECT_REQUEST, "Ce résultat de trade est introuvable.");
        add("TRADE_OUTCOME_FORBIDDEN", ACT_FIRST, "Ce résultat de trade concerne un autre compte.");

        // Challenges
        add("CHALLENGE_NOT_STARTED", ACT_FIRST, "Aucun challenge n’est actif sur ce compte.");
        add("CHALLENGE_RESOURCE_NOT_FOUND", CORRECT_REQUEST, "Ce compte ou ce challenge est introuvable.");
        add("CHALLENGE_ALREADY_ACTIVE", ACT_FIRST, "Un challenge est déjà actif sur ce compte.");
        add("CHALLENGE_SETTLEMENT_MISMATCH", ACT_FIRST, "Le type de ce compte ne convient pas à ce challenge.");
        add("CHALLENGE_RISK_DAY_MISMATCH", ACT_FIRST,
                "Le fuseau horaire du compte ne correspond pas à celui de ce challenge.");
        add("CHALLENGE_STARTING_BALANCE_INVALID", ACT_FIRST, "Le solde de départ du compte doit être positif.");
        add("CHALLENGE_CURRENCY_MISMATCH", ACT_FIRST, "Le compte et ce challenge n’utilisent pas la même devise.");
        add("CHALLENGE_CAPITAL_MISMATCH", ACT_FIRST,
                "Le solde de départ du compte n’est pas égal au capital de ce challenge.");
        add("CHALLENGE_POLICY_LESS_STRICT", ACT_FIRST,
                "La politique de risque du compte est moins stricte que celle de ce challenge. "
                        + "Choisissez une politique au moins aussi stricte sur la page Comptes.");
        add("CHALLENGE_START_DATE_REQUIRED", CORRECT_REQUEST,
                "Indiquez la date de début affichée dans votre espace client du fournisseur.");
        add("CHALLENGE_START_DATE_INVALID", CORRECT_REQUEST,
                "La date de début du challenge ne peut pas être dans le futur.");
        add("CHALLENGE_PERIOD_OVER", CORRECT_REQUEST,
                "La durée de ce challenge est déjà terminée à la date indiquée. Vérifiez la date de début.");
        add("CHALLENGE_REQUEST_INVALID", CORRECT_REQUEST, "La demande est incomplète ou n’est pas valide.");
        add("CHALLENGE_CONFIGURATION_UNAVAILABLE", ACT_FIRST, "Les règles de ce challenge sont incomplètes dans Trading OS.");

        // Agents and their accesses
        add("AGENT_NOT_FOUND", CORRECT_REQUEST, "Cet agent ou cet accès est introuvable.");
        add("AGENT_NOT_ACTIVE", ACT_FIRST, "Cet agent n’est plus actif. Seul un agent actif peut recevoir une clé.");
        add("INACTIVE_AGENT", ACT_FIRST, "Cet agent n’est plus actif. Seul un agent actif peut recevoir un accès.");
        add("DUPLICATE_ACTIVE_GRANT", ACT_FIRST, "L’agent a déjà cet accès.");
        add("INVALID_GRANT_REQUEST", CORRECT_REQUEST, "Choisissez une autorisation et ce qu’elle concerne.");
        add("INCOMPATIBLE_PERMISSION", CORRECT_REQUEST, "Cette autorisation ne s’applique pas à ce type de ressource.");
        add("RESOURCE_UNAVAILABLE", RETRY_LATER, "Ce marché n’a pas pu être vérifié.");
        add("INVALID_EXPIRATION", CORRECT_REQUEST, "La date d’expiration doit être dans le futur.");
        add("INVALID_CORRELATION_ID", CORRECT_REQUEST, "L’identifiant technique de la demande est trop long.");
        add("INVALID_RESEARCH_SCOPE", CORRECT_REQUEST, "Choisissez un compte broker pour cette recherche.");
        add("MARKET_OUTSIDE_BROKER_UNIVERSE", ACT_FIRST, "Trading OS ne connaît aucun marché de ce broker.");
        add("UNKNOWN_BROKER_UNIVERSE", ACT_FIRST, "Trading OS ne connaît pas les marchés de ce broker.");

        // Repeated requests
        add("IDEMPOTENCY_KEY_REQUIRED", CORRECT_REQUEST, "La demande n’a pas de clé de répétition.");
        add("IDEMPOTENCY_KEY_INVALID", CORRECT_REQUEST, "La clé de répétition de la demande n’est pas valide.");
        add("IDEMPOTENCY_KEY_REUSED", ACT_FIRST, "Cette clé de répétition a déjà servi pour une autre demande.");
        add("IDEMPOTENCY_KEY_MISMATCH", ACT_FIRST, "La clé de répétition n’est pas celle de cette demande d’exécution.");
        add("IDEMPOTENCY_CONFLICT", ACT_FIRST, "Cette clé de répétition a déjà servi pour une autre demande.");
        add("IDEMPOTENCY_CONFLICT_RETRY", RETRY_LATER,
                "La même demande est arrivée deux fois en même temps. Réessayez dans un instant.");
        // The conflict can come from any stage of an order request, so the outcome must be checked.
        add("DATA_CONFLICT", CHECK_OUTCOME, "Cette demande est en conflit avec des données déjà enregistrées. "
                + "Rechargez la page et vérifiez l’état avant de recommencer.");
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
            return status >= 500 && known.nextStep() != CHECK_OUTCOME ? RETRY_LATER : known.nextStep();
        }
        return switch (status) {
            case 400, 404, 422 -> CORRECT_REQUEST;
            default -> status >= 500 ? RETRY_LATER : ACT_FIRST;
        };
    }

    public static ResponseEntity<ProblemDetail> problem(HttpStatusCode status, String code) {
        return problem(status, code, sentence(code));
    }

    /** With a sentence that holds the values of this refusal. */
    public static ResponseEntity<ProblemDetail> problem(HttpStatusCode status, String code, String sentence) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, sentence);
        problem.setProperty("code", code);
        problem.setProperty("nextStep", nextStep(code, status.value()).name());
        return ResponseEntity.status(status).body(problem);
    }

    /** For the endpoints whose clients already read {@code code} and {@code message}. */
    public static ResponseEntity<Map<String, Object>> body(int status, String code, String message) {
        return body(status, code, message, Map.of());
    }

    public static ResponseEntity<Map<String, Object>> body(int status, String code, String message,
                                                           Map<String, ?> details) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("detail", sentence(code));
        body.put("nextStep", nextStep(code, status).name());
        body.putAll(details);
        return ResponseEntity.status(HttpStatus.valueOf(status)).body(body);
    }
}
