package com.hope.trading.trading_core.tradeplanning.application;

import com.hope.trading.trading_core.shared.domain.model.EntryPriceLimit;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.tradeplanning.api.ManualTradePlanRequest;
import com.hope.trading.trading_core.tradeplanning.domain.TradePlanningProfile;
import com.hope.trading.trading_core.tradeplanning.infrastructure.MarketIntelligenceTradePlanningClient;
import com.hope.trading.trading_core.market_data.service.MarketService;
import feign.FeignException;
import java.time.Clock;
import java.time.Duration;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public final class ManualTradePlanOrchestrationService {
    private static final Duration MARKET_STATE_MAX_AGE = Duration.ofSeconds(30);
    private final AccountRepository accounts;
    private final TradePlanningProfileService profiles;
    private final MarketService markets;
    private final MarketIntelligenceTradePlanningClient marketIntelligence;
    private final Clock clock;

    public ManualTradePlanOrchestrationService(
            AccountRepository accounts, TradePlanningProfileService profiles,
            MarketService markets, MarketIntelligenceTradePlanningClient marketIntelligence, Clock clock) {
        this.accounts = accounts;
        this.profiles = profiles;
        this.markets = markets;
        this.marketIntelligence = marketIntelligence;
        this.clock = clock;
    }

    public Response create(UUID actorId, ManualTradePlanRequest request, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw failure(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_REQUIRED",
                    "Idempotency-Key is required");
        }
        if (idempotencyKey.length() > 200) {
            throw failure(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_INVALID",
                    "Idempotency-Key must not exceed 200 characters");
        }
        var account = accounts.findById(request.accountId())
                .orElseThrow(() -> failure(HttpStatus.NOT_FOUND,
                        "ACCOUNT_NOT_FOUND", "Trading account does not exist"));
        if (account.getUser() == null || !actorId.equals(account.getUser().getUserId())) {
            throw failure(HttpStatus.FORBIDDEN,
                    "ACCOUNT_FORBIDDEN", "Trading account does not belong to the authenticated user");
        }
        var market = markets.findAll().stream()
                .filter(candidate -> request.marketId().equals(candidate.getMarketId()))
                .findFirst()
                .orElseThrow(() -> failure(HttpStatus.NOT_FOUND,
                        "MARKET_NOT_FOUND", "Market does not exist"));
        if (!isCurrentlyTradable(market.getMarketState())) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY,
                    "MARKET_NOT_TRADABLE", "Market is not currently tradable");
        }
        TradePlanningProfile profile = profiles.effective(actorId, request.accountId());
        if (!profile.riskBudget().currency().equalsIgnoreCase(account.getBaseCurrency())) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY,
                    "PROFILE_CURRENCY_MISMATCH",
                    "Effective trading profile currency must match the account base currency");
        }
        String entryType = request.entryType().trim().toUpperCase();
        if (!entryType.equals("MARKET") && !entryType.equals("LIMIT")) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY,
                    "UNSUPPORTED_ENTRY_TYPE", "Only MARKET and LIMIT entries are supported");
        }
        String direction = request.direction().trim().toUpperCase();
        if (!direction.equals("LONG") && !direction.equals("SHORT")) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY,
                    "INVALID_DIRECTION", "Only LONG and SHORT directions are supported");
        }
        if (entryType.equals("LIMIT")
                && (request.entryPrice() == null || request.entryPrice().signum() <= 0)) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY,
                    "ENTRY_PRICE_REQUIRED", "LIMIT entries require a positive entry price");
        }
        if (entryType.equals("MARKET") && request.entryPrice() != null) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY,
                    "MARKET_ENTRY_PRICE_FORBIDDEN", "MARKET entries must not provide a limit price");
        }
        EntryPriceLimit.problem(request.entryPriceLimit(), entryType.equals("MARKET"), direction.equals("LONG"),
                request.referencePrice(), request.takeProfits().stream()
                        .map(ManualTradePlanRequest.TakeProfit::price).toList()).ifPresent(code -> {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY, code, "The entry price limit does not fit the plan");
        });
        if (request.stopLoss() != null && (request.stopRationale() == null || request.stopRationale().isBlank())) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY,
                    "STOP_RATIONALE_REQUIRED", "A stop rationale is required when a stop-loss is provided");
        }
        if (market.getProvider() == null || market.getProductType() == null) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY,
                    "INSTRUMENT_PRODUCT_IDENTITY_UNAVAILABLE",
                    "Market product identity is unavailable");
        }
        var context = context(actorId, request.accountId(), account.getBaseCurrency(), profile);
        BigDecimal notional = request.quantity().multiply(
                entryType.equals("LIMIT") ? request.entryPrice() : request.referencePrice());
        if (notional.signum() <= 0) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY,
                    "NOTIONAL_INVALID", "Manual Trade Plan notional must be positive");
        }
        try {
            var response = marketIntelligence.createManual(
                    idempotencyKey,
                    new MarketIntelligenceTradePlanningClient.ManualRequest(
                            actorId, request.accountId(), context, market.getSymbol(), direction, entryType,
                            market.getProvider().name(), market.getProductType().name(),
                            request.entryPrice(), request.referencePrice(), request.stopLoss(),
                            request.stopRationale(), request.takeProfits().stream()
                                    .map(value -> new MarketIntelligenceTradePlanningClient.TakeProfit(
                                            value.price(), value.allocationPercent())).toList(),
                            request.quantity(), notional, request.monetaryRisk(),
                            clock.instant().plus(profile.preferences().validity()), "PROFILE_VALIDITY", request.thesis(),
                            request.confirmationConditions(), request.invalidationConditions(),
                            request.managementRules() == null ? java.util.Set.of() : request.managementRules(),
                            request.entryPriceLimit()));
            return new Response(response.id(), response.version());
        } catch (FeignException exception) {
            int status = exception.status() > 0 ? exception.status() : HttpStatus.SERVICE_UNAVAILABLE.value();
            if (status == HttpStatus.CONFLICT.value()) {
                throw failure(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                        "Idempotency-Key is already bound to another manual Trade Plan request");
            }
            throw failure(HttpStatus.valueOf(status), "MARKET_INTELLIGENCE_REJECTED",
                    "Market Intelligence could not create the manual Trade Plan");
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

    private boolean isCurrentlyTradable(com.hope.trading.trading_core.market_data.dto.MarketState state) {
        return state != null
                && state.isTradable()
                && state.getTradingStatus() == com.hope.trading.trading_core.market_data.helper.TradingStatus.OPEN
                && state.getLastUpdated() != null
                && !state.getLastUpdated().isBefore(clock.instant().minus(MARKET_STATE_MAX_AGE));
    }

    private ManualTradePlanException failure(HttpStatus status, String code, String message) {
        return new ManualTradePlanException(code, message, status.value());
    }

    public record Response(UUID tradePlanId, long tradePlanVersion) { }
}
