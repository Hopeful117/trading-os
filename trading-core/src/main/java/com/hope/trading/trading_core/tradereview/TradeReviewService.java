package com.hope.trading.trading_core.tradereview;

import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.execution.domain.aggregate.BrokerOrder;
import com.hope.trading.trading_core.execution.domain.aggregate.ExecutionIntent;
import com.hope.trading.trading_core.execution.domain.aggregate.TradeOutcome;
import com.hope.trading.trading_core.execution.domain.model.ExecutionPurpose;
import com.hope.trading.trading_core.execution.domain.repository.BrokerOrderRepositoryPort;
import com.hope.trading.trading_core.execution.domain.repository.ExecutionIntentRepositoryPort;
import com.hope.trading.trading_core.execution.domain.repository.TradeOutcomeRepositoryPort;
import com.hope.trading.trading_core.execution.domain.valueobject.ExecutionIntentId;
import com.hope.trading.trading_core.helper.TradeType;
import com.hope.trading.trading_core.market_data.service.InstrumentFinancialContractResolver;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.Trade;
import com.hope.trading.trading_core.repository.TradeRepository;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationEntity;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationRepository;
import com.hope.trading.trading_core.tradereview.IdeaClient.Idea;
import com.hope.trading.trading_core.tradereview.TradeReview.CostsProblem;
import com.hope.trading.trading_core.tradereview.TradeReview.Difference;
import com.hope.trading.trading_core.tradereview.TradeReview.Fate;
import com.hope.trading.trading_core.tradereview.TradeReview.IdeaWithoutTrade;
import com.hope.trading.trading_core.tradereview.TradeReview.ReviewedTrade;
import com.hope.trading.trading_core.tradereview.TradeReview.RiskProblem;
import com.hope.trading.trading_core.tradereview.TradeReview.Totals;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Compares the closed trades of an account with their plans and ideas. It changes nothing (Story 0313). */
@Service
@RequiredArgsConstructor
@Slf4j
public class TradeReviewService {
    /** As for the ideas of Market Intelligence: with fewer trades, an average mostly shows luck. */
    static final int TRADES_FOR_AN_AVERAGE = 30;
    private static final int R_DECIMALS = 2;

    private final TradeRepository trades;
    private final BrokerAccountRepository brokerAccounts;
    private final TradeOutcomeRepositoryPort outcomes;
    private final ExecutionIntentRepositoryPort intents;
    private final BrokerOrderRepositoryPort orders;
    private final BrokerDealRepository deals;
    private final AgentPlanPreparationRepository preparations;
    private final InstrumentFinancialContractResolver contracts;
    private final IdeaClient ideas;

    /** The account belongs to this owner. */
    public TradeReview review(Account account, UUID ownerId, Instant from, Instant until) {
        ExecutionMode mode = account.getBrokerAccountId() == null ? null
                : brokerAccounts.findById(account.getBrokerAccountId()).map(BrokerAccount::executionMode).orElse(null);
        List<Trade> closed = trades.findByAccount_AccountIdAndClosedAtGreaterThanEqualAndClosedAtLessThan(
                        account.getAccountId(), from, until).stream()
                .sorted(Comparator.comparing(Trade::getClosedAt).reversed()).toList();
        Map<UUID, List<TradeOutcome>> outcomesByTrade = outcomes.findByAccountId(account.getAccountId()).stream()
                .filter(outcome -> outcome.tradeId() != null)
                .collect(Collectors.groupingBy(TradeOutcome::tradeId));
        List<AgentPlanPreparationEntity> linked = preparations.findByOwnerUserIdAndIdeaIdIsNotNull(ownerId).stream()
                .filter(preparation -> preparation.tradePlanId() != null).toList();
        Map<UUID, AgentPlanPreparationEntity> linkedByPlan = linked.stream().collect(Collectors.toMap(
                AgentPlanPreparationEntity::tradePlanId, Function.identity(), (first, second) -> first));

        Map<UUID, Idea> read = readIdeas(ownerId, from, until, closed, outcomesByTrade, linked, linkedByPlan);
        Map<UUID, Costs> costs = mode == ExecutionMode.PAPER ? paperCosts(closed, outcomesByTrade)
                : brokerCosts(account, closed);
        List<ReviewedTrade> reviewed = closed.stream().map(trade -> reviewed(trade,
                outcomesByTrade.getOrDefault(trade.getTradeId(), List.of()),
                costs.getOrDefault(trade.getTradeId(), Costs.missing(CostsProblem.DEALS_MISSING)),
                linkedByPlan, read)).toList();
        return new TradeReview(from, until, account.getBaseCurrency(), mode, totals(reviewed), reviewed, read != null,
                read == null ? List.of() : withoutTrade(read.values(), linked, from, until));
    }

