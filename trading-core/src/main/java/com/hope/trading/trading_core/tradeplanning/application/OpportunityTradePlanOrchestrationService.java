package com.hope.trading.trading_core.tradeplanning.application;

import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels.Command;
import com.hope.trading.trading_core.risk.application.TradePlanRiskEvaluationService;
import com.hope.trading.trading_core.tradeplanning.domain.TradePlanningProfile;
import com.hope.trading.trading_core.tradeplanning.infrastructure.MarketIntelligenceTradePlanningClient;
import java.time.Clock;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.UUID;
import feign.FeignException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Public trader-facing orchestration for opportunity-based plan creation
 * (STORY-0023). Trading Core owns identity/ownership/profile decisions and
 * delegates planning to Market Intelligence over its internal API.
 */
@Service
public class OpportunityTradePlanOrchestrationService {
    /** Only the sentence written for the trader (ADR-108), never a technical message. */
    private static final Pattern DOWNSTREAM_SENTENCE =
            Pattern.compile("\\\"detail\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"");
    private final AccountRepository accounts;
    private final TradePlanningProfileService profiles;
    private final MarketIntelligenceTradePlanningClient marketIntelligence;
    private final TradePlanRiskEvaluationService risk;
    private final Clock clock;

    public OpportunityTradePlanOrchestrationService(
            AccountRepository accounts, TradePlanningProfileService profiles,
            MarketIntelligenceTradePlanningClient marketIntelligence,
            TradePlanRiskEvaluationService risk, Clock clock) {
        this.accounts = accounts;
        this.profiles = profiles;
        this.marketIntelligence = marketIntelligence;
        this.risk = risk;
        this.clock = clock;
    }

    public Response createFromOpportunity(
            UUID actorId, UUID opportunityId, long opportunityVersion,
            UUID accountId, String idempotencyKey) {
        var account = accounts.findById(accountId)
                .orElseThrow(() -> failure(HttpStatus.NOT_FOUND,
                        "ACCOUNT_NOT_FOUND", "Trading account does not exist"));
        if (account.getUser() == null || !actorId.equals(account.getUser().getUserId())) {
            throw failure(HttpStatus.FORBIDDEN,
                    "ACCOUNT_FORBIDDEN", "Trading account does not belong to the authenticated user");
        }
        TradePlanningProfile profile = profiles.effective(actorId, accountId);
        if (!profile.riskBudget().currency().equalsIgnoreCase(account.getBaseCurrency())) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY,
                    "PROFILE_CURRENCY_MISMATCH",
                    "Effective trading profile currency must match the account base currency");
        }
        var context = context(actorId, accountId, account.getBaseCurrency(), profile);
        try {
            var response = marketIntelligence.generateFromOpportunity(
                    opportunityId, idempotencyKey,
                    new MarketIntelligenceTradePlanningClient.Request(
                            actorId, accountId, opportunityVersion, context));
            boolean retryRejectedPreflight = response.reused()
                    && risk.hasRejectedPreflight(actorId, response.tradePlanId(),
                    response.tradePlanVersion(), accountId);
            if (!response.reused() || retryRejectedPreflight) {
                var preflight = risk.preflight(new Command(actorId, response.tradePlanId(),
                        response.tradePlanVersion(), accountId, preflightKey(idempotencyKey), clock.instant()));
                if (!preflight.approved()) {
                    boolean unavailable = "CONTEXT_UNAVAILABLE".equals(preflight.status());
                    String message = unavailable
                            ? "Risk context is currently unavailable"
                            : "Risk feasibility check rejected the Trade Plan";
                    throw new AnalysisTradePlanGenerationException(
                            unavailable ? "RISK_PREFLIGHT_UNAVAILABLE" : "RISK_PREFLIGHT_REJECTED", message,
                            unavailable ? HttpStatus.SERVICE_UNAVAILABLE.value() : HttpStatus.UNPROCESSABLE_ENTITY.value(),
                            Map.of("reasons", preflight.reasons(), "warnings", preflight.warnings(),
                                    "metrics", preflight.metrics(), "retryable", true));
                }
            }
            return new Response(response.tradePlanId(), response.tradePlanVersion(), response.reused());
        } catch (FeignException exception) {
            throw translate(exception);
        }
    }

    public Response createFromOpportunity(
            UUID actorId, UUID opportunityId, UUID accountId, String idempotencyKey) {
        return createFromOpportunity(actorId, opportunityId, 1, accountId, idempotencyKey);
    }

    public MarketIntelligenceTradePlanningClient.PlanTransport decide(
            UUID actorId, UUID planId, long version, String decision) {
        try {
            return marketIntelligence.decide(
                    planId, version,
                    new MarketIntelligenceTradePlanningClient.DecisionRequest(actorId, decision));
        } catch (FeignException exception) {
            throw translate(exception);
        }
    }

    public MarketIntelligenceTradePlanningClient.PlanTransport load(
            UUID actorId, UUID planId, long version) {
        try {
            return marketIntelligence.load(planId, version, actorId);
        } catch (FeignException exception) {
            throw translate(exception);
        }
    }

    private MarketIntelligenceTradePlanningClient.Context context(
            UUID actorId, UUID accountId, String accountCurrency, TradePlanningProfile profile) {
        var budget = profile.riskBudget();
        var preferences = profile.preferences();
        return new MarketIntelligenceTradePlanningClient.Context(
                UUID.randomUUID(), 1, clock.instant(), actorId, accountId, accountCurrency,
                new MarketIntelligenceTradePlanningClient.RiskBudget(
                        budget.amount(), budget.currency(), budget.sourceId(), budget.sourceVersion()),
                new MarketIntelligenceTradePlanningClient.Preferences(
                        preferences.id(), preferences.version(), preferences.entryType().name(),
                        preferences.stopStrategy().name(), preferences.stopDistancePercent(),
                        preferences.targetStrategy().name(), preferences.targetRiskMultiple(),
                        preferences.horizon().name(), preferences.validity()));
    }

    private AnalysisTradePlanGenerationException translate(FeignException exception) {
        int status = exception.status() > 0
                ? exception.status() : HttpStatus.SERVICE_UNAVAILABLE.value();
        String downstreamReason = downstreamReason(exception);
        Map<String, Object> details = downstreamReason == null
                ? Map.of()
                : Map.of("downstreamReason", downstreamReason);
        return failure(HttpStatus.valueOf(status), "MARKET_INTELLIGENCE_REJECTED",
                "Market Intelligence rejected the Trade Plan operation", details);
    }

    private AnalysisTradePlanGenerationException failure(
            HttpStatus status, String code, String message) {
        return new AnalysisTradePlanGenerationException(code, message, status.value());
    }

    private AnalysisTradePlanGenerationException failure(
            HttpStatus status, String code, String message, Map<String, Object> details) {
        return new AnalysisTradePlanGenerationException(code, message, status.value(), details);
    }

    private String downstreamReason(FeignException exception) {
        String body = exception.contentUTF8();
        if (body == null || body.isBlank()) return null;
        Matcher matcher = DOWNSTREAM_SENTENCE.matcher(body);
        return matcher.find() ? matcher.group(1) : null;
    }

    private String preflightKey(String idempotencyKey) {
        String suffix = ":risk-preflight:" + clock.millis();
        if (idempotencyKey.length() + suffix.length() <= 160) return idempotencyKey + suffix;
        return idempotencyKey.substring(0, 160 - suffix.length()) + suffix;
    }

    public record Response(UUID tradePlanId, long tradePlanVersion, boolean reused) { }
}
