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
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.security.AgentPrincipal;
import com.hope.trading.trading_core.shared.domain.model.InstrumentFinancialContract;
import com.hope.trading.trading_core.shared.domain.model.EntryPriceLimit;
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
import com.hope.trading.trading_core.tradereview.IdeaClient;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Creates a proposed plan an agent prepared for the trader (ADR-105). Trading OS reads the price and
 * calculates the planned risk. A proposal has no effect until the trader decides on it.
 */
@Service
public class AgentPlanPreparationService {
    private final AgentPlanPreparationRepository preparations;
    private final AgentAuthorizationService authorization;
    private final AgentIdentityRepository agents;
    private final BrokerAccountRepository brokerAccounts;
    private final AccountRepository accounts;
    private final PlanCalculator calculator;
    private final ManualTradePlanOrchestrationService manualPlans;
    private final OpportunityTradePlanOrchestrationService plans;
    private final IdeaClient ideas;
    private final ObjectMapper mapper;
    private final Clock clock;

    public AgentPlanPreparationService(
            AgentPlanPreparationRepository preparations, AgentAuthorizationService authorization,
            AgentIdentityRepository agents, BrokerAccountRepository brokerAccounts, AccountRepository accounts,
            PlanCalculator calculator, ManualTradePlanOrchestrationService manualPlans,
            OpportunityTradePlanOrchestrationService plans, IdeaClient ideas, ObjectMapper mapper, Clock clock) {
        this.preparations = preparations;
        this.authorization = authorization;
        this.agents = agents;
        this.brokerAccounts = brokerAccounts;
        this.accounts = accounts;
        this.calculator = calculator;
        this.manualPlans = manualPlans;
        this.plans = plans;
        this.ideas = ideas;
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

        requireOpenIdea(request, agent.ownerUserId());
        Calculated calculated = calculate(request, account, agent.ownerUserId());
        UUID id = UUID.randomUUID();
        AgentPlanPreparationEntity preparation;
        try {
            preparation = preparations.saveAndFlush(new AgentPlanPreparationEntity(id,
                    expectedPlanId(agent.ownerUserId(), account.getAccountId(), id), agent.agentId(),
                    agent.credentialId(), grantId, agent.ownerUserId(), request.brokerAccountId(),
                    account.getAccountId(), idempotencyKey, digest, calculated.referencePrice(),
                    calculated.monetaryRisk(), request.riskAmount(), calculated.quantity(), request.ideaId(), clock.instant()));
        } catch (DataIntegrityViolationException sameKey) {
            throw failure(409, "PLAN_PREPARATION_IN_PROGRESS");
        }
        create(agent, request, preparation, false);
        return stored(agent, account, preparation);
    }

    public Optional<PreparationRecord> recordOf(UUID ownerId, UUID planId) {
        return preparations.findFirstByOwnerUserIdAndTradePlanId(ownerId, planId)
                .map(preparation -> new PreparationRecord(agents.findById(preparation.agentId())
                        .map(AgentIdentity::displayName).orElse(null), preparation.createdAt(),
                        preparation.referencePrice().stripTrailingZeros().toPlainString()));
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
                    distinct(request.managementRules()), plain(request.entryPriceLimit())), planKey(preparation.id()));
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
        PlanCalculator.requireEntry(request.entryType(), request.entryPrice());
        PlanCalculator.Terms terms = calculator.terms(request.marketId());
        if (request.quantity() != null) requireAllowedQuantity(terms.contract(), request.quantity());
        PlanCalculator.Measure measure =
                calculator.measure(terms, request.direction(), request.entryPrice(), account.getBaseCurrency());
        requireCoherentPrices(request, measure);
        BigDecimal quantity = request.quantity() != null ? request.quantity()
                : measure.sizing(request.stopLoss()).quantityFor(request.riskAmount(),
                calculator.limits(account.getAccountId(), ownerId));
        return new Calculated(measure.entryPrice(), quantity, measure.plannedRisk(quantity, request.stopLoss()));
    }

    /** The idea comes before its result: a finished one can no longer be given to a plan. */
    private void requireOpenIdea(Request request, UUID ownerId) {
        if (request.ideaId() == null) return;
        List<IdeaClient.Idea> found;
        try {
            found = ideas.find(ownerId, List.of(request.ideaId()));
        } catch (RuntimeException unavailable) {
            throw failure(503, "IDEA_UNAVAILABLE");
        }
        IdeaClient.Idea idea = found.stream().findFirst().orElseThrow(() -> failure(422, "IDEA_NOT_FOUND"));
        if (!request.marketId().equals(idea.marketId()) || !request.direction().name().equals(idea.direction())) {
            throw failure(422, "IDEA_DOES_NOT_MATCH_PLAN");
        }
        if (idea.outcome() != null || !clock.instant().isBefore(idea.endsAt())) throw failure(422, "IDEA_ENDED");
    }

    private static void requireAllowedQuantity(InstrumentFinancialContract contract, BigDecimal quantity) {
        if (quantity.compareTo(contract.minimumQuantity()) < 0
                || quantity.remainder(contract.quantityIncrement()).signum() != 0) {
            throw failure(422, "QUANTITY_NOT_ALLOWED");
        }
    }

    private static void requireCoherentPrices(Request request, PlanCalculator.Measure measure) {
        measure.requireStopSide(request.stopLoss());
        BigDecimal allocated = BigDecimal.ZERO;
        for (Target target : request.takeProfits()) {
            measure.requireTargetSide(target.price());
            allocated = allocated.add(target.allocationPercent());
        }
        if (allocated.compareTo(BigDecimal.valueOf(100)) > 0) throw failure(422, "TAKE_PROFIT_ALLOCATION_INVALID");
        EntryPriceLimit.problem(request.entryPriceLimit(), request.entryType() == EntryType.MARKET,
                request.direction() == Direction.LONG, measure.entryPrice(),
                request.takeProfits().stream().map(Target::price).toList()).ifPresent(code -> {
            throw failure(422, code);
        });
        if (request.entryPriceLimit() != null) measure.requirePrecision(request.entryPriceLimit());
        measure.requirePrecision(measure.entryPrice());
        measure.requirePrecision(request.stopLoss());
        request.takeProfits().forEach(target -> measure.requirePrecision(target.price()));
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
                text(preparation.riskAmount()), text(plan.entryPriceLimit()));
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
