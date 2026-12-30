package com.hope.trading.trading_core.tradereview;

import com.hope.trading.trading_core.agent.model.AgentIdentity;
import com.hope.trading.trading_core.agent.model.AgentType;
import com.hope.trading.trading_core.agent.repository.AgentIdentityRepository;
import com.hope.trading.trading_core.broker.dto.BrokerDealSnapshotV2Dto;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.execution.application.service.TradeOutcomeService;
import com.hope.trading.trading_core.execution.domain.aggregate.BrokerOrder;
import com.hope.trading.trading_core.execution.domain.aggregate.ExecutionAttempt;
import com.hope.trading.trading_core.execution.domain.aggregate.ExecutionIntent;
import com.hope.trading.trading_core.execution.domain.model.ExecutionParameters;
import com.hope.trading.trading_core.execution.domain.valueobject.IdempotencyKey;
import com.hope.trading.trading_core.execution.domain.model.RiskApprovalReference;
import com.hope.trading.trading_core.execution.domain.model.TradePlanReference;
import com.hope.trading.trading_core.execution.domain.repository.BrokerOrderRepositoryPort;
import com.hope.trading.trading_core.execution.domain.repository.ExecutionAttemptRepositoryPort;
import com.hope.trading.trading_core.execution.domain.repository.ExecutionIntentRepositoryPort;
import com.hope.trading.trading_core.execution.domain.repository.TradeOutcomeRepositoryPort;
import com.hope.trading.trading_core.execution.domain.valueobject.BrokerOrderId;
import com.hope.trading.trading_core.execution.domain.valueobject.ExecutionAttemptId;
import com.hope.trading.trading_core.execution.domain.valueobject.ExecutionIntentId;
import com.hope.trading.trading_core.helper.TradeStatus;
import com.hope.trading.trading_core.helper.TradeType;
import com.hope.trading.trading_core.helper.Role;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.Trade;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.repository.TradeRepository;
import com.hope.trading.trading_core.repository.UserRepository;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import com.hope.trading.trading_core.shared.domain.model.QuantityUnit;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationFixture;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationRepository;
import com.hope.trading.trading_core.tradereview.IdeaClient.Idea;
import com.hope.trading.trading_core.tradereview.TradeReview.CostsProblem;
import com.hope.trading.trading_core.tradereview.TradeReview.Difference;
import com.hope.trading.trading_core.tradereview.TradeReview.Fate;
import com.hope.trading.trading_core.tradereview.TradeReview.IdeaWithoutTrade;
import com.hope.trading.trading_core.tradereview.TradeReview.ReviewedTrade;
import com.hope.trading.trading_core.tradereview.TradeReview.RiskProblem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TradeReviewTest {
    private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");
    private static final Instant FROM = NOW.minusSeconds(86_400);
    private static final Instant UNTIL = NOW.plusSeconds(86_400);

    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired TradeRepository trades;
    @Autowired BrokerAccountRepository brokerAccounts;
    @Autowired ExecutionIntentRepositoryPort intents;
    @Autowired ExecutionAttemptRepositoryPort attempts;
    @Autowired BrokerOrderRepositoryPort orders;
    @Autowired TradeOutcomeRepositoryPort outcomes;
    @Autowired TradeOutcomeService acknowledgements;
    @Autowired AgentIdentityRepository agents;
    @Autowired AgentPlanPreparationRepository preparations;
    @Autowired BrokerDealRepository storedDeals;
    @Autowired BrokerDealService deals;
    @Autowired TradeReviewService reviews;
    @MockitoBean IdeaClient ideas;

    private final List<Idea> kept = new ArrayList<>();
    private UUID ownerId;
    private Account account;
    private BrokerAccount brokerAccount;

    @BeforeEach
    void openAccount() {
        User user = new User();
        user.setUsername("review-" + UUID.randomUUID());
        user.setEmail(UUID.randomUUID() + "@test.local");
        user.setPassword("x");
        user.setRole(Role.ROLE_USER);
        ownerId = users.saveAndFlush(user).getUserId();
        brokerAccount = brokerAccounts.save(BrokerAccount.importConnected(UUID.randomUUID(), ownerId,
                BrokerAccountService.CTRADER_PROVIDER, ExecutionMode.LIVE, "FTMO", UUID.randomUUID().toString(), NOW));
        account = new Account();
        account.setName("FTMO");
        account.setBroker(UUID.randomUUID().toString());
        account.setBaseCurrency("USD");
        account.setEquity(new BigDecimal("100000"));
        account.setPeakEquity(new BigDecimal("100000"));
        account.setBrokerAccountId(brokerAccount.id());
        account.setUser(user);
        account = accounts.saveAndFlush(account);
        when(ideas.checkedBetween(any(), any(), any())).thenAnswer(call -> List.copyOf(kept));
    }

    @Test
    void attachesEachTradeToTheOrderThatOpenedIt() {
        UUID firstPlan = order("order-1", "100");
        UUID secondPlan = order("order-2", "50");
        Trade first = closedTrade("position-1", "1.1000", "1.1020");
        Trade second = closedTrade("position-2", "1.1000", "1.0990");
        List<BrokerDealSnapshotV2Dto> reported = List.of(
                opening("deal-3", "position-2", "order-2", "10000"), closing("deal-4", "position-2", "10000", "-10"),
                opening("deal-1", "position-1", "order-1", "10000"), closing("deal-2", "position-1", "10000", "20"));

        record(reported);
        long version = storedDeals.count();
        record(reported);

        assertThat(storedDeals.count()).isEqualTo(version).isEqualTo(4);
        assertThat(outcomes.findByTradeId(first.getTradeId()).orElseThrow().tradePlanId()).isEqualTo(firstPlan);
        assertThat(outcomes.findByTradeId(second.getTradeId()).orElseThrow().tradePlanId()).isEqualTo(secondPlan);
    }

    @Test
    void countsEveryCostOfAPositionClosedInSeveralParts() {
        order("order-1", "100");
        Trade trade = closedTrade("position-1", "1.1000", "1.1020");
        record(List.of(opening("deal-1", "position-1", "order-1", "10000"),
                closing("deal-2", "position-1", "4000", "8")));
        assertThat(only().costsProblem()).isEqualTo(CostsProblem.DEALS_MISSING);
        assertThat(only().netResult()).isNull();
        assertThat(only().resultInR()).isNull();

        record(List.of(closing("deal-3", "position-1", "6000", "92")));

        ReviewedTrade reviewed = only();
        assertThat(reviewed.tradeId()).isEqualTo(trade.getTradeId());
        assertThat(reviewed.grossResult()).isEqualByComparingTo("100");
        assertThat(reviewed.fee()).isEqualByComparingTo("7.5");
        assertThat(reviewed.swap()).isEqualByComparingTo("-1");
        assertThat(reviewed.netResult()).isEqualByComparingTo("91.5");
        assertThat(reviewed.resultInR()).isEqualByComparingTo("0.92");
        assertThat(reviewed.riskProblem()).isNull();
        assertThat(reviewed.idea()).isNull();
        TradeReview.Totals totals = review().totals();
        assertThat(totals.netResult()).isEqualByComparingTo("91.5");
        assertThat(totals.averageInR()).as("too few trades").isNull();
    }

    @Test
    void neverInventsAMissingCostOrRisk() {
        closedTrade("position-1", "1.1000", "1.1020");
        BrokerDealSnapshotV2Dto withoutFee = new BrokerDealSnapshotV2Dto("deal-1", "position-1", "EUR/USD", "USD", "BUY",
                new BigDecimal("10000"), new BigDecimal("1.1"), null, null, null, NOW, false, "order-9");
        record(List.of(withoutFee, closing("deal-2", "position-1", "10000", "20")));
        assertThat(only().costsProblem()).isEqualTo(CostsProblem.DEALS_MISSING);
        assertThat(only().riskProblem()).isEqualTo(RiskProblem.NO_PLAN);

        record(List.of(opening("deal-1", "position-1", "order-9", "10000")));
        assertThat(only().netResult()).isEqualByComparingTo("14.5");
        assertThat(only().resultInR()).isNull();

        account.getTrades().getFirst().setQuoteCurrency("JPY");
        assertThat(only().costsProblem()).isEqualTo(CostsProblem.CONVERSION_FEE_UNKNOWN);
        assertThat(only().netResult()).isNull();
        assertThat(only().fee()).as("the known part").isEqualByComparingTo("5");
    }

    @Test
    void explainsTheDifferenceWithTheIdeaInThreePartsThatAddUp() {
        UUID planId = order("order-1", "100");
        Idea idea = idea("MARKET_INTELLIGENCE", "3", false);
        when(ideas.find(ownerId, List.of(idea.ideaId()))).thenReturn(List.of(idea));
        link(planId, idea, "1.1002");
        closedTrade("position-1", "1.1010", "1.1050");
        record(List.of(opening("deal-1", "position-1", "order-1", "10000"),
                closing("deal-2", "position-1", "10000", "150")));

        ReviewedTrade reviewed = only();
        assertThat(reviewed.idea()).isEqualTo(idea);
        assertThat(reviewed.resultInR()).isEqualByComparingTo("1.45");
        Difference difference = reviewed.difference();
        assertThat(difference.total()).isEqualByComparingTo("-1.55");
        // The idea was at 1.1000, 10 pips better, and 1 R is the 100 pips from 1.1002 to 1.0902.
        assertThat(difference.entryPrice()).isEqualByComparingTo("-0.10");
        assertThat(difference.costs()).isEqualByComparingTo("-0.06");
        assertThat(difference.rest()).isEqualByComparingTo("-1.39");
        assertThat(difference.entryPrice().add(difference.costs()).add(difference.rest()))
                .isEqualByComparingTo(difference.total());
        assertThat(review().ideasWithoutTrade()).isEmpty();
    }

    @Test
    void saysWhatBecameOfTheIdeasWithoutATrade() {
        Idea dropped = keep(idea("CLAUDE", "-1", false));
        keep(idea("CLAUDE", "2", true));
        Idea planned = keep(idea("TRADER", null, false));
        link(UUID.randomUUID(), planned, "1.1");
        Idea sent = keep(idea("TRADER", "1", false));
        link(order("order-1", "100"), sent, "1.1");

        TradeReview review = review();
        assertThat(review.executionMode()).isEqualTo(ExecutionMode.LIVE);
        assertThat(review.trades()).isEmpty();
        assertThat(review.ideasWithoutTrade()).extracting(item -> item.idea().ideaId(), IdeaWithoutTrade::fate)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(dropped.ideaId(), Fate.NO_PLAN),
                        org.assertj.core.groups.Tuple.tuple(planned.ideaId(), Fate.PLAN_WITHOUT_ORDER),
                        org.assertj.core.groups.Tuple.tuple(sent.ideaId(), Fate.ORDER_WITHOUT_TRADE));
    }

    @Test
    void keepsTheRealResultsWhenTheIdeasCannotBeRead() {
        when(ideas.checkedBetween(any(), any(), any())).thenThrow(new IllegalStateException("down"));
        closedTrade("position-1", "1.1000", "1.1020");
        record(List.of(opening("deal-1", "position-1", "order-1", "10000"),
                closing("deal-2", "position-1", "10000", "20")));

        TradeReview review = review();
        assertThat(review.ideasRead()).isFalse();
        assertThat(review.ideasWithoutTrade()).isEmpty();
        assertThat(review.trades().getFirst().netResult()).isEqualByComparingTo("14.5");
    }

    private TradeReview review() {
        return reviews.review(account, ownerId, FROM, UNTIL);
    }

    private ReviewedTrade only() {
        assertThat(review().trades()).hasSize(1);
        return review().trades().getFirst();
    }

    private void record(List<BrokerDealSnapshotV2Dto> reported) {
        deals.record(brokerAccount.id(), account.getAccountId(), reported, NOW);
    }

    /** A purchase with its stop 100 pips below 1.1002. */
    private UUID order(String externalOrderId, String risk) {
        UUID planId = UUID.randomUUID();
        ExecutionIntent intent = intents.save(ExecutionIntent.create(new ExecutionIntentId(UUID.randomUUID()),
                new TradePlanReference(planId, 1),
                new RiskApprovalReference(UUID.randomUUID(), RiskApprovalReference.Decision.APPROVED, NOW),
                new IdempotencyKey(externalOrderId + UUID.randomUUID()), ownerId, brokerAccount.id(),
                account.getAccountId(), new ExecutionParameters("EUR/USD", ExecutionParameters.Side.BUY,
                        ExecutionParameters.OrderType.MARKET, new BigDecimal("10000"), null, new BigDecimal("1.0902"),
                        List.of(new BigDecimal("1.13")), new BigDecimal(risk), new BigDecimal("3")),
                List.of(), NOW, NOW.plusSeconds(600)));
        ExecutionAttempt attempt = attempts.save(ExecutionAttempt.create(new ExecutionAttemptId(UUID.randomUUID()),
                intent.id(), 1, NOW, UUID.randomUUID()));
        BrokerOrder order = orders.save(BrokerOrder.acknowledged(new BrokerOrderId(UUID.randomUUID()), intent.id(),
                attempt.id(), externalOrderId, NOW));
        acknowledgements.acknowledge(intent, order, NOW);
        return planId;
    }

    private Trade closedTrade(String position, String entry, String exit) {
        Trade trade = Trade.builder().symbol("EUR/USD").type(TradeType.BUY).entryPrice(new BigDecimal(entry))
                .exitPrice(new BigDecimal(exit)).quantity(new BigDecimal("10000"))
                .productType(InstrumentProductType.CFD).baseCurrency("EUR").quoteCurrency("USD")
                .quantityUnit(QuantityUnit.UNDERLYING_UNITS).contractMultiplier(BigDecimal.ONE).pricePrecision(5)
                .quantityPrecision(0).minimumQuantity(BigDecimal.ONE).quantityIncrement(BigDecimal.ONE)
                .contractSourceId("EUR/USD").contractSourceVersion(1L).contractObservedAt(NOW)
                .tradeStatus(TradeStatus.CLOSED).openedAt(NOW).closedAt(NOW.plusSeconds(60))
                .brokerPositionReference(position).build();
        account.addTrade(trade);
        accounts.saveAndFlush(account);
        return trades.findFirstByAccount_AccountIdAndBrokerPositionReference(account.getAccountId(), position)
                .orElseThrow();
    }

    private static BrokerDealSnapshotV2Dto opening(String deal, String position, String order, String quantity) {
        return new BrokerDealSnapshotV2Dto(deal, position, "EUR/USD", "USD", "BUY", new BigDecimal(quantity),
                new BigDecimal("1.1"), new BigDecimal("2.5"), null, null, NOW, false, order);
    }

    /** Every closing deal has a swap of -0.5 and a fee of 2.5. */
    private static BrokerDealSnapshotV2Dto closing(String deal, String position, String quantity, String result) {
        return new BrokerDealSnapshotV2Dto(deal, position, "EUR/USD", "USD", "SELL", new BigDecimal(quantity),
                new BigDecimal("1.1"), new BigDecimal("2.5"), new BigDecimal("-0.5"), new BigDecimal(result),
                NOW.plusSeconds(60), true, "close-" + deal);
    }

    private Idea keep(Idea idea) {
        kept.add(idea);
        return idea;
    }

    private static Idea idea(String origin, String r, boolean revised) {
        return new Idea(UUID.randomUUID(), origin, UUID.randomUUID(), "EUR/USD", "LONG", NOW, NOW.plusSeconds(3600),
                new BigDecimal("1.1000"), new BigDecimal("1.0900"), new BigDecimal("1.1300"), revised,
                r == null ? null : "CLOSED_AFTER_TIME", null, r == null ? null : new BigDecimal(r));
    }

    private void link(UUID planId, Idea idea, String referencePrice) {
        AgentIdentity agent = agents.save(AgentIdentity.register(ownerId, "Claude", AgentType.OPENCODE, NOW));
        preparations.saveAndFlush(AgentPlanPreparationFixture.created(planId, agent.id(), ownerId, brokerAccount.id(),
                account.getAccountId(), new BigDecimal(referencePrice), idea.ideaId(), NOW));
    }
}
