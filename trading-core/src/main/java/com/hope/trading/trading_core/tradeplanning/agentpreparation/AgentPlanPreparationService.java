package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.trading_core.agent.application.AgentAuthorizationService;
import com.hope.trading.trading_core.agent.model.AgentIdentity;
import com.hope.trading.trading_core.agent.model.AgentPermission;
import com.hope.trading.trading_core.agent.model.AgentResourceType;
import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.agent.repository.AgentIdentityRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.market_data.dto.MarketResponse;
import com.hope.trading.trading_core.market_data.service.InstrumentFinancialContractMapper;
import com.hope.trading.trading_core.market_data.service.MarketService;
import com.hope.trading.trading_core.market_data.valuation.MarketValuationPort;
import com.hope.trading.trading_core.market_data.valuation.ReadOnlyMarketValuationPort;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.CfdRiskProjectionService;
import com.hope.trading.trading_core.risk.application.PositionLimitsService;
import com.hope.trading.trading_core.risk.application.RiskEvaluationException;
import com.hope.trading.trading_core.security.AgentPrincipal;
import com.hope.trading.trading_core.shared.domain.model.InstrumentFinancialContract;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.Direction;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.EntryType;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.PreparationRecord;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.Prepared;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.Request;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.Target;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationEntity.Status;
import com.hope.trading.trading_core.tradeplanning.api.ManualTradePlanRequest;
import com.hope.trading.trading_core.tradeplanning.application.AnalysisTradePlanGenerationException;
import com.hope.trading.trading_core.tradeplanning.application.ManualTradePlanException;
import com.hope.trading.trading_core.tradeplanning.application.ManualTradePlanOrchestrationService;
import com.hope.trading.trading_core.tradeplanning.application.OpportunityTradePlanOrchestrationService;
import com.hope.trading.trading_core.tradeplanning.infrastructure.MarketIntelligenceTradePlanningClient.PlanTransport;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Creates a proposed plan an agent prepared for the trader (ADR-105). Trading OS reads the price and
 * calculates the planned risk. A proposal has no effect until the trader decides on it.
 */
@Service
public class AgentPlanPreparationService {
    private static final String PROPOSED = "proposed";

    private final AgentPlanPreparationRepository preparations;
    private final AgentAuthorizationService authorization;
    private final AgentIdentityRepository agents;
    private final BrokerAccountRepository brokerAccounts;
    private final AccountRepository accounts;
    private final MarketService markets;
    private final InstrumentFinancialContractMapper contracts;
    private final ReadOnlyMarketValuationPort valuation;
    private final MarketValuationPort priceAcquisition;
    private final CfdRiskProjectionService cfdRisk;
    private final PositionLimitsService positionLimits;
    private final ManualTradePlanOrchestrationService manualPlans;
    private final OpportunityTradePlanOrchestrationService plans;
    private final ObjectMapper mapper;
    private final Clock clock;

    public AgentPlanPreparationService(
            AgentPlanPreparationRepository preparations, AgentAuthorizationService authorization,
            AgentIdentityRepository agents, BrokerAccountRepository brokerAccounts, AccountRepository accounts,
            MarketService markets, InstrumentFinancialContractMapper contracts, ReadOnlyMarketValuationPort valuation,
            MarketValuationPort priceAcquisition, CfdRiskProjectionService cfdRisk, PositionLimitsService positionLimits,
            ManualTradePlanOrchestrationService manualPlans,
            OpportunityTradePlanOrchestrationService plans, ObjectMapper mapper, Clock clock) {
        this.preparations = preparations;
        this.authorization = authorization;
        this.agents = agents;
        this.brokerAccounts = brokerAccounts;
        this.accounts = accounts;
        this.markets = markets;
        this.contracts = contracts;
        this.valuation = valuation;
        this.priceAcquisition = priceAcquisition;
        this.cfdRisk = cfdRisk;
        this.positionLimits = positionLimits;
        this.manualPlans = manualPlans;
        this.plans = plans;
        this.mapper = mapper;
        this.clock = clock;
    }

