package com.hope.trading.trading_core.risk.application;

import com.hope.trading.risk.domain.RiskRuleIds;
import com.hope.trading.trading_core.risk.application.port.RiskFactRequirements;
import com.hope.trading.trading_core.challenge.domain.DailyLossBasis;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.risk.context.RiskEvaluationContextBuilder;
import com.hope.trading.risk.domain.Money;
import com.hope.trading.risk.domain.RiskEvaluationRequest;
import com.hope.trading.risk.domain.RiskTypes.ValidationMode;
import com.hope.trading.risk.domain.RiskValidationResult;
import com.hope.trading.risk.engine.RiskEngine;
import com.hope.trading.risk.engine.RiskEngines;
import com.hope.trading.risk.policy.EffectiveRiskRuleSet;
import com.hope.trading.risk.snapshot.AccountSnapshot;
import com.hope.trading.risk.snapshot.DailyRiskBaseline;
import com.hope.trading.risk.snapshot.MarketSnapshot;
import com.hope.trading.risk.snapshot.PortfolioSnapshot;
import com.hope.trading.risk.snapshot.PositionSnapshot;
import com.hope.trading.risk.snapshot.RuleSetSnapshot;
import com.hope.trading.risk.snapshot.TradingContext;
import com.hope.trading.risk.projection.RiskHeadroomProjection;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.challenge.domain.ChallengeInstance;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Builds observed account context and delegates all risk calculations to Risk Domain. */
@Service
public class AccountRiskMonitoringService {
    private static final String ENGINE_VERSION = TradePlanRiskEvaluationService.ENGINE_VERSION;
    private static final String SOURCE_KEY = "source";

    /** Account margins, position values and stops are not needed to follow the loss of an account. */
    private static final RiskFactRequirements LIVE_FACTS = new RiskFactRequirements(true, true, false, true,
            false, false, false, Set.of(RiskFactRequirements.EquityProvenance.BROKER_REPORTED,
            RiskFactRequirements.EquityProvenance.BROKER_DERIVED,
            RiskFactRequirements.EquityProvenance.BROKER_ESTIMATED), true);

    /** Without a change, a PAPER challenge keeps one evaluation per hour as evidence (ADR-112). */
    static final Duration RECORD_AT_LEAST_EVERY = Duration.ofHours(1);
    /** The components of a check that is not recorded have no stored version, and Risk Domain needs one. */
    private static final Versions NOT_STORED = new Versions(1, 1, 1, 1);

    private final AccountRepositoryAdapter accounts;
    private final BrokerAccountRepository brokerAccounts;
    private final RiskFactsProvider facts;
    private final RiskPersistence persistence;
    private final RiskProfileValidator profileValidator;
    private final Clock clock;
    private final RiskEngine engine;

    public AccountRiskMonitoringService(com.hope.trading.trading_core.repository.AccountRepository accounts,
                                        BrokerAccountRepository brokerAccounts, RiskFactsProvider facts,
                                        RiskPersistence persistence, RiskProfileValidator profileValidator,
                                        Clock clock) {
        this.accounts = accounts::findById;
        this.brokerAccounts = brokerAccounts;
        this.facts = facts;
        this.persistence = persistence;
        this.profileValidator = profileValidator;
        this.clock = clock;
        this.engine = RiskEngines.standard(ENGINE_VERSION, clock);
    }

    public Evaluation evaluate(ChallengeInstance challenge, Instant requestedAt) {
        Account account = accounts.find(challenge.accountId())
                .orElseThrow(() -> new IllegalArgumentException("Account does not exist"));
        return evaluate(challenge, account, requestedAt);
    }