    private ReviewedTrade reviewed(Trade trade, List<TradeOutcome> opened, Costs costs,
                                   Map<UUID, AgentPlanPreparationEntity> linkedByPlan, Map<UUID, Idea> read) {
        BigDecimal net = costs.problem() == null ? costs.net() : null;
        TradeOutcome outcome = opened.size() == 1 ? opened.getFirst() : null;
        BigDecimal risk = outcome == null ? null : outcome.expectedMonetaryRisk();
        RiskProblem riskProblem = opened.isEmpty() ? RiskProblem.NO_PLAN
                : outcome == null ? RiskProblem.SEVERAL_ORDERS
                : risk == null || risk.signum() <= 0 ? RiskProblem.PLANNED_RISK_MISSING : null;
        BigDecimal inR = net == null || riskProblem != null ? null : inR(net, risk);
        AgentPlanPreparationEntity preparation = outcome == null ? null : linkedByPlan.get(outcome.tradePlanId());
        Idea idea = preparation == null || read == null ? null : read.get(preparation.ideaId());
        return new ReviewedTrade(trade.getTradeId(), trade.getSymbol(), direction(trade), trade.getQuantity().abs(),
                trade.getOpenedAt(), trade.getClosedAt(), trade.getEntryPrice(), trade.getExitPrice(),
                costs.gross() == null ? trade.getPnl() : costs.gross(), costs.fee(), costs.swap(), net, costs.problem(),
                outcome == null ? null : outcome.tradePlanId(), outcome == null ? null : outcome.tradePlanVersion(),
                risk, inR, riskProblem, preparation == null ? null : preparation.ideaId(), idea,
                idea == null || inR == null ? null : difference(trade, outcome, preparation, idea, inR,
                        inR(costs.swap().subtract(costs.fee()), risk)));
    }

    /** 1 R of price is the distance from the price of the plan to its stop, as for its planned risk. */
    private static Difference difference(Trade trade, TradeOutcome outcome, AgentPlanPreparationEntity preparation,
                                         Idea idea, BigDecimal tradeInR, BigDecimal costsInR) {
        if (idea.r() == null || outcome.stopLossPrice() == null || idea.entryPrice() == null) return null;
        BigDecimal oneR = preparation.referencePrice().subtract(outcome.stopLossPrice()).abs();
        if (oneR.signum() == 0) return null;
        BigDecimal better = trade.getType() == TradeType.BUY ? idea.entryPrice().subtract(trade.getEntryPrice())
                : trade.getEntryPrice().subtract(idea.entryPrice());
        BigDecimal entry = better.divide(oneR, R_DECIMALS, RoundingMode.HALF_UP);
        BigDecimal total = tradeInR.subtract(idea.r().setScale(R_DECIMALS, RoundingMode.HALF_UP));
        return new Difference(total, entry, costsInR, total.subtract(entry).subtract(costsInR));
    }

    private static BigDecimal inR(BigDecimal amount, BigDecimal risk) {
        return amount.divide(risk, R_DECIMALS, RoundingMode.HALF_UP);
    }

    private static String direction(Trade trade) {
        return trade.getType() == TradeType.BUY ? "LONG" : "SHORT";
    }

    private static Totals totals(List<ReviewedTrade> reviewed) {
        List<BigDecimal> net = reviewed.stream().map(ReviewedTrade::netResult).filter(Objects::nonNull).toList();
        List<BigDecimal> inR = reviewed.stream().map(ReviewedTrade::resultInR).filter(Objects::nonNull).toList();
        BigDecimal sum = sum(inR);
        return new Totals(reviewed.size(), net.size(), net.isEmpty() ? null : sum(net), inR.size(),
                inR.isEmpty() ? null : sum, inR.size() < TRADES_FOR_AN_AVERAGE ? null
                : sum.divide(BigDecimal.valueOf(inR.size()), R_DECIMALS, RoundingMode.HALF_UP), TRADES_FOR_AN_AVERAGE);
    }