    public Prepared prepare(AgentPrincipal agent, Request request, String idempotencyKey, String correlationId) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 200) {
            throw failure(400, "IDEMPOTENCY_KEY_INVALID");
        }
        UUID grantId = authorize(agent, request.brokerAccountId(), correlationId);
        Account account = brokerAccounts.findByIdAndOwnerId(request.brokerAccountId(), agent.ownerUserId())
                .flatMap(brokerAccount -> accounts.findByBrokerAccountId(brokerAccount.id()))
                .orElseThrow(() -> failure(403, "PLAN_PREPARATION_NOT_AUTHORIZED"));
        String digest = digest(request);

        var earlier = preparations.findByAgentIdAndIdempotencyKey(agent.agentId(), idempotencyKey);
        if (earlier.isPresent()) {
            AgentPlanPreparationEntity known = earlier.get();
            if (!known.requestDigest().equals(digest)) throw failure(409, "IDEMPOTENCY_CONFLICT");
            if (known.status() == Status.REFUSED) throw failure(409, "PLAN_PREPARATION_ALREADY_REFUSED");
            // An unconfirmed creation is repeated with the same price, quantity and risk, so it finds the same plan.
            if (known.status() == Status.CREATING) create(agent, request, known, true);
            return stored(agent, account, known);
        }

        Calculated calculated = calculate(request, account, agent.ownerUserId());
        UUID id = UUID.randomUUID();
        AgentPlanPreparationEntity preparation;
        try {
            preparation = preparations.saveAndFlush(new AgentPlanPreparationEntity(id,
                    expectedPlanId(agent.ownerUserId(), account.getAccountId(), id), agent.agentId(),
                    agent.credentialId(), grantId, agent.ownerUserId(), request.brokerAccountId(),
                    account.getAccountId(), idempotencyKey, digest, calculated.referencePrice(),
                    calculated.monetaryRisk(), request.riskAmount(), calculated.quantity(), clock.instant()));
        } catch (DataIntegrityViolationException sameKey) {
            throw failure(409, "PLAN_PREPARATION_IN_PROGRESS");
        }
        create(agent, request, preparation, false);
        return stored(agent, account, preparation);
    }

    public Optional<PreparationRecord> recordOf(UUID ownerId, UUID planId) {
        return preparations.findFirstByOwnerUserIdAndTradePlanId(ownerId, planId)
                .map(preparation -> new PreparationRecord(agents.findById(preparation.agentId())
                        .map(AgentIdentity::displayName).orElse(null), preparation.createdAt()));
    }

    private void create(AgentPrincipal agent, Request request, AgentPlanPreparationEntity preparation, boolean retry) {
        ManualTradePlanOrchestrationService.Response plan;
        try {
            plan = manualPlans.create(agent.ownerUserId(), new ManualTradePlanRequest(
                    preparation.tradingAccountId(), request.marketId(), request.direction().name(),
                    request.entryType().name(), plain(request.entryPrice()), plain(preparation.referencePrice()),
                    plain(request.stopLoss()), request.stopRationale(),
                    request.takeProfits().stream().map(target -> new ManualTradePlanRequest.TakeProfit(
                            plain(target.price()), plain(target.allocationPercent()))).toList(),
                    plain(preparation.quantity() == null ? request.quantity() : preparation.quantity()),
                    plain(preparation.monetaryRisk()), request.thesis(),
                    distinct(request.confirmationConditions()), distinct(request.invalidationConditions()),
                    distinct(request.managementRules())), planKey(preparation.id()));
        } catch (ManualTradePlanException refusal) {
            if (refusal.status() >= 500) throw failure(503, "PLAN_CREATION_OUTCOME_UNKNOWN");
            // After an unconfirmed attempt, the plan may exist: a refusal now does not prove the contrary.
            if (!retry) {
                preparation.refused();
                preparations.save(preparation);
            }
            throw failure(refusal.status(), refusal.code());
        }
        preparation.created(plan.tradePlanId(), plan.tradePlanVersion());
        preparations.save(preparation);
    }

    private record Calculated(BigDecimal referencePrice, BigDecimal quantity, BigDecimal monetaryRisk) {
    }

    private Calculated calculate(Request request, Account account, UUID ownerId) {
        if ((request.quantity() == null) == (request.riskAmount() == null)) {
            throw failure(422, "QUANTITY_OR_RISK_AMOUNT_REQUIRED");
        }
        if (request.entryType() == EntryType.LIMIT && request.entryPrice() == null) {
            throw failure(422, "ENTRY_PRICE_REQUIRED");
        }
        if (request.entryType() == EntryType.MARKET && request.entryPrice() != null) {
            throw failure(422, "MARKET_ENTRY_PRICE_FORBIDDEN");
        }
        MarketResponse market = market(request.marketId());
        InstrumentFinancialContract contract = contract(market);
        if (request.quantity() != null) requireAllowedQuantity(contract, request.quantity());
        MarketValuationPort.Snapshot snapshot = snapshot(request, account, market);
        MarketValuationPort.Fact price = recentPrice(snapshot)
                .orElseThrow(() -> failure(422, "RECENT_PRICE_UNAVAILABLE"));
        // A limit order is measured from its own price, a market order from the current one.
        BigDecimal reference = request.entryPrice() == null ? price.sourcePrice() : request.entryPrice();
        requireCoherentPrices(request, contract, reference);
        Function<BigDecimal, CfdRiskProjectionService.Proposed> projection = quantity -> {
            try {
                return cfdRisk.projectProposed(contract,
                        request.direction() == Direction.LONG ? quantity : quantity.negate(), request.entryPrice(),
                        request.stopLoss(), null, price, snapshot.sourceVersion(), account.getBaseCurrency());
            } catch (IllegalArgumentException incomplete) {
                throw failure(422, "PLANNED_RISK_UNAVAILABLE");
            }
        };
        BigDecimal quantity = request.quantity() != null ? request.quantity()
                : new RiskAmountSizing(contract, projection.apply(RiskAmountSizing.smallestQuantity(contract)),
                account.getBaseCurrency()).quantityFor(request.riskAmount(), limits(account, ownerId));
        // Rounded up, so that the trader never reads less than the calculated loss.
        return new Calculated(reference, quantity,
                projection.apply(quantity).stopRisk().amount().setScale(2, RoundingMode.CEILING));
    }

    private PositionLimitsService.PositionLimits limits(Account account, UUID ownerId) {
        try {
            return positionLimits.of(account.getAccountId(), ownerId);
        } catch (RiskEvaluationException unavailable) {
            throw failure(unavailable.status(), unavailable.code());
        }
    }

    private MarketResponse market(UUID marketId) {
        List<MarketResponse> known;
        try {
            known = markets.findAll();
        } catch (RuntimeException unavailable) {
            throw failure(503, "MARKET_DATA_UNAVAILABLE");
        }
        MarketResponse market = known.stream().filter(candidate -> marketId.equals(candidate.getMarketId()))
                .findFirst().orElseThrow(() -> failure(404, "MARKET_NOT_FOUND"));
        if (market.getProductType() != InstrumentProductType.CFD || market.getProvider() == null) {
            throw failure(422, "MARKET_NOT_SUPPORTED");
        }
        if (market.getMarketState() == null || !market.getMarketState().isTradable()) {
            throw failure(422, "MARKET_NOT_TRADABLE");
        }
        return market;
    }

    private InstrumentFinancialContract contract(MarketResponse market) {
        try {
            return contracts.fromMarket(market);
        } catch (IllegalStateException | IllegalArgumentException | NullPointerException incomplete) {
            throw failure(422, "MARKET_CONTRACT_UNAVAILABLE");
        }
    }

    /**
     * Reads the prices Trading OS already has. Without a recent one, for example after a restart, it asks the
     * provider once, with the same age limit and deadline as the official risk evaluation.
     */
    private MarketValuationPort.Snapshot snapshot(Request request, Account account, MarketResponse market) {
        List<MarketValuationPort.Instrument> instruments = List.of(new MarketValuationPort.Instrument(PROPOSED,
                market.getSymbol(), request.direction() == Direction.LONG
                ? MarketValuationPort.PriceUse.CONSERVATIVE_BUY : MarketValuationPort.PriceUse.CONSERVATIVE_SELL,
                market.getProvider().name(), market.getProductType().name()));
        MarketValuationPort.Snapshot known;
        try {
            known = valuation.valueReadOnly(account.getBaseCurrency(), clock.instant(), instruments, List.of(),
                    MarketValuationPort.FreshnessRequirement.t0());
        } catch (RuntimeException unavailable) {
            throw failure(503, "MARKET_DATA_UNAVAILABLE");
        }
        if (recentPrice(known).isPresent()) return known;
        try {
            return priceAcquisition.value(account.getBaseCurrency(), clock.instant(), instruments, List.of(),
                    MarketValuationPort.FreshnessRequirement.t0());
        } catch (RuntimeException notAcquired) {
            throw failure(422, "RECENT_PRICE_UNAVAILABLE");
        }
    }

    private static Optional<MarketValuationPort.Fact> recentPrice(MarketValuationPort.Snapshot snapshot) {
        return snapshot.facts().stream().filter(fact -> PROPOSED.equals(fact.id())
                && "AVAILABLE".equals(fact.status()) && fact.sourcePrice() != null).findFirst();
    }

    private static void requireAllowedQuantity(InstrumentFinancialContract contract, BigDecimal quantity) {
        if (quantity.compareTo(contract.minimumQuantity()) < 0
                || quantity.remainder(contract.quantityIncrement()).signum() != 0) {
            throw failure(422, "QUANTITY_NOT_ALLOWED");
        }
    }

    private static void requireCoherentPrices(Request request, InstrumentFinancialContract contract,
                                              BigDecimal reference) {
        int gainSide = request.direction() == Direction.LONG ? 1 : -1;
        if (request.stopLoss().compareTo(reference) != -gainSide) throw failure(422, "STOP_LOSS_ON_WRONG_SIDE");
        BigDecimal allocated = BigDecimal.ZERO;
        for (Target target : request.takeProfits()) {
            if (target.price().compareTo(reference) != gainSide) throw failure(422, "TAKE_PROFIT_ON_WRONG_SIDE");
            allocated = allocated.add(target.allocationPercent());
        }
        if (allocated.compareTo(BigDecimal.valueOf(100)) > 0) throw failure(422, "TAKE_PROFIT_ALLOCATION_INVALID");
        boolean tooPrecise = Stream.concat(
                        Stream.of(reference, request.stopLoss()),
                        request.takeProfits().stream().map(Target::price))
                .anyMatch(price -> price.stripTrailingZeros().scale() > contract.pricePrecision());
        if (tooPrecise) throw failure(422, "PRICE_PRECISION_NOT_ALLOWED");
    }

    private Prepared stored(AgentPrincipal agent, Account account, AgentPlanPreparationEntity preparation) {
        PlanTransport plan;
        try {
            plan = plans.load(agent.ownerUserId(), preparation.tradePlanId(), preparation.tradePlanVersion());
        } catch (AnalysisTradePlanGenerationException unavailable) {
            throw failure(503, "TRADE_PLAN_UNAVAILABLE");
        }
        return new Prepared(plan.id(), plan.version(), plan.instrument(), plan.instrumentProductType(),
                plan.direction(), plan.entryType(), text(plan.entryPrice()), text(preparation.referencePrice()),
                text(plan.quantity()), text(plan.stopLoss()),
                plan.takeProfits() == null ? List.of()
                        : plan.takeProfits().stream().map(AgentPlanPreparationService::text).toList(),
                text(plan.monetaryRisk()), text(plan.riskReward()), account.getBaseCurrency(), plan.expiresAt(),
                text(preparation.riskAmount()));
    }

    private UUID authorize(AgentPrincipal agent, UUID brokerAccountId, String correlationId) {
        var decision = authorization.authorize(agent.agentId(), AgentPermission.PLANS_CREATE,
                AgentResourceType.BROKER_ACCOUNT, brokerAccountId, correlationId);
        if (!decision.allowed()) throw failure(403, "PLAN_PREPARATION_NOT_AUTHORIZED");
        return decision.grantId();
    }

    private static String planKey(UUID preparationId) {
        return "agent-plan:" + preparationId;
    }

    /** The identifier Market Intelligence derives for a manual plan from the owner, the account and the key. */
    static UUID expectedPlanId(UUID ownerId, UUID tradingAccountId, UUID preparationId) {
        return UUID.nameUUIDFromBytes((ownerId + ":" + tradingAccountId + ":" + planKey(preparationId))
                .getBytes(StandardCharsets.UTF_8));
    }

    private String digest(Request request) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(request)));
        } catch (JsonProcessingException | NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("The plan request could not be digested", impossible);
        }
    }

    private static Set<String> distinct(List<String> values) {
        return values == null ? Set.of() : new LinkedHashSet<>(values);
    }

    /** The same number always has the same digits, so that a repeated creation is recognized. */
    private static BigDecimal plain(BigDecimal value) {
        return value == null ? null : new BigDecimal(text(value));
    }

    private static String text(BigDecimal value) {
        if (value == null) return null;
        return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
    }

    private static AgentOperationException failure(int status, String code) {
        return new AgentOperationException(status, code);
    }
}
