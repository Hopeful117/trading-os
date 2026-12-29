package com.hope.trading.trading_core.risk.application;

import com.hope.trading.risk.context.RiskEvaluationContextBuilder;
import com.hope.trading.risk.domain.Money;
import com.hope.trading.risk.domain.ProposedTrade;
import com.hope.trading.risk.domain.RiskEvaluationRequest;
import com.hope.trading.risk.domain.RiskTypes.EvaluationStatus;
import com.hope.trading.risk.domain.RiskTypes.RiskDecision;
import com.hope.trading.risk.domain.RiskTypes.TradeDirection;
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
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.market_data.service.InstrumentFinancialContractResolver;
import com.hope.trading.trading_core.model.Trade;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels.Command;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels.Reason;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels.Response;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels.Trace;
import com.hope.trading.trading_core.risk.application.port.MarketValuationPort;
import com.hope.trading.trading_core.risk.application.port.RequiredMarginPort;
import com.hope.trading.trading_core.risk.application.port.BrokerRiskFactsPort;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider;
import com.hope.trading.trading_core.risk.application.port.RiskFactRequirements;
import com.hope.trading.trading_core.risk.application.port.InvariantEvidenceAdmission;
import com.hope.trading.trading_core.risk.application.port.TradePlanRiskPort;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.shared.domain.model.InstrumentFinancialContract;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class TradePlanRiskEvaluationService {
    private static final Logger log = LoggerFactory.getLogger(TradePlanRiskEvaluationService.class);
    static final String ENGINE_VERSION = "adr-028-standard-1";
    private static final Pattern CURRENCY = Pattern.compile("^[A-Z][A-Z0-9]{2,15}$");
    private final AccountRepository accounts;
    private final BrokerAccountRepository brokerAccounts;
    private final TradePlanRiskPort tradePlans;
    private final RiskFactsProvider facts;
    private final MarketValuationPort market;
    private final RequiredMarginPort requiredMargins;
    private final RiskPersistence persistence;
    private final Clock clock;
    private final RiskEngine engine;
    private final RiskAcknowledgmentDeliveryService acknowledgmentDelivery;
    private final RiskProfileValidator riskProfileValidator;
    private final TransactionTemplate transactions;
    private final InstrumentFinancialContractResolver financialContracts;
    private final CfdRiskProjectionService cfdRisk;

    @Autowired
    public TradePlanRiskEvaluationService(AccountRepository accounts, BrokerAccountRepository brokerAccounts,
                                           TradePlanRiskPort tradePlans, RiskFactsProvider facts,
                                           MarketValuationPort market, RequiredMarginPort requiredMargins,
                                           RiskPersistence persistence, Clock clock,
                                           RiskAcknowledgmentDeliveryService acknowledgmentDelivery,
                                           RiskProfileValidator riskProfileValidator,
                                           InstrumentFinancialContractResolver financialContracts,
                                           CfdRiskProjectionService cfdRisk,
                                           PlatformTransactionManager transactionManager) {
        this.accounts = accounts;
        this.brokerAccounts = brokerAccounts;
        this.tradePlans = tradePlans;
        this.facts = facts;
        this.market = market;
        this.requiredMargins = requiredMargins;
        this.persistence = persistence;
        this.clock = clock;
        this.acknowledgmentDelivery = acknowledgmentDelivery;
        this.riskProfileValidator = riskProfileValidator;
        this.financialContracts = financialContracts;
        this.cfdRisk = cfdRisk;
        this.transactions = new TransactionTemplate(transactionManager);
        this.engine = RiskEngines.standard(ENGINE_VERSION, clock);
    }

    public TradePlanRiskEvaluationService(AccountRepository accounts, BrokerAccountRepository brokerAccounts,
                                           TradePlanRiskPort tradePlans, RiskFactsProvider facts,
                                           MarketValuationPort market, RequiredMarginPort requiredMargins,
                                           RiskPersistence persistence, Clock clock,
                                           RiskAcknowledgmentDeliveryService acknowledgmentDelivery,
                                           RiskProfileValidator riskProfileValidator,
                                           PlatformTransactionManager transactionManager) {
        this(accounts, brokerAccounts, tradePlans, facts, market, requiredMargins, persistence, clock,
                acknowledgmentDelivery, riskProfileValidator, null, new CfdRiskProjectionService(),
                transactionManager);
    }

    /** Compatibility constructor for focused unit tests that provide only LIVE facts. */
    public TradePlanRiskEvaluationService(AccountRepository accounts, BrokerAccountRepository brokerAccounts,
                                           TradePlanRiskPort tradePlans, BrokerRiskFactsPort broker,
                                           MarketValuationPort market, RequiredMarginPort requiredMargins,
                                           RiskPersistence persistence, Clock clock,
                                           RiskAcknowledgmentDeliveryService acknowledgmentDelivery,
                                           RiskProfileValidator riskProfileValidator,
                                           PlatformTransactionManager transactionManager) {
        this(accounts, brokerAccounts, tradePlans,
                new RiskFactsProvider() {
                    @Override
                    public RiskFactsProvider.Snapshot load(com.hope.trading.trading_core.model.Account account,
                                                           com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount brokerAccount,
                                                           UUID sourceId, Instant from, Instant to) {
                        return RiskFactsProvider.fromBroker(broker.load(sourceId, from, to));
                    }

                    @Override
                    public RiskFactsProvider.Snapshot load(com.hope.trading.trading_core.model.Account account,
                                                           com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount brokerAccount,
                                                           UUID sourceId, Instant from, Instant to,
                                                           RiskFactRequirements requirements) {
                        return RiskFactsProvider.fromBroker(broker.load(sourceId, from, to), requirements);
                    }
                },
                market, requiredMargins, persistence, clock, acknowledgmentDelivery,
                riskProfileValidator, transactionManager);
    }

    public Response evaluate(Command command) {
        Response response = transactions.execute(status -> evaluateOfficial(command, false));
        if (response == null) throw new IllegalStateException("Risk evaluation transaction returned no result");
        try {
            acknowledgmentDelivery.deliver(response.evaluationId());
        } catch (RuntimeException ignored) {
            // Durable scheduled retry remains authoritative when immediate delivery cannot start.
        }
        return response;
    }

    public Response preflight(Command command) {
        Response response = transactions.execute(status -> evaluateOfficial(command, true));
        if (response == null) throw new IllegalStateException("Risk preflight transaction returned no result");
        return response;
    }

    /**
     * Reads the official result of this plan version: its approval, or else the last result. It evaluates nothing.
     */
    @Transactional(readOnly = true)
    public Optional<Response> latest(UUID actorId, UUID tradePlanId, long tradePlanVersion) {
        return persistence.linkedApproval(actorId, tradePlanId, tradePlanVersion)
                .or(() -> persistence.latestEvaluation(actorId, tradePlanId, tradePlanVersion))
                .map(RiskPersistence.StoredEvaluation::response);
    }

    public boolean hasRejectedPreflight(UUID actorId, UUID tradePlanId, long tradePlanVersion, UUID accountId) {
        return persistence.latestRejectedPreflight(actorId, tradePlanId, tradePlanVersion, accountId)
                .map(stored -> !stored.response().approved())
                .orElse(false);
    }

    private Response evaluateOfficial(Command command, boolean preflight) {
        var stored = preflight
                ? persistence.preflightEvaluation(command.actorId(), command.idempotencyKey())
                : persistence.evaluation(command.actorId(), command.idempotencyKey());
        if (stored.isPresent()) {
            var value = stored.get();
            if (!value.tradePlanId().equals(command.tradePlanId())
                    || value.tradePlanVersion() != command.tradePlanVersion()
                    || !value.accountId().equals(command.accountId())) {
                throw new RiskEvaluationException("IDEMPOTENCY_CONFLICT",
                        "Idempotency-Key is already bound to another command", 409);
            }
            return value.response();
        }
        if (!preflight) {
            // Only one approval can be linked to a plan version: a second one could never be executed.
            // The current risk is checked again just before the order is sent (ADR-041).
            var approval = persistence.linkedApproval(command.actorId(), command.tradePlanId(),
                    command.tradePlanVersion()).filter(value -> value.accountId().equals(command.accountId()));
            if (approval.isPresent()) return approval.get().response();
        }

        UUID evaluationId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        try {
            return evaluateAvailable(command, evaluationId, correlationId, preflight);
        } catch (ContextUnavailable unavailable) {
            return unavailable(command, evaluationId, correlationId, unavailable.code, unavailable.getMessage(), preflight);
        } catch (RiskEvaluationException commandFailure) {
            throw commandFailure;
        } catch (RuntimeException dependencyFailure) {
            log.warn("Risk evaluation dependency failed evaluationId={} type={} message={}",
                    evaluationId, dependencyFailure.getClass().getSimpleName(), dependencyFailure.getMessage(),
                    dependencyFailure);
            return unavailable(command, evaluationId, correlationId, "DEPENDENCY_UNAVAILABLE",
                    "A required risk-context dependency is unavailable", preflight);
        }
    }

    private Response evaluateAvailable(Command command, UUID evaluationId, UUID correlationId, boolean preflight) {
        var account = accounts.findById(command.accountId())
                .orElseThrow(() -> new RiskEvaluationException("ACCOUNT_NOT_FOUND", "Account not found", 404));
        if (account.getUser() == null || !command.actorId().equals(account.getUser().getUserId())) {
            throw new RiskEvaluationException("ACCOUNT_FORBIDDEN", "Account does not belong to the actor", 403);
        }

        var configuration = persistence.configuration(command.accountId())
                .orElseThrow(() -> unavailable("ACCOUNT_RISK_CONFIGURATION_MISSING"));
        validateConfiguration(configuration);
        if (account.getBrokerAccountId() == null || !account.getBrokerAccountId().equals(configuration.brokerAccountId()))
            throw unavailable("BROKER_ACCOUNT_MAPPING_INVALID");
        var brokerAccount = brokerAccounts.findByIdAndOwnerId(account.getBrokerAccountId(), command.actorId())
                .orElseThrow(() -> unavailable("BROKER_ACCOUNT_MAPPING_INVALID"));
        if (account.getBroker() != null && !account.getBroker().equalsIgnoreCase(
                brokerAccount.providerRegistrationReference().toString()))
            throw unavailable("BROKER_ACCOUNT_MAPPING_INVALID");
        var profile = persistence.assignedProfile(command.accountId())
                .orElseThrow(() -> unavailable("EFFECTIVE_RISK_PROFILE_MISSING"));
         EffectiveRiskRuleSet rules;
         try {
             rules = riskProfileValidator.validate(profile, true);
         } catch (RiskProfileValidationException invalid) {
             throw unavailable(invalid.code());
         }

        TradePlanRiskPort.Snapshot plan = preflight
                ? tradePlans.loadPreflight(command.tradePlanId(), command.tradePlanVersion())
                : tradePlans.load(command.tradePlanId(), command.tradePlanVersion());
        validatePlan(command, plan, configuration.reportingCurrency(), preflight);
        RiskDay riskDay = RiskDay.containing(command.requestedAt(), configuration.riskTimeZone(),
                LocalTime.parse(configuration.riskDayResetTime()));
        RiskFactRequirements requirements = RiskFactRequirements.from(rules);
        RiskFactsProvider.Snapshot brokerSnapshot = facts.load(account, brokerAccount,
                brokerAccount.id(), riskDay.startsAt(), riskDay.endsAt(), requirements);
        requireBroker(brokerSnapshot, riskDay, requirements, account,
                brokerAccount.executionMode() == com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode.PAPER,
                account.getBrokerAccountId());
        boolean paperAccount = brokerAccount.executionMode()
                == com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode.PAPER;
        if (!paperAccount) {
            var contractIssue = OpenPositionContractCheck.firstIssue(brokerSnapshot.positions(), account,
                    financialContracts, com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService
                            .CTRADER_PROVIDER.equals(brokerAccount.providerRegistrationReference()));
            if (contractIssue.isPresent()) throw unavailable(contractIssue.get().riskReasonCode());
        }
        Map<String, String> invariantAdmission = InvariantEvidenceAdmission.resolve(
                brokerSnapshot, requirements, account, paperAccount);

        String currency = configuration.reportingCurrency();
        Map<String, BigDecimal> startBalances = reconstructStartBalances(brokerSnapshot, riskDay);
        MarketValuationPort.Snapshot startValuation = market.value(currency, riskDay.startsAt(), List.of(),
                startBalances.keySet().stream().map(asset -> new MarketValuationPort.Asset(asset, asset)).toList(),
                MarketValuationPort.FreshnessRequirement.t0());
        requireComplete(startValuation, "RISK_DAY_START_VALUATION_UNAVAILABLE");
        BigDecimal reconstructedDailyStart = valueAssets(startBalances, startValuation);
        if (reconstructedDailyStart.signum() <= 0) throw unavailable("RISK_DAY_START_BALANCE_INVALID");
        RiskPersistence.Baseline baseline = persistence.baseline(command.accountId(), riskDay.date(),
                riskDay.startsAt(), riskDay.endsAt(), currency, reconstructedDailyStart, persistence.write(Map.of(
                        "broker", brokerSnapshot.sourcePayload(), "market", startValuation.sourcePayload(),
                        "balances", startBalances)));
        validateBaseline(baseline, riskDay, currency);
        BigDecimal dailyStart = baseline.amount();

        List<MarketValuationPort.Instrument> instruments = new ArrayList<>();
        for (var position : brokerSnapshot.positions()) instruments.add(new MarketValuationPort.Instrument(
                "position:" + position.positionId(), position.instrument(), position.signedQuantity().signum() > 0
                ? MarketValuationPort.PriceUse.CONSERVATIVE_SELL : MarketValuationPort.PriceUse.CONSERVATIVE_BUY));
        instruments.add(new MarketValuationPort.Instrument("proposed", plan.instrument(),
                "LONG".equals(plan.direction()) ? MarketValuationPort.PriceUse.CONSERVATIVE_BUY
                        : MarketValuationPort.PriceUse.CONSERVATIVE_SELL,
                plan.instrumentProvider(), plan.instrumentProductType() == null
                        ? null : plan.instrumentProductType().name()));
        List<String> currentAssets = new ArrayList<>(brokerSnapshot.assetBalances().keySet());
        currentAssets.add(brokerSnapshot.account().valuationAsset());
        currentAssets.add(plan.sizingCurrency());
        MarketValuationPort.Snapshot current = market.value(currency, brokerSnapshot.observedAt(), instruments,
                currentAssets.stream().distinct().map(asset -> new MarketValuationPort.Asset(asset, asset)).toList(),
                MarketValuationPort.FreshnessRequirement.t0());
        requireComplete(current, "CURRENT_MARKET_VALUATION_UNAVAILABLE");

        BigDecimal balance = valueAssets(brokerSnapshot.assetBalances(), current);
        BigDecimal accountRate = assetRate(current, brokerSnapshot.account().valuationAsset());
         boolean equityUsable = !requirements.equity()
                 || RiskFactsProvider.equityAdmissible(brokerSnapshot.account(), requirements, paperAccount);
         BigDecimal equity = !equityUsable || brokerSnapshot.account().equity() == null ? null
                 : positiveOrZero(brokerSnapshot.account().equity(), "BROKER_EQUITY_MISSING").multiply(accountRate);
        Optional<BigDecimal> margin = Optional.ofNullable(brokerSnapshot.account().margin())
                .map(value -> positiveOrZero(value, "BROKER_MARGIN_INVALID").multiply(accountRate));
        BigDecimal startingBalance = brokerSnapshot.account().startingBalance();
        if (startingBalance == null) {
            startingBalance = account.getStartingBalance();
        }
        if (startingBalance == null || !currency.equalsIgnoreCase(account.getBaseCurrency())) {
            startingBalance = balance;
        }
        Optional<Money> accountStartingBalance = Optional.ofNullable(startingBalance)
                .map(value -> new Money(positiveOrZero(value, "BROKER_STARTING_BALANCE_INVALID")
                        .multiply(accountRate), currency));
        ClosedPnl dailyClosed = requirements.closedDeals()
                ? closedPnl(brokerSnapshot, currency, riskDay)
                : new ClosedPnl(Optional.empty(), List.of());
        Optional<BigDecimal> dailyClosedPnl = dailyClosed.amount();

        List<PositionSnapshot> positions = positions(brokerSnapshot.positions(), current, currency, accountRate,
                 "MANUAL".equalsIgnoreCase(plan.origin()), account);
        BigDecimal sizingRate = assetRate(current, plan.sizingCurrency());
        BigDecimal notional;
        BigDecimal expectedLoss;
        if (plan.instrumentProductType() == InstrumentProductType.CFD) {
            if (financialContracts == null) throw unavailable("CFD_CONTRACT_UNAVAILABLE");
            InstrumentFinancialContract contract = financialContracts.resolve(plan.instrument(),
                            plan.instrumentProvider(), plan.instrumentProductType())
                    .requireProductType(InstrumentProductType.CFD);
            BigDecimal signedQuantity = "LONG".equalsIgnoreCase(plan.direction())
                    ? plan.quantity() : plan.quantity().negate();
            CfdRiskProjectionService.Proposed projection = cfdRisk.projectProposed(contract, signedQuantity,
                    plan.entryIntent() == null ? null : plan.entryIntent().price(), plan.stopPrice(),
                    plan.expectedMonetaryRisk(), fact(current, "proposed"), current.sourceVersion(), currency);
            notional = projection.notional().amount();
            expectedLoss = projection.stopRisk().amount();
        } else {
            notional = positive(plan.notional(), "PLAN_NOTIONAL_INVALID").multiply(sizingRate);
            expectedLoss = positive(plan.expectedMonetaryRisk(), "PLAN_EXPECTED_LOSS_INVALID").multiply(sizingRate);
        }
        BigDecimal marginPrice = plan.entryIntent().price() != null
                ? plan.entryIntent().price()
                : current.facts().stream()
                .filter(fact -> "INSTRUMENT".equals(fact.type()) && "proposed".equals(fact.id()))
                .map(MarketValuationPort.Fact::sourcePrice)
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElseThrow(() -> unavailable("CURRENT_MARKET_VALUATION_UNAVAILABLE"));
        Instant marginObservedAt = clock.instant();
        RequiredMarginPort.Request marginRequest = new RequiredMarginPort.Request(
                brokerAccount.id(), plan.instrument(), plan.direction(), plan.quantity(),
                marginPrice, marginObservedAt, account.getAccountId(), currency, null, null, null,
                null, current, MarketValuationPort.FreshnessRequirement.t0());
          if ("PAPER".equals(brokerAccount.executionMode().name())) {
              RequiredMarginPort.Resolution contextResolution = requiredMargins.resolveDetailed(marginRequest);
              if (contextResolution == null) {
                  contextResolution = requiredMargins.resolve(marginRequest)
                          .map(RequiredMarginPort.Resolution::available)
                          .orElseGet(() -> RequiredMarginPort.Resolution.unavailable("MARGIN_CONTEXT_UNAVAILABLE"));
              }
              if (contextResolution.fact() == null || contextResolution.fact().context() == null)
                  throw unavailable(contextResolution.reason());
              marginRequest = marginRequest.withContext(contextResolution.fact().context());
          }
          RequiredMarginPort.Resolution marginResolution = requiredMargins.resolveDetailed(marginRequest);
          if (marginResolution == null) {
              marginResolution = requiredMargins.resolve(marginRequest)
                      .map(RequiredMarginPort.Resolution::available)
                      .orElseGet(() -> RequiredMarginPort.Resolution.unavailable("REQUIRED_MARGIN_UNAVAILABLE"));
          }
          RequiredMarginPort.Fact marginFact = marginResolution.fact();
          if (marginFact == null) throw unavailable(marginResolution.reason());
         if (marginFact.currency() == null || marginFact.currency().isBlank()) {
             throw unavailable("REQUIRED_MARGIN_INVALID");
         }
         if (!currency.equalsIgnoreCase(marginFact.currency())
                 && currentAssets.stream().noneMatch(asset -> asset.equalsIgnoreCase(marginFact.currency()))) {
             currentAssets.add(marginFact.currency());
               current = market.value(currency, brokerSnapshot.observedAt(), instruments,
                       currentAssets.stream().distinct().map(asset -> new MarketValuationPort.Asset(asset, asset)).toList(),
                       MarketValuationPort.FreshnessRequirement.t0());
             requireComplete(current, "CURRENT_MARKET_VALUATION_UNAVAILABLE");
         }
         BigDecimal requiredMargin = RequiredMarginCurrencyNormalizer.normalize(marginFact, currency, current, clock.instant())
                 .orElseThrow(() -> unavailable("REQUIRED_MARGIN_INVALID"));
        ProposedTrade proposed = new ProposedTrade(plan.tradePlanId(), plan.tradePlanVersion(), plan.instrument(),
                direction(plan.direction()), positive(plan.quantity(), "PLAN_QUANTITY_INVALID"),
                new Money(notional, currency), new Money(expectedLoss, currency), new Money(requiredMargin, currency));

        Map<String, Object> provenance = new LinkedHashMap<>();
        provenance.put("tradePlan", plan.sourcePayload()); provenance.put("broker", brokerSnapshot.sourcePayload());
        provenance.put("riskDay", riskDay); provenance.put("riskDayBaselineVersion", baseline.version());
        provenance.put("riskDayBaselinePayload", baseline.payload());
        provenance.put("candidateStartMarket", startValuation.sourcePayload()); provenance.put("currentMarket", current.sourcePayload());
        provenance.put("closedTradeMarkets", dailyClosed.marketPayloads());
         provenance.put("requiredMargin", marginFact);
         provenance.put("marginContext", marginFact.context());
         provenance.put("marginEvidence", marginFact.evidence());
        provenance.put("profile", profile);

        Map<String, Object> accountPayload = new LinkedHashMap<>();
        accountPayload.put("balance", balance);
        accountPayload.put("equity", equity);
        accountPayload.put("margin", margin.orElse(null));
        accountPayload.put("accountStartingBalance", accountStartingBalance.orElse(null));
        accountPayload.put("dailyReferenceBalance", dailyStart);
        accountPayload.put("dailyClosedPnl", dailyClosedPnl.orElse(null));
        accountPayload.put("provenance", provenance);
        long accountVersion = persistence.component(evaluationId, "ACCOUNT",
                "broker:" + brokerSnapshot.sourceVersion(), brokerSnapshot.observedAt(), persistence.write(accountPayload));
        long portfolioVersion = persistence.component(evaluationId, "PORTFOLIO",
                "broker:" + brokerSnapshot.sourceVersion(), brokerSnapshot.observedAt(), persistence.write(Map.of(
                        "portfolioId", configuration.portfolioId(), "positions", positions,
                        "brokerSource", brokerSnapshot.sourcePayload())));
        long marketVersion = persistence.component(evaluationId, "MARKET",
                "market-data:" + current.sourceVersion(), current.capturedAt(), persistence.write(Map.of(
                         "start", startValuation.sourcePayload(), "current", current.sourcePayload())));
        long ruleVersion = persistence.component(evaluationId, "RULE_SET",
                profile.id() + ":" + profile.semanticVersion(), command.requestedAt(), persistence.write(profile));

        var request = new RiskEvaluationRequest(evaluationId, correlationId, ValidationMode.PRE_TRADE,
                proposed, command.requestedAt());
        var trading = new TradingContext(command.actorId(), command.accountId(), command.requestedAt(),
                riskDay.date().toString(), Map.of("riskTimeZone", configuration.riskTimeZone(),
                "reportingCurrency", currency, "tradePlanContextId", plan.contextId().toString(),
                "tradePlanContextVersion", Long.toString(plan.contextVersion())));
        var accountSnapshot = new AccountSnapshot(command.accountId(), accountVersion, brokerSnapshot.observedAt(),
                new Money(balance, currency), equity == null ? null : new Money(equity, currency),
                margin.map(value -> new Money(value, currency)),
                accountStartingBalance,
                new DailyRiskBaseline(new Money(dailyStart, currency), baseline.startsAt(),
                        "RISK_DAY_BASELINE", Map.of("baselineVersion", Long.toString(baseline.version()),
                        "riskDay", riskDay.date().toString())),
                dailyClosedPnl.map(value -> new Money(value, currency)));
        var portfolioSnapshot = new PortfolioSnapshot(configuration.portfolioId(), portfolioVersion,
                brokerSnapshot.observedAt(), positions);
        Map<String, BigDecimal> prices = new HashMap<>();
        current.facts().stream().filter(f -> "INSTRUMENT".equals(f.type()))
                .forEach(f -> prices.put(instrumentName(f.id(), plan, brokerSnapshot), f.value()));
        var marketSnapshot = new MarketSnapshot(marketVersion, current.capturedAt(), prices);
        var ruleSnapshot = new RuleSetSnapshot(ruleVersion, command.requestedAt(), rules);
        var context = new RiskEvaluationContextBuilder().build(request, trading, accountSnapshot,
                portfolioSnapshot, marketSnapshot, ruleSnapshot, invariantAdmission);
        long contextVersion = persistence.context(evaluationId, command.requestedAt(), persistence.write(Map.of(
                "request", request, "trading", trading, "account", accountSnapshot, "portfolio", portfolioSnapshot,
                "market", marketSnapshot, "rules", ruleSnapshot, "provenance", provenance)));

        RiskValidationResult result = engine.evaluate(context);
        Response response = response(plan, command.accountId(), result, Map.of("account", accountVersion,
                "portfolio", portfolioVersion, "market", marketVersion, "ruleSet", ruleVersion,
                "context", contextVersion));
        if (preflight) {
            persistence.evaluation(evaluationId, command.actorId(), command.idempotencyKey(), command.tradePlanId(),
                    command.tradePlanVersion(), command.accountId(), command.requestedAt(),
                    result.evaluationStatus().name(), result.decision().map(Enum::name).orElse(null), contextVersion,
                    result, response, "PREFLIGHT");
        } else {
            persistence.evaluation(evaluationId, command.actorId(), command.idempotencyKey(), command.tradePlanId(),
                    command.tradePlanVersion(), command.accountId(), command.requestedAt(),
                    result.evaluationStatus().name(), result.decision().map(Enum::name).orElse(null), contextVersion,
                    result, response);
        }
        if (!preflight && result.evaluationStatus() == EvaluationStatus.COMPLETED && result.decision().isPresent()
                && (result.decision().get() == RiskDecision.APPROVED
                || result.decision().get() == RiskDecision.APPROVED_WITH_WARNINGS)) {
            persistence.acknowledgment(evaluationId, plan.tradePlanId(), plan.tradePlanVersion(),
                    result.decision().get().name(), result.evaluatedAt(), clock.instant());
        }
        return response;
    }

    private Response unavailable(Command command, UUID evaluationId, UUID correlationId, String code, String message,
                                 boolean preflight) {
        Instant now = clock.instant();
        Response response = new Response(evaluationId, command.tradePlanId(), command.tradePlanVersion(),
                command.accountId(), "CONTEXT_UNAVAILABLE", null, false,
                List.of(new Reason(code, null, "BLOCKING", message, Map.of())), List.of(), Map.of(), now,
                new Trace(correlationId, ENGINE_VERSION, Map.of(), Map.of(), Map.of()));
        if (preflight) {
            persistence.evaluation(evaluationId, command.actorId(), command.idempotencyKey(), command.tradePlanId(),
                    command.tradePlanVersion(), command.accountId(), command.requestedAt(),
                    "CONTEXT_UNAVAILABLE", null, null, response, response, "PREFLIGHT");
        } else {
            persistence.evaluation(evaluationId, command.actorId(), command.idempotencyKey(), command.tradePlanId(),
                    command.tradePlanVersion(), command.accountId(), command.requestedAt(),
                    "CONTEXT_UNAVAILABLE", null, null, response, response);
        }
        return response;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String normalizedCurrency(String value) {
        return value.strip().toUpperCase(java.util.Locale.ROOT);
    }

    private void validateConfiguration(RiskPersistence.AccountConfiguration configuration) {
        try { ZoneId.of(configuration.riskTimeZone()); }
        catch (RuntimeException invalid) { throw unavailable("RISK_TIME_ZONE_INVALID"); }
        if (!CURRENCY.matcher(configuration.reportingCurrency()).matches()) {
            throw unavailable("REPORTING_CURRENCY_INVALID");
        }
    }

    private void validatePlan(Command command, TradePlanRiskPort.Snapshot plan, String reportingCurrency,
                              boolean preflight) {
        if (!command.tradePlanId().equals(plan.tradePlanId()) || command.tradePlanVersion() != plan.tradePlanVersion())
            throw new RiskEvaluationException("TRADE_PLAN_VERSION_MISMATCH", "Trade Plan version mismatch", 409);
        if (preflight) {
            if (!"PROPOSED".equals(plan.status()) && !"DRAFT".equals(plan.status())) {
                throw new RiskEvaluationException("TRADE_PLAN_NOT_PROPOSED",
                        "Risk preflight requires a proposed Trade Plan", 422);
            }
        } else if (!"ACCEPTED".equals(plan.status())) {
            throw new RiskEvaluationException("TRADE_PLAN_NOT_ACCEPTED", "Trade Plan is not accepted", 422);
        }
        if (!command.actorId().equals(plan.ownerId()) || !command.accountId().equals(plan.tradingAccountId()))
            throw new RiskEvaluationException("TRADE_PLAN_FORBIDDEN", "Trade Plan ownership does not match account", 403);
        if (plan.sourcePayload() == null || plan.contextId() == null || plan.contextVersion() < 1)
            throw unavailable("TRADE_PLAN_PROVENANCE_INCOMPLETE");
        if (blank(plan.origin())) throw unavailable("TRADE_PLAN_ORIGIN_MISSING");
        if (plan.instrumentProductType() == InstrumentProductType.CFD && plan.stopPrice() == null) {
            throw unavailable("CFD_STOP_UNAVAILABLE");
        }
        if (!"MANUAL".equalsIgnoreCase(plan.origin()) && plan.stopPrice() == null) {
            throw unavailable("AUTOMATED_PROTECTION_REQUIRED");
        }
        if (blank(plan.accountCurrency())
                || !normalizedCurrency(plan.accountCurrency()).equals(normalizedCurrency(reportingCurrency)))
            throw unavailable("TRADE_PLAN_ACCOUNT_CURRENCY_MISMATCH");
        if (blank(plan.sizingCurrency())
                || !normalizedCurrency(plan.sizingCurrency()).equals(normalizedCurrency(reportingCurrency)))
            throw unavailable("TRADE_PLAN_SIZING_CURRENCY_MISMATCH");
    }

    private void requireBroker(RiskFactsProvider.Snapshot snapshot, RiskDay riskDay,
                               RiskFactRequirements requirements, com.hope.trading.trading_core.model.Account account,
                               boolean paper, UUID expectedSourceId) {
        String structuralFailure = InvariantEvidenceAdmission.structuralFailure(snapshot, expectedSourceId);
        if (structuralFailure != null || snapshot.observedAt() == null || !riskDay.contains(snapshot.observedAt())) {
            String reason = structuralFailure == null ? "BROKER_RISK_INTERVAL_INVALID" : structuralFailure;
            throw unavailable(reason);
        }
        if (requirements.closedDeals() && snapshot.closedTrades().stream().anyMatch(t -> t == null
                || t.closedAt() == null || !riskDay.contains(t.closedAt())
                || t.closedAt().isAfter(snapshot.observedAt()))
                || snapshot.ledgerEntries().stream().anyMatch(e -> e == null || e.occurredAt() == null
                || !riskDay.contains(e.occurredAt()) || e.occurredAt().isAfter(snapshot.observedAt()))) {
            throw unavailable("BROKER_RISK_INTERVAL_INVALID");
        }
        if (requirements.balance() && snapshot.account().balance() == null)
            throw unavailable("BROKER_BALANCE_MISSING");
        if (requirements.positions() && snapshot.positions() == null)
            throw unavailable("BROKER_POSITIONS_MISSING");
        if (requirements.startingBalance() && snapshot.account().startingBalance() == null
                && (account == null || account.getStartingBalance() == null))
            throw unavailable("BROKER_STARTING_BALANCE_MISSING");
        if (requirements.closedDeals()
                && (snapshot.dealAvailability() == RiskFactsProvider.DealAvailability.UNAVAILABLE_OR_ABSENT
                || snapshot.dealAvailability() == RiskFactsProvider.DealAvailability.TRUNCATED))
            throw unavailable("BROKER_DEAL_HISTORY_UNAVAILABLE");
    }

    static Map<String, BigDecimal> reconstructStartBalances(RiskFactsProvider.Snapshot snapshot, RiskDay day) {
        Map<String, BigDecimal> balances = new LinkedHashMap<>(snapshot.assetBalances());
        Map<String, List<RiskFactsProvider.LedgerEntry>> entriesByAsset = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (var entry : snapshot.ledgerEntries()) {
            if (entry == null || entry.occurredAt() == null || !day.contains(entry.occurredAt())
                    || entry.occurredAt().isAfter(snapshot.observedAt()) || blank(entry.asset())
                    || entry.amount() == null || entry.fee() == null || entry.balance() == null)
                throw unavailable("LEDGER_INTERVAL_INCOMPLETE");
            if (entry.sourceLedgerReference() == null || entry.sourceLedgerReference().isBlank())
                throw unavailable("LEDGER_PROVENANCE_INCOMPLETE");
            if (entry.fee().signum() < 0) throw unavailable("LEDGER_FEE_INVALID");
            entriesByAsset.computeIfAbsent(entry.asset(), ignored -> new ArrayList<>()).add(entry);
        }
        for (var assetEntries : entriesByAsset.entrySet()) {
            String balanceAsset = balances.keySet().stream().filter(asset -> asset.equalsIgnoreCase(assetEntries.getKey()))
                    .findFirst().orElseThrow(() -> unavailable("LEDGER_ASSET_BALANCE_MISSING"));
            List<RiskFactsProvider.LedgerEntry> entries = assetEntries.getValue();
            entries.sort(Comparator.comparing(RiskFactsProvider.LedgerEntry::occurredAt)
                    .thenComparing(RiskFactsProvider.LedgerEntry::sourceLedgerReference));
            for (int index = 1; index < entries.size(); index++) {
                var previous = entries.get(index - 1);
                var current = entries.get(index);
                BigDecimal expected = previous.balance().add(current.amount()).subtract(current.fee());
                if (expected.compareTo(current.balance()) != 0)
                    throw unavailable("LEDGER_RUNNING_BALANCE_MISMATCH");
            }
            var last = entries.get(entries.size() - 1);
            if (balances.get(balanceAsset) == null || balances.get(balanceAsset).compareTo(last.balance()) != 0)
                throw unavailable("LEDGER_TERMINAL_BALANCE_MISMATCH");
            var first = entries.get(0);
            balances.put(balanceAsset, first.balance().subtract(first.amount()).add(first.fee()));
        }
        balances.entrySet().removeIf(entry -> entry.getValue() == null || entry.getValue().signum() == 0);
        return Map.copyOf(balances);
    }

    static Map<String, BigDecimal> reconstructStartBalances(BrokerRiskFactsPort.Snapshot snapshot, RiskDay day) {
        return reconstructStartBalances(RiskFactsProvider.fromBroker(snapshot), day);
    }

    ClosedPnl closedPnl(RiskFactsProvider.Snapshot snapshot, String currency, RiskDay riskDay) {
        if (snapshot.dealAvailability() == RiskFactsProvider.DealAvailability.UNAVAILABLE_OR_ABSENT
                || snapshot.dealAvailability() == RiskFactsProvider.DealAvailability.TRUNCATED) {
            return new ClosedPnl(Optional.empty(), List.of());
        }
        BigDecimal total = BigDecimal.ZERO;
        List<String> payloads = new ArrayList<>();
        for (var trade : snapshot.closedTrades()) {
            if (!riskDay.contains(trade.closedAt()) || trade.realizedPnl() == null || trade.fee() == null
                    || trade.fee().signum() < 0 || blank(trade.settlementAsset()))
                throw unavailable("CLOSED_TRADE_FACT_INCOMPLETE");
            MarketValuationPort.Snapshot valuation = market.value(currency, trade.closedAt(), List.of(),
                    List.of(new MarketValuationPort.Asset("pnl", trade.settlementAsset()),
                            new MarketValuationPort.Asset("fee", trade.settlementAsset())),
                    MarketValuationPort.FreshnessRequirement.t0());
            requireComplete(valuation, "CLOSED_TRADE_CONVERSION_UNAVAILABLE");
            payloads.add(valuation.sourcePayload());
            total = total.add(trade.realizedPnl().multiply(fact(valuation, "pnl").value()))
                    .subtract(trade.fee().multiply(fact(valuation, "fee").value()));
        }
        return new ClosedPnl(Optional.of(total), List.copyOf(payloads));
    }

    private List<PositionSnapshot> positions(List<RiskFactsProvider.Position> brokerPositions,
                                               MarketValuationPort.Snapshot valuation, String currency,
                                               BigDecimal marginConversionRate, boolean allowUnprotected,
                                               com.hope.trading.trading_core.model.Account account) {
        List<PositionSnapshot> result = new ArrayList<>();
        for (var position : brokerPositions) {
            if (position.positionId() == null || position.signedQuantity() == null
                    || position.signedQuantity().signum() == 0 || position.entryPrice() == null
                    || position.margin() == null || position.protectionStatus() == null) {
                throw unavailable("POSITION_PROTECTION_INCOMPLETE");
            }
            if (position.protectionStatus() == com.hope.trading.risk.domain.RiskTypes.ProtectionStatus.UNPROTECTED) {
                if (!allowUnprotected) throw unavailable("POSITION_PROTECTION_INCOMPLETE");
            } else if (position.protectionStatus() != com.hope.trading.risk.domain.RiskTypes.ProtectionStatus.PROTECTED) {
                throw unavailable("POSITION_PROTECTION_INCOMPLETE");
            } else if (position.protectiveStops() == null || position.protectiveStops().stream().anyMatch(stop -> stop == null || stop.quantity() == null
                    || stop.quantity().signum() <= 0 || stop.stopPrice() == null || stop.stopPrice().signum() <= 0)) {
                throw unavailable("POSITION_PROTECTION_INCOMPLETE");
            } else {
                BigDecimal protectedTotal = position.protectiveStops().stream().map(RiskFactsProvider.Stop::quantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                if (protectedTotal.compareTo(position.signedQuantity().abs()) != 0)
                    throw unavailable("POSITION_PROTECTION_AMBIGUOUS");
            }
            var price = fact(valuation, "position:" + position.positionId());
            if (price.value() == null || price.value().signum() <= 0
                    || price.sourcePrice() == null || price.sourcePrice().signum() <= 0
                    || price.quoteToReportingRate() == null || price.quoteToReportingRate().signum() <= 0
                    || blank(price.sourceProvenance())
                    || price.sourcePrice().multiply(price.quoteToReportingRate()).compareTo(price.value()) != 0)
                throw unavailable("POSITION_PRICE_PROVENANCE_INCOMPLETE");
            InstrumentFinancialContract contract = positionContract(position, account);
            if (contract != null && contract.productType() == InstrumentProductType.CFD) {
                CfdRiskProjectionService.Position projection = cfdRisk.projectPosition(contract,
                        position.signedQuantity(), position.entryPrice(), position.protectiveStops(), price,
                        valuation.sourceVersion(), currency);
                result.add(new PositionSnapshot(position.positionId(), position.instrument(), position.signedQuantity(),
                        projection.marketValue(), projection.lossAtStop(),
                         position.margin() == null ? null : new Money(position.margin().multiply(marginConversionRate), currency),
                        position.protectionStatus()));
                continue;
            }
            BigDecimal conversion = price.quoteToReportingRate();
            BigDecimal loss = BigDecimal.ZERO;
            for (var stop : position.protectiveStops() == null ? List.<RiskFactsProvider.Stop>of() : position.protectiveStops()) {
                BigDecimal distance = position.signedQuantity().signum() > 0
                        ? price.sourcePrice().subtract(stop.stopPrice())
                        : stop.stopPrice().subtract(price.sourcePrice());
                // The stop remains protective evidence after the market crosses it.
                // Do not turn that valid broker state into a context failure; there
                // is no additional loss distance between the current price and stop.
                loss = loss.add(distance.max(BigDecimal.ZERO).multiply(stop.quantity()).multiply(conversion));
            }
            result.add(new PositionSnapshot(position.positionId(), position.instrument(), position.signedQuantity(),
                    new Money(position.signedQuantity().abs().multiply(price.value()), currency),
                     new Money(loss, currency), position.margin() == null ? null
                             : new Money(position.margin().multiply(marginConversionRate), currency),
                    position.protectionStatus()));
        }
        return List.copyOf(result);
    }

    private InstrumentFinancialContract positionContract(RiskFactsProvider.Position position,
                                                         com.hope.trading.trading_core.model.Account account) {
        if (account != null && account.getTrades() != null) {
            Trade trade = account.getTrades().stream().filter(candidate -> candidate != null
                    && (position.positionId().equals(candidate.getTradeId())
                    || (candidate.getBrokerPositionReference() != null
                    && candidate.getBrokerPositionReference().equals(position.sourcePositionReference()))))
                    .findFirst().orElse(null);
            if (trade != null && trade.getProductType() == InstrumentProductType.CFD) {
                return cfdRisk.fromTrade(trade);
            }
        }
        return financialContracts == null ? null : financialContracts.resolveIfCfd(position.instrument());
    }

    private static BigDecimal valueAssets(Map<String, BigDecimal> balances, MarketValuationPort.Snapshot valuation) {
        BigDecimal result = BigDecimal.ZERO;
        for (var balance : balances.entrySet()) result = result.add(balance.getValue().multiply(assetRate(valuation, balance.getKey())));
        return result;
    }

    private static BigDecimal assetRate(MarketValuationPort.Snapshot valuation, String asset) {
        return valuation.facts().stream().filter(f -> "ASSET".equals(f.type()) && asset.equalsIgnoreCase(f.asset()))
                .map(MarketValuationPort.Fact::value).findFirst().orElseThrow(() -> unavailable("FX_UNAVAILABLE"));
    }

    private static MarketValuationPort.Fact fact(MarketValuationPort.Snapshot valuation, String id) {
        return valuation.facts().stream().filter(f -> id.equals(f.id()) && "AVAILABLE".equals(f.status()) && f.value() != null)
                .findFirst().orElseThrow(() -> unavailable("VALUATION_FACT_UNAVAILABLE"));
    }

    private static void requireComplete(MarketValuationPort.Snapshot snapshot, String code) {
        if (snapshot == null || !snapshot.complete() || snapshot.sourceVersion() < 1
                || snapshot.facts().stream().anyMatch(f -> !"AVAILABLE".equals(f.status()) || f.value() == null))
            throw unavailable(code);
    }

    private static void validateBaseline(RiskPersistence.Baseline baseline, RiskDay riskDay, String currency) {
        if (baseline == null || baseline.version() < 1 || baseline.amount() == null
                || baseline.amount().signum() <= 0 || !currency.equals(baseline.reportingCurrency())
                || !riskDay.startsAt().equals(baseline.startsAt()) || !riskDay.endsAt().equals(baseline.endsAt())
                || baseline.payloadSchemaVersion() < 1 || blank(baseline.payload())) {
            throw unavailable("RISK_DAY_BASELINE_INVALID");
        }
    }

    private static String instrumentName(String factId, TradePlanRiskPort.Snapshot plan,
                                         RiskFactsProvider.Snapshot broker) {
        if ("proposed".equals(factId)) return plan.instrument().toUpperCase();
        if (factId.startsWith("position:")) {
            UUID id = UUID.fromString(factId.substring("position:".length()));
            return broker.positions().stream().filter(p -> id.equals(p.positionId())).findFirst()
                    .orElseThrow(() -> unavailable("POSITION_MARKET_FACT_UNKNOWN")).instrument().toUpperCase();
        }
        throw unavailable("MARKET_FACT_UNKNOWN");
    }

    private Response response(TradePlanRiskPort.Snapshot plan, UUID accountId, RiskValidationResult result,
                              Map<String, Long> versions) {
        List<Reason> violations = result.violations().stream().map(this::reason).toList();
        List<Reason> warnings = result.warnings().stream().map(this::reason).toList();
        Map<String, BigDecimal> metrics = new LinkedHashMap<>();
        if (result.globalMetrics().positionRiskRatio() != null)
            metrics.put("positionRiskRatio", result.globalMetrics().positionRiskRatio().value());
        if (result.globalMetrics().exposureRatio() != null)
            metrics.put("exposureRatio", result.globalMetrics().exposureRatio().value());
        if (result.globalMetrics().dailyDrawdownRatio() != null)
            metrics.put("dailyDrawdownRatio", result.globalMetrics().dailyDrawdownRatio().value());
        result.globalMetrics().totalDrawdownRatio()
                .ifPresent(value -> metrics.put("totalDrawdownRatio", value.value()));
        var trace = result.trace();
        return new Response(trace.evaluationId(), plan.tradePlanId(), plan.tradePlanVersion(), accountId,
                result.evaluationStatus().name(), result.decision().map(Enum::name).orElse(null),
                result.decision().filter(d -> d == RiskDecision.APPROVED || d == RiskDecision.APPROVED_WITH_WARNINGS).isPresent(),
                violations, warnings, metrics, result.evaluatedAt(), new Trace(trace.correlationId(),
                trace.engineVersion(), trace.policyVersions(), trace.ruleVersions(), versions));
    }

    private Reason reason(com.hope.trading.risk.rule.RiskRuleResult result) {
        return new Reason(result.ruleId(), result.ruleVersion(), result.severity().name(),
                result.explanation().code(), result.metrics());
    }

    private static TradeDirection direction(String value) {
        try { return TradeDirection.valueOf(value); }
        catch (RuntimeException invalid) { throw unavailable("PLAN_DIRECTION_INVALID"); }
    }
    private static BigDecimal positive(BigDecimal value, String code) {
        if (value == null || value.signum() <= 0) throw unavailable(code); return value;
    }
    private static BigDecimal positiveOrZero(BigDecimal value, String code) {
        if (value == null || value.signum() < 0) throw unavailable(code); return value;
    }
    private static ContextUnavailable unavailable(String code) { return new ContextUnavailable(code); }
    private static final class ContextUnavailable extends RuntimeException {
        private final String code;
        private ContextUnavailable(String code) { super(code); this.code = code; }
    }
    static record ClosedPnl(Optional<BigDecimal> amount, List<String> marketPayloads) { }
}
