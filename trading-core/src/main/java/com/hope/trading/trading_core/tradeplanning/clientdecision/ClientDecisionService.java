package com.hope.trading.trading_core.tradeplanning.clientdecision;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.trading_core.agent.application.AgentAuthorizationService;
import com.hope.trading.trading_core.agent.model.AgentIdentity;
import com.hope.trading.trading_core.agent.model.AgentPermission;
import com.hope.trading.trading_core.agent.model.AgentResourceType;
import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.agent.repository.AgentIdentityRepository;
import com.hope.trading.trading_core.api.NextStep;
import com.hope.trading.trading_core.broker.synchronization.AccountFactsRefreshService;
import com.hope.trading.trading_core.broker.synchronization.BrokerRefusal;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.repository.UserRepository;
import com.hope.trading.trading_core.risk.application.RiskEvaluationException;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels;
import com.hope.trading.trading_core.risk.application.TradePlanRiskEvaluationService;
import com.hope.trading.trading_core.security.AgentPrincipal;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationService;
import com.hope.trading.trading_core.tradeplanning.application.AnalysisTradePlanGenerationException;
import com.hope.trading.trading_core.tradeplanning.application.OpportunityTradePlanOrchestrationService;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionDtos.Content;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionDtos.DecisionRecord;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionDtos.Form;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionDtos.Reason;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionDtos.Result;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionDtos.Risk;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionEntity.Decision;
import com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionEntity.Status;
import com.hope.trading.trading_core.tradeplanning.infrastructure.MarketIntelligenceTradePlanningClient.PlanTransport;
import feign.FeignException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Records a plan decision the trader confirmed in a form of an agent's client (ADR-104). It
 * accepts or rejects one plan and evaluates its risk. It never creates or authorizes an execution.
 */
@Service
public class ClientDecisionService {
    static final Duration ANSWER_TIME = Duration.ofMinutes(4);
    private static final Logger log = LoggerFactory.getLogger(ClientDecisionService.class);

    private final ClientDecisionRepository forms;
    private final AgentAuthorizationService authorization;
    private final AgentIdentityRepository agents;
    private final BrokerAccountRepository brokerAccounts;
    private final AccountRepository accounts;
    private final UserRepository users;
    private final OpportunityTradePlanOrchestrationService plans;
    private final AccountFactsRefreshService refresh;
    private final TradePlanRiskEvaluationService risk;
    private final AgentPlanPreparationService preparations;
    private final ObjectMapper mapper;
    private final Clock clock;