    private static BigDecimal sum(List<BigDecimal> values) {
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private record Costs(BigDecimal gross, BigDecimal fee, BigDecimal swap, CostsProblem problem) {
        static Costs missing(CostsProblem problem) {
            return new Costs(null, null, null, problem);
        }

        BigDecimal net() {
            return gross.subtract(fee).add(swap);
        }
    }

    private Map<UUID, Costs> brokerCosts(Account account, List<Trade> closed) {
        Map<String, Trade> byPosition = closed.stream().filter(trade -> trade.getBrokerPositionReference() != null)
                .collect(Collectors.toMap(Trade::getBrokerPositionReference, Function.identity(),
                        (first, second) -> first));
        if (byPosition.isEmpty() || account.getBrokerAccountId() == null) return Map.of();
        Map<String, Boolean> sameCurrency = new HashMap<>();
        Map<UUID, Costs> costs = new HashMap<>();
        deals.findByBrokerAccountIdAndPositionReferenceIn(account.getBrokerAccountId(), byPosition.keySet()).stream()
                .collect(Collectors.groupingBy(BrokerDealEntity::positionReference))
                .forEach((position, own) -> {
                    Trade trade = byPosition.get(position);
                    costs.put(trade.getTradeId(), brokerCosts(own, account.getBaseCurrency(),
                            () -> sameCurrency.computeIfAbsent(trade.getSymbol(),
                                    symbol -> account.getBaseCurrency().equalsIgnoreCase(quoteCurrency(trade)))));
                });
        return costs;
    }

    private static Costs brokerCosts(List<BrokerDealEntity> own, String currency,
                                     BooleanSupplier sameCurrency) {
        BigDecimal opened = sum(own.stream().filter(deal -> !deal.closing()).map(BrokerDealEntity::quantity).toList());
        BigDecimal closed = sum(own.stream().filter(BrokerDealEntity::closing).map(BrokerDealEntity::quantity).toList());
        if (opened.signum() == 0 || opened.compareTo(closed) != 0
                || own.stream().anyMatch(deal -> !deal.currency().equalsIgnoreCase(currency))) {
            return Costs.missing(CostsProblem.DEALS_MISSING);
        }
        return new Costs(sum(own.stream().map(BrokerDealEntity::grossResult).toList()),
                sum(own.stream().map(BrokerDealEntity::fee).toList()),
                sum(own.stream().map(BrokerDealEntity::swap).toList()),
                sameCurrency.getAsBoolean() ? null : CostsProblem.CONVERSION_FEE_UNKNOWN);
    }

    /** A position closed before it was ever seen open has no contract of its own. */
    private String quoteCurrency(Trade trade) {
        if (trade.getQuoteCurrency() != null) return trade.getQuoteCurrency();
        try {
            return contracts.resolveForInstrument(trade.getSymbol())
                    .map(contract -> contract.quoteCurrency().value()).orElse(null);
        } catch (RuntimeException unresolved) {
            log.warn("Trade review could not read the currency of a market symbol={} errorType={}", trade.getSymbol(),
                    unresolved.getClass().getSimpleName());
            return null;
        }
    }

    /** A PAPER trade has only the fees of its two orders, and no overnight fee. */
    private Map<UUID, Costs> paperCosts(List<Trade> closed, Map<UUID, List<TradeOutcome>> outcomesByTrade) {
        if (closed.isEmpty()) return Map.of();
        Map<UUID, ExecutionIntent> exits = intents.findAll().stream()
                .filter(intent -> intent.purpose() == ExecutionPurpose.EXIT && intent.targetTradeId().isPresent())
                .collect(Collectors.toMap(intent -> intent.targetTradeId().get(), Function.identity(),
                        (first, second) -> first.updatedAt().isAfter(second.updatedAt()) ? first : second));
        Map<UUID, Costs> costs = new HashMap<>();
        for (Trade trade : closed) {
            List<TradeOutcome> opened = outcomesByTrade.getOrDefault(trade.getTradeId(), List.of());
            ExecutionIntent exit = exits.get(trade.getTradeId());
            if (opened.size() != 1 || exit == null || trade.getPnl() == null) continue;
            Optional<BigDecimal> entryFee = fees(new ExecutionIntentId(opened.getFirst().executionIntentId()));
            Optional<BigDecimal> exitFee = fees(exit.id());
            if (entryFee.isEmpty() || exitFee.isEmpty()) continue;
            costs.put(trade.getTradeId(), new Costs(trade.getPnl(), entryFee.get().add(exitFee.get()),
                    BigDecimal.ZERO, null));
        }
        return costs;
    }

    private Optional<BigDecimal> fees(ExecutionIntentId intentId) {
        return orders.findByIntentId(intentId).map(BrokerOrder::fills).filter(fills -> !fills.isEmpty())
                .map(fills -> sum(fills.stream().map(BrokerOrder.Fill::fee).toList()));
    }

    /** Null when Market Intelligence does not answer: the real results stay readable. */
    private Map<UUID, Idea> readIdeas(UUID ownerId, Instant from, Instant until, List<Trade> closed,
                                      Map<UUID, List<TradeOutcome>> outcomesByTrade,
                                      List<AgentPlanPreparationEntity> linked,
                                      Map<UUID, AgentPlanPreparationEntity> linkedByPlan) {
        Set<UUID> needed = Stream.concat(
                closed.stream().flatMap(trade -> outcomesByTrade.getOrDefault(trade.getTradeId(), List.of()).stream())
                        .map(outcome -> linkedByPlan.get(outcome.tradePlanId())).filter(Objects::nonNull),
                linked.stream().filter(preparation -> within(preparation.createdAt(), from, until)))
                .map(AgentPlanPreparationEntity::ideaId).collect(Collectors.toSet());
        try {
            Map<UUID, Idea> read = new LinkedHashMap<>();
            ideas.checkedBetween(ownerId, from.toString(), until.toString())
                    .forEach(idea -> read.put(idea.ideaId(), idea));
            List<UUID> others = needed.stream().filter(ideaId -> !read.containsKey(ideaId)).toList();
            if (!others.isEmpty()) ideas.find(ownerId, others).forEach(idea -> read.put(idea.ideaId(), idea));
            return read;
        } catch (RuntimeException exception) {
            log.warn("Trade review could not read the ideas errorType={}", exception.getClass().getSimpleName());
            return null;
        }
    }

    /** An idea replaced within the hour does not count, unless a plan used it. */
    private List<IdeaWithoutTrade> withoutTrade(Collection<Idea> read, List<AgentPlanPreparationEntity> linked,
                                                Instant from, Instant until) {
        Map<UUID, List<AgentPlanPreparationEntity>> plansByIdea =
                linked.stream().collect(Collectors.groupingBy(AgentPlanPreparationEntity::ideaId));
        List<IdeaWithoutTrade> result = new ArrayList<>();
        Map<UUID, TradeOutcome> outcomeByPlan = new HashMap<>();
        linked.stream().map(AgentPlanPreparationEntity::tradingAccountId).distinct()
                .flatMap(accountId -> outcomes.findByAccountId(accountId).stream())
                .forEach(outcome -> outcomeByPlan.merge(outcome.tradePlanId(), outcome,
                        (first, second) -> first.tradeId() != null ? first : second));
        for (Idea idea : read) {
            if (!within(idea.checkedAt(), from, until)) continue;
            List<AgentPlanPreparationEntity> plans = plansByIdea.getOrDefault(idea.ideaId(), List.of());
            if (plans.isEmpty()) {
                if (!idea.revised()) result.add(new IdeaWithoutTrade(idea, Fate.NO_PLAN, null, null));
                continue;
            }
            List<AgentPlanPreparationEntity> sent =
                    plans.stream().filter(plan -> outcomeByPlan.containsKey(plan.tradePlanId())).toList();
            if (sent.stream().anyMatch(plan -> outcomeByPlan.get(plan.tradePlanId()).tradeId() != null)) continue;
            AgentPlanPreparationEntity plan = sent.isEmpty() ? plans.getLast() : sent.getLast();
            result.add(new IdeaWithoutTrade(idea, sent.isEmpty() ? Fate.PLAN_WITHOUT_ORDER : Fate.ORDER_WITHOUT_TRADE,
                    plan.tradePlanId(), plan.tradePlanVersion()));
        }
        result.sort(Comparator.comparing((IdeaWithoutTrade item) -> item.idea().checkedAt()).reversed());
        return result;
    }

    private static boolean within(Instant at, Instant from, Instant until) {
        return !at.isBefore(from) && at.isBefore(until);
    }
}