    public Evaluation evaluate(ChallengeInstance challenge, Account account, Instant requestedAt) {
        if (account.getBrokerAccountId() == null || account.getUser() == null) {
            throw new IllegalStateException("Account risk identity is incomplete");
        }
        BrokerAccount broker = brokerAccounts.findById(account.getBrokerAccountId())
                .orElseThrow(() -> new IllegalStateException("Broker account does not exist"));
        RiskPersistence.AccountConfiguration configuration = persistence.configuration(account.getAccountId())
                .orElseThrow(() -> new IllegalStateException("Account risk configuration is missing"));
        if (!challenge.capitalCurrency().equalsIgnoreCase(configuration.reportingCurrency())) {
            throw new IllegalStateException("Challenge and Risk reporting currencies differ");
        }
        RiskPersistence.Profile profile = persistence.profile(challenge.activeRiskPolicyId(),
                        challenge.activeRiskPolicyVersion())
                .orElseThrow(() -> new IllegalStateException("Challenge Risk Policy does not exist"));
        EffectiveRiskRuleSet validatedRules = profileValidator.validate(profile, false);
        EffectiveRiskRuleSet rules = new EffectiveRiskRuleSet(broker.executionMode() == ExecutionMode.LIVE
                ? validatedRules.rules().stream()
                        .filter(rule -> !RiskRuleIds.MAX_EXPOSURE.equals(rule.ruleId())).toList()
                : validatedRules.rules(),
                Map.of(challenge.activeRiskPolicyId().toString(), challenge.activeRiskPolicyVersion()));
        if (challenge.riskTimeZone() != null
                && (!challenge.riskTimeZone().equals(configuration.riskTimeZone())
                || !challenge.riskDayResetTime().equals(LocalTime.parse(configuration.riskDayResetTime())))) {
            throw new IllegalStateException("Challenge Risk-day configuration does not match account configuration");
        }
        String riskTimeZone = challenge.riskTimeZone() == null
                ? configuration.riskTimeZone() : challenge.riskTimeZone();
        LocalTime riskDayResetTime = challenge.riskDayResetTime() == null
                ? LocalTime.parse(configuration.riskDayResetTime()) : challenge.riskDayResetTime();
        RiskDay day = RiskDay.containing(requestedAt, riskTimeZone, riskDayResetTime);
        boolean live = broker.executionMode() == ExecutionMode.LIVE;
        // The deals of the days before tell the balance at the start of this one.
        RiskFactsProvider.Snapshot snapshot = live
                ? facts.load(account, broker, broker.id(), day.startsAt().minus(LiveDayStartBalance.DEAL_HISTORY),
                        day.endsAt(), LIVE_FACTS)
                : facts.load(account, broker, broker.id(), day.startsAt(), day.endsAt());
        if (!snapshot.complete() || snapshot.account() == null || snapshot.observedAt() == null
                || snapshot.account().balance() == null || snapshot.account().equity() == null) {
            throw new IllegalStateException("Account Risk facts are incomplete");
        }
        if (live && snapshot.observedAt().isBefore(day.startsAt())) {
            throw new IllegalStateException("Account Risk facts were read before the start of the Risk day");
        }

        String currency = configuration.reportingCurrency();
        BigDecimal balance = snapshot.account().balance();
        BigDecimal equity = snapshot.account().equity();
        if (balance.signum() <= 0) {
            throw new IllegalStateException("Authoritative Risk balance is invalid");
        }
        BigDecimal starting = account.getStartingBalance();
        if (starting == null || starting.signum() <= 0) {
            throw new IllegalStateException("Account starting balance is unavailable");
        }
        UUID evaluationId = UUID.randomUUID();
        // Plans and orders share the stored baseline of a broker account, so this evaluation does not write it.
        DayStart baseline = live ? new DayStart(LiveDayStartBalance.resolve(snapshot, challenge, day, balance)
                .or(() -> persistence.monitoredDayStartBalance(account.getAccountId(), challenge.id(), day.startsAt()))
                .orElseThrow(() -> new IllegalStateException("Balance at the start of the Risk day is unavailable")),
                day.startsAt(), 0) : DayStart.of(persistence.baseline(account.getAccountId(), day.date(),
                day.startsAt(), day.endsAt(), currency, balance,
                persistence.write(Map.of(SOURCE_KEY, "AUTHORITATIVE_BALANCE_FIRST_EVALUATION",
                        "accountVersion", account.getVersion(), "sourceVersion", snapshot.sourceVersion(),
                        "observedAt", snapshot.observedAt(), "riskDay", day.date().toString()))));
        BigDecimal limitBasis = challenge.dailyLossBasis() == DailyLossBasis.INITIAL_CAPITAL
                ? challenge.startingCapital() : baseline.amount();
        // Open positions are in the equity. A LIVE position has no market value here, so exposure is not evaluated.
        List<PositionSnapshot> positions = live ? List.of() : positions(snapshot, currency);
        Optional<BigDecimal> dailyClosedPnl = live
                || snapshot.dealAvailability() == RiskFactsProvider.DealAvailability.UNAVAILABLE_OR_ABSENT
                || snapshot.dealAvailability() == RiskFactsProvider.DealAvailability.TRUNCATED
                ? Optional.empty()
                : Optional.of(snapshot.closedTrades().stream()
                        .map(RiskFactsProvider.ClosedTrade::realizedPnl)
                        .filter(value -> value != null)
                        .reduce(BigDecimal.ZERO, BigDecimal::add));
        Check check = new Check(evaluationId, UUID.randomUUID(), challenge.id(), account.getUser().getUserId(),
                account.getAccountId(), "challenge:" + challenge.id() + ":account:" + account.getVersion()
                + ":requested-at:" + requestedAt, requestedAt, configuration, profile, rules, day, live, snapshot,
                positions, dailyClosedPnl, baseline, limitBasis, starting);

        Calculation calculation = calculate(check, NOT_STORED);
        String signature = signature(check, calculation.result());
        boolean record = live || persistence.monitoringState(challenge.id())
                .map(state -> !signature.equals(state.recordedSignature())
                        || !requestedAt.isBefore(state.recordedAt().plus(RECORD_AT_LEAST_EVERY)))
                .orElse(true);
        if (record) return record(check, signature);
        saveLatest(check, calculation.result(), signature, false);
        return new Evaluation(evaluationId, calculation.result(), baseline.amount(), 0, check,
                check.estimatedEquity() != null);
    }