    public ClientDecisionService(ClientDecisionRepository forms, AgentAuthorizationService authorization,
                                 AgentIdentityRepository agents, BrokerAccountRepository brokerAccounts,
                                 AccountRepository accounts, UserRepository users,
                                 OpportunityTradePlanOrchestrationService plans, AccountFactsRefreshService refresh,
                                 TradePlanRiskEvaluationService risk, AgentPlanPreparationService preparations,
                                 ObjectMapper mapper, Clock clock) {
        this.forms = forms;
        this.authorization = authorization;
        this.agents = agents;
        this.brokerAccounts = brokerAccounts;
        this.accounts = accounts;
        this.users = users;
        this.plans = plans;
        this.refresh = refresh;
        this.risk = risk;
        this.preparations = preparations;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Opens a form, or returns the one already open for the same content. */
    public Form open(AgentPrincipal agent, UUID planId, long version, UUID brokerAccountId, String correlationId) {
        if (brokerAccountId == null || version < 1) throw failure(400, "INVALID_DECISION_FORM_REQUEST");
        UUID grantId = authorize(agent, brokerAccountId, correlationId);
        Subject subject = subject(agent.ownerUserId(), brokerAccountId, planId, version);
        String digest = digest(subject.content());
        Instant now = clock.instant();
        ClientDecisionEntity form = forms
                .findByAgentIdAndTradePlanIdAndTradePlanVersionAndStatusOrderByCreatedAtDesc(
                        agent.agentId(), planId, version, Status.REQUESTED).stream()
                .filter(open -> open.expiresAt().isAfter(now) && open.contentDigest().equals(digest)
                        && open.brokerAccountId().equals(brokerAccountId))
                .findFirst()
                .orElseGet(() -> forms.save(new ClientDecisionEntity(agent.agentId(), agent.credentialId(), grantId,
                        agent.ownerUserId(), brokerAccountId, subject.accountId(), planId, version, digest, now,
                        earliest(now.plus(ANSWER_TIME), subject.content().planExpiresAt()))));
        return new Form(form.id(), form.expiresAt(), subject.content());
    }

    public Result decide(AgentPrincipal agent, UUID formId, Decision decision, String correlationId) {
        if (decision == null) throw failure(400, "DECISION_REQUIRED");
        ClientDecisionEntity form = forms.findByIdAndAgentId(formId, agent.agentId())
                .orElseThrow(() -> failure(404, "DECISION_FORM_NOT_FOUND"));
        authorize(agent, form.brokerAccountId(), correlationId);
        if (form.status() != Status.REQUESTED) throw failure(409, "DECISION_FORM_ALREADY_USED");
        if (!form.expiresAt().isAfter(clock.instant())) throw failure(409, "DECISION_FORM_EXPIRED");
        Subject subject = subject(agent.ownerUserId(), form.brokerAccountId(), form.tradePlanId(),
                form.tradePlanVersion());
        if (!form.contentDigest().equals(digest(subject.content()))) throw failure(409, "TRADE_PLAN_CHANGED");
        if (forms.claim(formId, decision, clock.instant()) != 1) throw failure(409, "DECISION_FORM_ALREADY_USED");

        PlanTransport decided = record(agent, formId, decision);
        return new Result(decision, decided.id(), decided.version(),
                decision == Decision.ACCEPT ? evaluateRisk(agent.ownerUserId(), formId, subject.accountId(), decided)
                        : null);
    }

    public Optional<DecisionRecord> recordOf(UUID ownerId, UUID planId) {
        return forms.findFirstByOwnerUserIdAndTradePlanIdAndStatusOrderByDecidedAtDesc(
                        ownerId, planId, Status.RECORDED)
                .map(form -> new DecisionRecord(form.decision(), agents.findById(form.agentId())
                        .map(AgentIdentity::displayName).orElse(null), form.decidedAt()));
    }

    private PlanTransport record(AgentPrincipal agent, UUID formId, Decision decision) {
        ClientDecisionEntity form = forms.findById(formId).orElseThrow();
        PlanTransport decided;
        try {
            decided = plans.decide(agent.ownerUserId(), form.tradePlanId(), form.tradePlanVersion(), decision.name());
        } catch (AnalysisTradePlanGenerationException refusal) {
            boolean refused = refusal.status() >= 400 && refusal.status() < 500;
            form.notRecorded(refused);
            forms.save(form);
            if (!refused) throw failure(503, "DECISION_OUTCOME_UNKNOWN");
            throw refusal.details().get("downstreamReason") instanceof String reason
                    ? new AgentOperationException(409, "TRADE_PLAN_DECISION_REFUSED", reason)
                    : failure(409, "TRADE_PLAN_DECISION_REFUSED");
        }
        form.recorded(decided.version(), clock.instant());
        forms.save(form);
        return decided;
    }

    /** The plan is accepted at this point: a failure here is reported, never thrown. */
    private Risk evaluateRisk(UUID ownerId, UUID formId, UUID accountId, PlanTransport plan) {
        try {
            String username = users.findById(ownerId).map(User::getUsername).orElseThrow();
            refresh.refreshIfOld(accountId, ownerId, username);
            RiskEvaluationModels.Response response = risk.evaluate(new RiskEvaluationModels.Command(ownerId,
                    plan.id(), plan.version(), accountId, "client-decision:" + formId, clock.instant()));
            return new Risk(true, response.approved(), reasons(response.reasons()), reasons(response.warnings()),
                    null, null, null);
        } catch (RuntimeException failure) {
            log.warn("client_decision_risk_not_evaluated formId={} type={}", formId, failure.getClass().getSimpleName());
            return notEvaluated(failure);
        }
    }

    private static Risk notEvaluated(RuntimeException failure) {
        if (failure instanceof RiskEvaluationException evaluation) {
            return notEvaluated(evaluation.code(), evaluation.getMessage(),
                    evaluation.status() >= 500 ? NextStep.RETRY_LATER : NextStep.ACT_FIRST);
        }
        if (failure instanceof FeignException.Conflict) {
            String code = BrokerRefusal.codeOf(failure);
            return notEvaluated(code, BrokerRefusal.sentence(code), BrokerRefusal.nextStep(code));
        }
        return notEvaluated("RISK_EVALUATION_UNAVAILABLE",
                "Le contrôle du risque n’a pas pu être fait. Réessayez dans quelques minutes depuis la page du plan.",
                NextStep.RETRY_LATER);
    }

    private static Risk notEvaluated(String code, String detail, NextStep nextStep) {
        return new Risk(false, false, List.of(), List.of(), code, detail, nextStep);
    }

    private static List<Reason> reasons(List<RiskEvaluationModels.Reason> values) {
        return values.stream().map(value -> new Reason(value.code(), value.message(), value.detail(),
                value.metrics())).toList();
    }

    private UUID authorize(AgentPrincipal agent, UUID brokerAccountId, String correlationId) {
        var decision = authorization.authorize(agent.agentId(), AgentPermission.TRADE_PLAN_DECISION_SUBMIT_CONFIRMED,
                AgentResourceType.BROKER_ACCOUNT, brokerAccountId, correlationId);
        if (!decision.allowed()) throw failure(403, "TRADE_PLAN_DECISION_NOT_AUTHORIZED");
        return decision.grantId();
    }

    private record Subject(UUID accountId, Content content) {
    }

    private Subject subject(UUID ownerId, UUID brokerAccountId, UUID planId, long version) {
        BrokerAccount brokerAccount = brokerAccounts.findByIdAndOwnerId(brokerAccountId, ownerId)
                .orElseThrow(() -> failure(403, "TRADE_PLAN_DECISION_NOT_AUTHORIZED"));
        Account account = accounts.findByBrokerAccountId(brokerAccountId)
                .orElseThrow(() -> failure(404, "TRADE_PLAN_NOT_FOUND"));
        PlanTransport plan = find(ownerId, planId, version)
                .filter(found -> account.getAccountId().equals(found.tradingAccountId()))
                .orElseThrow(() -> failure(404, "TRADE_PLAN_NOT_FOUND"));
        // A plan version never changes: a decision or a new proposal appears as the next version.
        if (!"PROPOSED".equals(plan.status()) || find(ownerId, planId, version + 1).isPresent()) {
            throw failure(409, "TRADE_PLAN_ALREADY_DECIDED_OR_REPLACED");
        }
        if (plan.expiresAt() == null || !plan.expiresAt().isAfter(clock.instant())) {
            throw failure(409, "TRADE_PLAN_EXPIRED");
        }
        return new Subject(account.getAccountId(), new Content(plan.id(), plan.version(),
                brokerAccount.displayName(), brokerAccount.externalAccountId(), brokerAccount.executionMode().name(),
                plan.instrument(), plan.instrumentProductType(), plan.direction(), plan.entryType(),
                text(plan.entryPrice()), text(plan.quantity()), text(plan.stopLoss()),
                plan.takeProfits() == null ? List.of()
                        : plan.takeProfits().stream().map(ClientDecisionService::text).toList(),
                text(plan.monetaryRisk()), text(plan.riskReward()), account.getBaseCurrency(), plan.expiresAt(),
                plan.origin(), plan.thesis(), preparations.recordOf(ownerId, planId)
                        .map(record -> Objects.requireNonNullElse(record.agentName(), "?")).orElse(null),
                text(plan.entryPriceLimit())));
    }

    /** A plan of another owner is reported like a missing one. */
    private Optional<PlanTransport> find(UUID ownerId, UUID planId, long version) {
        try {
            return Optional.of(plans.load(ownerId, planId, version));
        } catch (AnalysisTradePlanGenerationException refusal) {
            if (refusal.status() == 404 || refusal.status() == 403) return Optional.empty();
            throw failure(503, "TRADE_PLAN_UNAVAILABLE");
        }
    }

    private static String text(BigDecimal value) {
        if (value == null) return null;
        return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
    }

    private static Instant earliest(Instant first, Instant second) {
        return first.isBefore(second) ? first : second;
    }

    private String digest(Content content) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(content)));
        } catch (JsonProcessingException | NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("The decision form content could not be digested", impossible);
        }
    }

    private static AgentOperationException failure(int status, String code) {
        return new AgentOperationException(status, code);
    }
}
