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
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Builds observed account context and delegates all risk calculations to Risk Domain. */
@Service
public class AccountRiskMonitoringService {
    private static final String ENGINE_VERSION = TradePlanRiskEvaluationService.ENGINE_VERSION;
    private static final String SOURCE_KEY = "source";

    /** Account margins, position values and stops are not needed to follow the loss of an account. */
    private static final RiskFactRequirements LIVE_FACTS = new RiskFactRequirements(true, true, false, true,
            false, false, false, Set.of(RiskFactRequirements.EquityProvenance.BROKER_REPORTED,
            RiskFactRequirements.EquityProvenance.BROKER_DERIVED), true);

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
        Instant capturedAt = snapshot.observedAt();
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
        String source = live ? "broker-account:" : "paper-account:";
        String stateSource = live ? "BROKER_ACCOUNT_STATE" : "PAPER_ACCOUNT_STATE";
        long accountVersion = persistence.component(evaluationId, "ACCOUNT",
                source + Math.max(1, snapshot.sourceVersion()), capturedAt,
                persistence.write(snapshot.account()));
        // Open positions are in the equity. A LIVE position has no market value here, so exposure is not evaluated.
        List<PositionSnapshot> positions = live ? List.of() : positions(snapshot, currency);
        long portfolioVersion = persistence.component(evaluationId, "PORTFOLIO",
                source + Math.max(1, snapshot.sourceVersion()), capturedAt,
                persistence.write(positions));
        long marketVersion = persistence.component(evaluationId, "MARKET", stateSource,
                capturedAt, persistence.write(Map.of(SOURCE_KEY, stateSource)));
        long ruleVersion = persistence.component(evaluationId, "RULE_SET",
                profile.id() + ":" + profile.semanticVersion(), requestedAt, persistence.write(profile));

        Optional<BigDecimal> dailyClosedPnl = live
                || snapshot.dealAvailability() == RiskFactsProvider.DealAvailability.UNAVAILABLE_OR_ABSENT
                || snapshot.dealAvailability() == RiskFactsProvider.DealAvailability.TRUNCATED
                ? Optional.empty()
                : Optional.of(snapshot.closedTrades().stream()
                        .map(RiskFactsProvider.ClosedTrade::realizedPnl)
                        .filter(value -> value != null)
                        .reduce(BigDecimal.ZERO, BigDecimal::add));
        var request = new RiskEvaluationRequest(evaluationId, UUID.randomUUID(),
                ValidationMode.ACCOUNT_MONITORING, null, requestedAt);
        var trading = new TradingContext(account.getUser().getUserId(), account.getAccountId(), requestedAt,
                day.date().toString(), Map.of("riskTimeZone", configuration.riskTimeZone(),
                        "reportingCurrency", currency, SOURCE_KEY, live ? "BROKER_ACCOUNT" : "PAPER_ACCOUNT"));
        var accountSnapshot = new AccountSnapshot(account.getAccountId(), Math.max(1, accountVersion), capturedAt,
                new Money(balance, currency), new Money(equity, currency),
                live && snapshot.account().margin() == null ? Optional.empty()
                        : Optional.of(new Money(nonNegative(snapshot.account().margin()), currency)),
                java.util.Optional.of(new Money(starting, currency)),
                new DailyRiskBaseline(new Money(baseline.amount(), currency), baseline.startsAt(),
                        "RISK_DAY_BASELINE", Map.of("baselineVersion", Long.toString(baseline.version()),
                        "riskDay", day.date().toString()), new Money(limitBasis, currency)),
                dailyClosedPnl.map(value -> new Money(value, currency)));
        var portfolioSnapshot = new PortfolioSnapshot(configuration.portfolioId(), Math.max(1, portfolioVersion),
                capturedAt, positions);
        var marketSnapshot = new MarketSnapshot(Math.max(1, marketVersion), capturedAt, Map.of());
        var ruleSnapshot = new RuleSetSnapshot(Math.max(1, ruleVersion), requestedAt, rules);
        var context = new RiskEvaluationContextBuilder().build(request, trading, accountSnapshot,
                portfolioSnapshot, marketSnapshot, ruleSnapshot);
        long contextVersion = persistence.context(evaluationId, requestedAt,
                persistence.write(Map.of("request", request, "trading", trading,
                        "account", accountSnapshot, "portfolio", portfolioSnapshot,
                        "market", marketSnapshot, "rules", ruleSnapshot)));
        RiskValidationResult result = engine.evaluate(context);
        RiskHeadroomProjection headroom = RiskHeadroomProjection.from(result,
                new Money(limitBasis, currency), new Money(starting, currency));
        persistence.accountMonitoringEvaluation(evaluationId, account.getUser().getUserId(),
                "challenge:" + challenge.id() + ":account:" + account.getVersion()
                        + ":requested-at:" + requestedAt, account.getAccountId(),
                requestedAt, result.evaluationStatus().name(),
                result.decision().map(Enum::name).orElse(null), contextVersion, result, baseline.amount(), headroom);
        return new Evaluation(evaluationId, result, baseline.amount(), contextVersion);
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

    public record Evaluation(UUID evaluationId, RiskValidationResult result,
                             BigDecimal dailyReferenceBalance, long contextVersion) { }

    private record DayStart(BigDecimal amount, Instant startsAt, long version) {
        static DayStart of(RiskPersistence.Baseline baseline) {
            return new DayStart(baseline.amount(), baseline.startsAt(), baseline.version());
        }
    }

    private interface AccountRepositoryAdapter {
        java.util.Optional<Account> find(UUID accountId);
    }
}