    /** Keeps the evaluation that changed a challenge, when the check itself gave no reason to record it. */
    public void recordIfNeeded(Evaluation evaluation) {
        if (evaluation.unrecorded() == null) return;
        record(evaluation.unrecorded(), signature(evaluation.unrecorded(), evaluation.result()));
    }

    /** Stores the context first: the result refers to the versions of the stored components. */
    private Evaluation record(Check check, String signature) {
        String source = check.live() ? "broker-account:" : "paper-account:";
        String sourceVersion = source + Math.max(1, check.facts().sourceVersion());
        String stateSource = check.live() ? "BROKER_ACCOUNT_STATE" : "PAPER_ACCOUNT_STATE";
        Instant capturedAt = check.facts().observedAt();
        UUID evaluationId = check.evaluationId();
        long accountVersion = persistence.component(evaluationId, "ACCOUNT", sourceVersion, capturedAt,
                persistence.write(check.facts().account()));
        long portfolioVersion = persistence.component(evaluationId, "PORTFOLIO", sourceVersion, capturedAt,
                persistence.write(check.positions()));
        long marketVersion = persistence.component(evaluationId, "MARKET", stateSource,
                capturedAt, persistence.write(Map.of(SOURCE_KEY, stateSource)));
        long ruleVersion = persistence.component(evaluationId, "RULE_SET",
                check.profile().id() + ":" + check.profile().semanticVersion(), check.requestedAt(),
                persistence.write(check.profile()));
        Calculation calculation = calculate(check, new Versions(Math.max(1, accountVersion),
                Math.max(1, portfolioVersion), Math.max(1, marketVersion), Math.max(1, ruleVersion)));
        long contextVersion = persistence.context(evaluationId, check.requestedAt(),
                persistence.write(calculation.context()));
        RiskValidationResult result = calculation.result();
        persistence.accountMonitoringEvaluation(evaluationId, check.ownerId(), check.key(), check.accountId(),
                check.requestedAt(), result.evaluationStatus().name(),
                result.decision().map(Enum::name).orElse(null), contextVersion, result, check.baseline().amount(),
                headroom(check, result));
        saveLatest(check, result, signature, true);
        return new Evaluation(evaluationId, result, check.baseline().amount(), contextVersion, null,
                check.estimatedEquity() != null);
    }

    private void saveLatest(Check check, RiskValidationResult result, String signature, boolean recorded) {
        persistence.saveMonitoringState(check.challengeId(), check.evaluationId(), check.requestedAt(), result,
                check.baseline().amount(), headroom(check, result), check.estimatedEquity(), signature, recorded);
    }

    private Calculation calculate(Check check, Versions versions) {
        String currency = check.configuration().reportingCurrency();
        RiskFactsProvider.Account account = check.facts().account();
        Instant capturedAt = check.facts().observedAt();
        String riskDay = check.day().date().toString();
        var request = new RiskEvaluationRequest(check.evaluationId(), check.correlationId(),
                ValidationMode.ACCOUNT_MONITORING, null, check.requestedAt());
        var trading = new TradingContext(check.ownerId(), check.accountId(), check.requestedAt(),
                riskDay, Map.of("riskTimeZone", check.configuration().riskTimeZone(),
                        "reportingCurrency", currency, SOURCE_KEY, check.live() ? "BROKER_ACCOUNT" : "PAPER_ACCOUNT"));
        var accountSnapshot = new AccountSnapshot(check.accountId(), versions.account(), capturedAt,
                new Money(account.balance(), currency), new Money(account.equity(), currency),
                check.live() && account.margin() == null ? Optional.empty()
                        : Optional.of(new Money(nonNegative(account.margin()), currency)),
                Optional.of(new Money(check.starting(), currency)),
                new DailyRiskBaseline(new Money(check.baseline().amount(), currency), check.baseline().startsAt(),
                        "RISK_DAY_BASELINE", Map.of("baselineVersion", Long.toString(check.baseline().version()),
                        "riskDay", riskDay), new Money(check.limitBasis(), currency)),
                check.dailyClosedPnl().map(value -> new Money(value, currency)));
        var portfolioSnapshot = new PortfolioSnapshot(check.configuration().portfolioId(), versions.portfolio(),
                capturedAt, check.positions());
        var marketSnapshot = new MarketSnapshot(versions.market(), capturedAt, Map.of());
        var ruleSnapshot = new RuleSetSnapshot(versions.rules(), check.requestedAt(), check.rules());
        var context = new RiskEvaluationContextBuilder().build(request, trading, accountSnapshot,
                portfolioSnapshot, marketSnapshot, ruleSnapshot);
        return new Calculation(engine.evaluate(context), Map.of("request", request, "trading", trading,
                "account", accountSnapshot, "portfolio", portfolioSnapshot,
                "market", marketSnapshot, "rules", ruleSnapshot));
    }

    private static RiskHeadroomProjection headroom(Check check, RiskValidationResult result) {
        String currency = check.configuration().reportingCurrency();
        return RiskHeadroomProjection.from(result, new Money(check.limitBasis(), currency),
                new Money(check.starting(), currency));
    }

    /** What must not change between two recorded evaluations. The equity is left out: it follows each price. */
    private static String signature(Check check, RiskValidationResult result) {
        return Stream.concat(Stream.of("day=" + check.day().date(),
                        "policy=" + check.profile().id() + ":" + check.profile().semanticVersion(),
                        "balance=" + check.facts().account().balance().stripTrailingZeros().toPlainString(),
                        "status=" + result.evaluationStatus(),
                        "decision=" + result.decision().map(Enum::name).orElse("")),
                result.ruleResults().stream().map(rule -> rule.ruleId() + "=" + rule.status()).sorted())
                .collect(Collectors.joining("|"));
    }

    private List<PositionSnapshot> positions(RiskFactsProvider.Snapshot snapshot, String currency) {
        List<PositionSnapshot> result = new ArrayList<>();
        for (RiskFactsProvider.Position position : snapshot.positions()) {
            if (position.positionId() == null || position.instrument() == null
                    || position.signedQuantity() == null || position.signedQuantity().signum() == 0
                    || position.marketValue() == null || position.marketValue().signum() < 0) {
                throw new IllegalStateException("PAPER position Risk facts are incomplete");
            }
            result.add(new PositionSnapshot(position.positionId(), position.instrument(), position.signedQuantity(),
                    new Money(position.marketValue(), currency), java.util.Optional.empty(),
                     position.margin() == null ? null : new Money(nonNegative(position.margin()), currency),
                    position.protectionStatus() == null
                            ? com.hope.trading.risk.domain.RiskTypes.ProtectionStatus.UNKNOWN
                            : position.protectionStatus()));
        }
        return List.copyOf(result);
    }

    private static BigDecimal nonNegative(BigDecimal value) {
        return value == null || value.signum() < 0 ? BigDecimal.ZERO : value;
    }

    /**
     * {@code unrecorded} is set when the check was not recorded; its context version is then 0.
     * {@code equityEstimated} means that the result informs the trader and decides nothing (ADR-117).
     */
    public record Evaluation(UUID evaluationId, RiskValidationResult result,
                             BigDecimal dailyReferenceBalance, long contextVersion, Check unrecorded,
                             boolean equityEstimated) {
        public Evaluation(UUID evaluationId, RiskValidationResult result,
                          BigDecimal dailyReferenceBalance, long contextVersion) {
            this(evaluationId, result, dailyReferenceBalance, contextVersion, null, false);
        }
    }

    /** The facts of one check, kept so that a record is calculated from the same ones. */
    record Check(UUID evaluationId, UUID correlationId, UUID challengeId, UUID ownerId, UUID accountId,
                 String key, Instant requestedAt, RiskPersistence.AccountConfiguration configuration,
                 RiskPersistence.Profile profile, EffectiveRiskRuleSet rules, RiskDay day, boolean live,
                 RiskFactsProvider.Snapshot facts, List<PositionSnapshot> positions,
                 Optional<BigDecimal> dailyClosedPnl, DayStart baseline, BigDecimal limitBasis,
                 BigDecimal starting) {
        /** The equity behind this check when it is an estimate, otherwise null. */
        BigDecimal estimatedEquity() {
            var fact = facts.account().equityFact();
            return fact != null && fact.provenance() == RiskFactRequirements.EquityProvenance.BROKER_ESTIMATED
                    ? facts.account().equity() : null;
        }
    }

    private record Calculation(RiskValidationResult result, Map<String, Object> context) { }

    private record Versions(long account, long portfolio, long market, long rules) { }

    record DayStart(BigDecimal amount, Instant startsAt, long version) {
        static DayStart of(RiskPersistence.Baseline baseline) {
            return new DayStart(baseline.amount(), baseline.startsAt(), baseline.version());
        }
    }

    private interface AccountRepositoryAdapter {
        java.util.Optional<Account> find(UUID accountId);
    }
}
