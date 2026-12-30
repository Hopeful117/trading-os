package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.trading_core.agent.application.AgentAuthorizationService;
import com.hope.trading.trading_core.agent.model.AgentPermission;
import com.hope.trading.trading_core.agent.model.AgentResourceType;
import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.agent.repository.AgentIdentityRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.market_data.dto.MarketConstraints;
import com.hope.trading.trading_core.market_data.dto.MarketResponse;
import com.hope.trading.trading_core.market_data.dto.MarketState;
import com.hope.trading.trading_core.market_data.helper.MarketProvider;
import com.hope.trading.trading_core.market_data.service.InstrumentFinancialContractMapper;
import com.hope.trading.trading_core.market_data.service.MarketService;
import com.hope.trading.trading_core.market_data.valuation.MarketValuationPort;
import com.hope.trading.trading_core.market_data.valuation.ReadOnlyMarketValuationPort;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.CfdRiskProjectionService;
import com.hope.trading.trading_core.risk.application.PositionLimitsService;
import com.hope.trading.trading_core.risk.application.PositionLimitsService.PositionLimits;
import com.hope.trading.trading_core.risk.application.RiskEvaluationException;
import com.hope.trading.trading_core.security.AgentPrincipal;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.Direction;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.EntryType;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.Request;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.Target;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationEntity.Status;
import com.hope.trading.trading_core.tradeplanning.api.ManualTradePlanRequest;
import com.hope.trading.trading_core.tradeplanning.application.ManualTradePlanException;
import com.hope.trading.trading_core.tradeplanning.application.ManualTradePlanOrchestrationService;
import com.hope.trading.trading_core.tradeplanning.application.OpportunityTradePlanOrchestrationService;
import com.hope.trading.trading_core.tradeplanning.infrastructure.MarketIntelligenceTradePlanningClient.PlanTransport;
import com.hope.trading.trading_core.tradereview.IdeaClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentPlanPreparationServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");
    private static final String KEY = "plan-1";

    private final AgentPlanPreparationRepository preparations = mock(AgentPlanPreparationRepository.class);
    private final AgentAuthorizationService authorization = mock(AgentAuthorizationService.class);
    private final BrokerAccountRepository brokerAccounts = mock(BrokerAccountRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final MarketService markets = mock(MarketService.class);
    private final ReadOnlyMarketValuationPort valuation = mock(ReadOnlyMarketValuationPort.class);
    private final MarketValuationPort priceAcquisition = mock(MarketValuationPort.class);
    private final ManualTradePlanOrchestrationService manualPlans = mock(ManualTradePlanOrchestrationService.class);
    private final PositionLimitsService positionLimits = mock(PositionLimitsService.class);
    private final OpportunityTradePlanOrchestrationService plans = mock(OpportunityTradePlanOrchestrationService.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final PlanCalculator calculator = new PlanCalculator(markets, new InstrumentFinancialContractMapper(),
            valuation, priceAcquisition, new CfdRiskProjectionService(), positionLimits, clock);
    private final IdeaClient ideas = mock(IdeaClient.class);
    private final AgentPlanPreparationService service = new AgentPlanPreparationService(preparations, authorization,
            mock(AgentIdentityRepository.class), brokerAccounts, accounts, calculator, manualPlans, plans,
            ideas, new ObjectMapper(), clock);
    private final PlanSizesService sizes =
            new PlanSizesService(authorization, brokerAccounts, accounts, calculator);

    private final UUID ownerId = UUID.randomUUID();
    private final UUID accountId = UUID.randomUUID();
    private final UUID marketId = UUID.randomUUID();
    private final UUID planId = UUID.randomUUID();
    private final AgentPrincipal agent = new AgentPrincipal(UUID.randomUUID(), ownerId, UUID.randomUUID(), 1, "token");
    private final BrokerAccount brokerAccount = BrokerAccount.importConnected(UUID.randomUUID(), ownerId,
            BrokerAccountService.CTRADER_PROVIDER, ExecutionMode.LIVE, "FTMO", "50056451", NOW);
    private final List<AgentPlanPreparationEntity> stored = new ArrayList<>();

    @BeforeEach
    void openMarket() {
        grant(true);
        when(brokerAccounts.findByIdAndOwnerId(brokerAccount.id(), ownerId)).thenReturn(Optional.of(brokerAccount));
        Account account = mock(Account.class);
        when(account.getAccountId()).thenReturn(accountId);
        when(account.getBaseCurrency()).thenReturn("USD");
        when(accounts.findByBrokerAccountId(brokerAccount.id())).thenReturn(Optional.of(account));
        market(InstrumentProductType.CFD, true);
        limits("1000", "200000");
        price("1.0686", "AVAILABLE");
        when(preparations.saveAndFlush(any())).thenAnswer(call -> {
            stored.add(call.getArgument(0));
            return call.getArgument(0);
        });
        when(preparations.findByAgentIdAndIdempotencyKey(agent.agentId(), KEY))
                .thenAnswer(call -> stored.stream().findFirst());
        when(manualPlans.create(any(), any(), any()))
                .thenReturn(new ManualTradePlanOrchestrationService.Response(planId, 1));
        when(plans.load(eq(ownerId), eq(planId), anyLong())).thenReturn(plan());
    }

    @Test
    void createsAProposalWithThePriceAndTheRiskOfTradingOs() {
        var prepared = prepare(shortAtMarket());

        ManualTradePlanRequest created = createdPlan(1);
        assertThat(created.accountId()).isEqualTo(accountId);
        assertThat(created.referencePrice()).isEqualByComparingTo("1.0686");
        assertThat(created.monetaryRisk()).isEqualByComparingTo("3.90");
        assertThat(created.entryPrice()).isNull();
        assertThat(prepared.tradePlanId()).isEqualTo(planId);
        assertThat(prepared.monetaryRisk()).isEqualTo("3.9");
        assertThat(prepared.referencePrice()).isEqualTo("1.0686");
        assertThat(stored.getFirst().status()).isEqualTo(Status.CREATED);
        assertThat(stored.getFirst().tradePlanId()).isEqualTo(planId);
        verify(plans, never()).decide(any(), any(), anyLong(), any());
    }

    @Test
    void measuresALimitOrderFromItsOwnPrice() {
        prepare(request(Direction.LONG, EntryType.LIMIT, "1.0600", "1000", "1.0550", "1.0700"));

        assertThat(createdPlan(1).referencePrice()).isEqualByComparingTo("1.0600");
        assertThat(createdPlan(1).monetaryRisk()).isEqualByComparingTo("5");
    }

    @Test
    void savesTheRecordOfThePlanBeforeCreatingIt() {
        doThrow(new IllegalStateException("no database")).when(preparations).saveAndFlush(any());
        assertThatThrownBy(() -> prepare(shortAtMarket())).hasMessage("no database");
        verify(manualPlans, never()).create(any(), any(), any());
    }

    @Test
    void knowsThePlanEvenWhenTheConfirmationCannotBeSaved() {
        doThrow(new IllegalStateException("no database")).when(preparations).save(any());
        assertThatThrownBy(() -> prepare(shortAtMarket())).hasMessage("no database");

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(manualPlans).create(eq(ownerId), any(), key.capture());
        assertThat(key.getValue()).isEqualTo("agent-plan:" + stored.getFirst().id());
        assertThat(AgentPlanPreparationService.expectedPlanId(ownerId, accountId, stored.getFirst().id()))
                .isEqualTo(UUID.nameUUIDFromBytes((ownerId + ":" + accountId + ":" + key.getValue()).getBytes()));
    }

    @Test
    void returnsTheSamePlanForTheSameRequest() {
        prepare(shortAtMarket());
        price("1.0700", "AVAILABLE");
        var again = prepare(request(Direction.SHORT, EntryType.MARKET, null, "1000.0", "1.07250", "1.0625"));

        assertThat(again.tradePlanId()).isEqualTo(planId);
        assertThat(again.referencePrice()).isEqualTo("1.0686");
        verify(manualPlans, times(1)).create(any(), any(), any());
    }

    @Test
    void refusesOtherValuesWithTheSameKey() {
        prepare(shortAtMarket());

        assertThatThrownBy(() -> prepare(request(Direction.SHORT, EntryType.MARKET, null, "2000", "1.0725", "1.0625")))
                .hasMessage("IDEMPOTENCY_CONFLICT");
        verify(manualPlans, times(1)).create(any(), any(), any());
    }

    @Test
    void repeatsAnUnconfirmedCreationWithTheSamePriceAndRisk() {
        when(manualPlans.create(any(), any(), any()))
                .thenThrow(new ManualTradePlanException("MARKET_INTELLIGENCE_UNAVAILABLE", "down", 503))
                .thenReturn(new ManualTradePlanOrchestrationService.Response(planId, 1));
        assertThatThrownBy(() -> prepare(shortAtMarket())).hasMessage("PLAN_CREATION_OUTCOME_UNKNOWN");
        assertThat(stored.getFirst().status()).isEqualTo(Status.CREATING);
        assertThat(stored.getFirst().tradePlanId()).isNotNull();
        price("1.0700", "AVAILABLE");

        assertThat(prepare(shortAtMarket()).tradePlanId()).isEqualTo(planId);
        assertThat(createdPlan(2)).isEqualTo(createdPlan(2, 0));
    }

    @Test
    void keepsARefusedCreationRefused() {
        when(manualPlans.create(any(), any(), any()))
                .thenThrow(new ManualTradePlanException("MARKET_NOT_TRADABLE", "closed", 422));

        assertThatThrownBy(() -> prepare(shortAtMarket())).hasMessage("MARKET_NOT_TRADABLE");
        assertThat(stored.getFirst().status()).isEqualTo(Status.REFUSED);
        assertThat(stored.getFirst().tradePlanId()).isNull();
        assertThatThrownBy(() -> prepare(shortAtMarket())).hasMessage("PLAN_PREPARATION_ALREADY_REFUSED");
    }

    @Test
    void refusesTwoSimultaneousRequestsWithTheSameKey() {
        doThrow(new DataIntegrityViolationException("unique")).when(preparations).saveAndFlush(any());

        refuses(shortAtMarket(), 409, "PLAN_PREPARATION_IN_PROGRESS");
    }

    @Test
    void refusesPricesOnTheWrongSide() {
        refuses(request(Direction.SHORT, EntryType.MARKET, null, "1000", "1.0650", "1.0625"), 422,
                "STOP_LOSS_ON_WRONG_SIDE");
        refuses(request(Direction.LONG, EntryType.MARKET, null, "1000", "1.0686", "1.0725"), 422,
                "STOP_LOSS_ON_WRONG_SIDE");
        refuses(request(Direction.SHORT, EntryType.MARKET, null, "1000", "1.0725", "1.0700"), 422,
                "TAKE_PROFIT_ON_WRONG_SIDE");
    }

    @Test
    void refusesValuesTheMarketDoesNotAllow() {
        refuses(request(Direction.SHORT, EntryType.MARKET, null, "500", "1.0725", "1.0625"), 422,
                "QUANTITY_NOT_ALLOWED");
        refuses(request(Direction.SHORT, EntryType.MARKET, null, "1500", "1.0725", "1.0625"), 422,
                "QUANTITY_NOT_ALLOWED");
        refuses(request(Direction.SHORT, EntryType.MARKET, null, "1000", "1.0725001", "1.0625"), 422,
                "PRICE_PRECISION_NOT_ALLOWED");
        refuses(request(Direction.SHORT, EntryType.LIMIT, null, "1000", "1.0725", "1.0625"), 422,
                "ENTRY_PRICE_REQUIRED");
        refuses(request(Direction.SHORT, EntryType.MARKET, "1.0690", "1000", "1.0725", "1.0625"), 422,
                "MARKET_ENTRY_PRICE_FORBIDDEN");
    }

    @Test
    void asksForANewPriceOnlyWhenNoRecentOneIsKnown() {
        prepare(shortAtMarket());
        verify(priceAcquisition, never()).value(any(), any(), any(), any(), any());

        stored.clear();
        price("1.0700", "STALE");
        acquiredPrice("1.0686", "AVAILABLE");
        prepare(shortAtMarket());

        assertThat(createdPlan(2).referencePrice()).isEqualByComparingTo("1.0686");
        assertThat(createdPlan(2).monetaryRisk()).isEqualByComparingTo("3.90");
        verify(priceAcquisition, times(1)).value(any(), any(), any(), any(),
                eq(MarketValuationPort.FreshnessRequirement.t0()));
    }

    @Test
    void refusesWithoutARecentPriceOrAnOpenCfdMarket() {
        price("1.0686", "STALE");
        acquiredPrice("1.0686", "STALE");
        refuses(shortAtMarket(), 422, "RECENT_PRICE_UNAVAILABLE");
        doThrow(new IllegalStateException("provider")).when(priceAcquisition)
                .value(any(), any(), any(), any(), any());
        refuses(shortAtMarket(), 422, "RECENT_PRICE_UNAVAILABLE");
        market(InstrumentProductType.CFD, false);
        refuses(shortAtMarket(), 422, "MARKET_NOT_TRADABLE");
        market(InstrumentProductType.SPOT, true);
        refuses(shortAtMarket(), 422, "MARKET_NOT_SUPPORTED");
        when(markets.findAll()).thenReturn(List.of());
        refuses(shortAtMarket(), 404, "MARKET_NOT_FOUND");
    }

    @Test
    void refusesWithoutThePermissionOnThatAccount() {
        grant(false);

        refuses(shortAtMarket(), 403, "PLAN_PREPARATION_NOT_AUTHORIZED");
    }

    @Test
    void calculatesTheLargestQuantityThatRisksAtMostTheAmount() {
        // 0.0039 per unit: 200 USD would be 51,282 units, and the market accepts thousands only.
        var prepared = prepare(risking("200"));

        assertThat(createdPlan(1).quantity()).isEqualByComparingTo("51000");
        assertThat(createdPlan(1).monetaryRisk()).isEqualByComparingTo("198.90");
        assertThat(stored.getFirst().riskAmount()).isEqualByComparingTo("200");
        assertThat(prepared.requestedRiskAmount()).isEqualTo("200");
    }

    @Test
    void acceptsAnAmountEqualToTheRiskOfAnAllowedQuantity() {
        prepare(risking("3.90"));

        assertThat(createdPlan(1).quantity()).isEqualByComparingTo("1000");
        assertThat(createdPlan(1).monetaryRisk()).isEqualByComparingTo("3.90");
    }

    @Test
    void calculatesTheQuantityInTheCurrencyOfTheAccount() {
        // One unit of the quote currency is worth half a dollar, so the same amount allows twice the quantity.
        market(InstrumentProductType.CFD, true, "GBP");
        price("1.0686", "AVAILABLE", "0.5");
        prepare(risking("200"));

        assertThat(createdPlan(1).quantity()).isEqualByComparingTo("102000");
        assertThat(createdPlan(1).monetaryRisk()).isEqualByComparingTo("198.90");
    }

    @Test
    void refusesAQuantityAndAnAmountTogetherOrNeither() {
        Request both = shortAtMarket();
        refuses(sized(both, both.quantity(), new BigDecimal("200")), 422, "QUANTITY_OR_RISK_AMOUNT_REQUIRED");
        refuses(sized(both, null, null), 422, "QUANTITY_OR_RISK_AMOUNT_REQUIRED");
        assertThat(stored).isEmpty();
    }

    @Test
    void refusesAnAmountBelowTheSmallestQuantityAndGivesItsRisk() {
        assertThat(detailOf(risking("3.89"), "RISK_AMOUNT_TOO_SMALL")).contains("1000,", "3.90 USD");
    }

    @Test
    void refusesAnAmountAboveALimitAndGivesTheLargestQuantity() {
        // 200,000 / 1.0686 is 187,160 units.
        assertThat(detailOf(risking("800"), "RISK_AMOUNT_ABOVE_MAX_EXPOSURE")).contains("187000 ", "729.30 USD");
        limits("500", "200000");
        assertThat(detailOf(risking("800"), "RISK_AMOUNT_ABOVE_MAX_POSITION_RISK"))
                .contains("128000 ", "499.20 USD");
        limits("500", "900");
        assertThat(detailOf(risking("800"), "RISK_AMOUNT_ABOVE_MAX_EXPOSURE")).contains("aucune quantité");
        assertThat(stored).isEmpty();
    }

    @Test
    void refusesToGuessWithoutTheLimitsOfTheAccount() {
        doThrow(new RiskEvaluationException("ACCOUNT_LIMITS_UNAVAILABLE", "no equity", 422))
                .when(positionLimits).of(any(), any());

        refuses(risking("200"), 422, "ACCOUNT_LIMITS_UNAVAILABLE");
        prepare(shortAtMarket());
        assertThat(createdPlan(1).quantity()).isEqualByComparingTo("1000");
    }

    @Test
    void repeatsAnUnconfirmedCreationWithTheSameCalculatedQuantity() {
        when(manualPlans.create(any(), any(), any()))
                .thenThrow(new ManualTradePlanException("MARKET_INTELLIGENCE_UNAVAILABLE", "down", 503))
                .thenReturn(new ManualTradePlanOrchestrationService.Response(planId, 1));
        assertThatThrownBy(() -> prepare(risking("200"))).hasMessage("PLAN_CREATION_OUTCOME_UNKNOWN");
        price("1.0700", "AVAILABLE");
        prepare(risking("200.00"));

        assertThat(createdPlan(2)).isEqualTo(createdPlan(2, 0));
        assertThat(createdPlan(2).quantity()).isEqualByComparingTo("51000");
    }

    /** The digest of a request without an amount is the one stored before the amount existed. */
    @Test
    void doesNotChangeTheDigestOfARequestWithAQuantity() throws Exception {
        assertThat(new ObjectMapper().writeValueAsString(shortAtMarket())).doesNotContain("riskAmount");
        assertThat(new ObjectMapper().writeValueAsString(risking("200"))).contains("riskAmount");
    }

    @Test
    void comparesStopsWithTheValuesOfThePlanThatWouldBePrepared() {
        for (Direction direction : Direction.values()) {
            boolean sell = direction == Direction.SHORT;
            String near = sell ? "1.0725" : "1.0647";
            String far = sell ? "1.0755" : "1.0617";
            String target = sell ? "1.0608" : "1.0764";
            PlanSizes compared = compare(direction, null, List.of(far, near), List.of(target), "200");

            assertThat(compared.stops()).extracting(PlanSizes.Stop::stopLoss).containsExactly(far, near);
            for (PlanSizes.Stop stop : compared.stops()) {
                stored.clear();
                var plan = request(direction, EntryType.MARKET, null, "1000", stop.stopLoss(), target);
                prepare(sized(plan, null, new BigDecimal("200")));
                assertThat(stop.quantity()).isEqualTo(plain(stored.getFirst().quantity()));
                assertThat(stop.plannedRisk()).isEqualTo(plain(stored.getFirst().monetaryRisk()));
                assertThat(compared.entryPrice()).isEqualTo(plain(stored.getFirst().referencePrice()));
            }
            PlanSizes.Stop second = compared.stops().get(1);
            assertThat(second.quantity()).isEqualTo("51000");
            assertThat(second.plannedRisk()).isEqualTo("198.9");
            assertThat(second.positionValue()).isEqualTo("54498.6");
            assertThat(second.distance()).isEqualTo("0.0039");
            assertThat(second.distancePercent()).isEqualTo("0.36");
            assertThat(second.targets()).containsExactly(new PlanSizes.Target(target, "397.8", "2"));
        }
    }

    @Test
    void comparesFromTheLimitPriceAndInTheCurrencyOfTheAccount() {
        market(InstrumentProductType.CFD, true, "GBP");
        price("1.0686", "AVAILABLE", "0.5");
        PlanSizes compared = compare(Direction.LONG, "1.0600", List.of("1.0550"), List.of("1.0700"), "200");

        assertThat(compared.entryPrice()).isEqualTo("1.06");
        assertThat(compared.marketPrice()).isEqualTo("1.0686");
        assertThat(compared.marketPriceAt()).isEqualTo(NOW);
        PlanSizes.Stop stop = compared.stops().getFirst();
        assertThat(stop.quantity()).isEqualTo("80000");
        assertThat(stop.plannedRisk()).isEqualTo("200");
        assertThat(stop.targets()).containsExactly(new PlanSizes.Target("1.07", "400", "2"));
    }

    @Test
    void showsTheLimitsAndNoQuantityWithoutAnAmount() {
        PlanSizes compared = compare(Direction.SHORT, null, List.of("1.0725", "1.0886"), List.of("1.0625"), null);

        assertThat(compared.smallestQuantity()).isEqualTo("1000");
        assertThat(compared.maximumLoss()).isEqualTo("1000");
        assertThat(compared.maximumValue()).isEqualTo("200000");
        assertThat(compared.requestedRiskAmount()).isNull();
        assertThat(compared.notIncluded()).contains(PlanSizes.NotIncluded.COMMISSION,
                PlanSizes.NotIncluded.OPEN_POSITIONS, PlanSizes.NotIncluded.DAILY_LOSS);
        PlanSizes.Stop near = compared.stops().getFirst();
        assertThat(near.smallestQuantityRisk()).isEqualTo("3.9");
        assertThat(near.largestQuantity()).isEqualTo("187000");
        assertThat(near.largestQuantityRisk()).isEqualTo("729.3");
        assertThat(near.limitedBy()).isEqualTo("Valeur totale des positions");
        assertThat(near.quantity()).isNull();
        assertThat(near.plannedRisk()).isNull();
        assertThat(near.refusal()).isNull();
        assertThat(near.targets()).containsExactly(new PlanSizes.Target("1.0625", null, "1.56"));
        assertThat(compared.stops().get(1).largestQuantity()).isEqualTo("50000");
        assertThat(compared.stops().get(1).limitedBy()).isEqualTo("Perte par position");
    }

    @Test
    void saysWhyAStopDoesNotFitAndKeepsTheOthers() {
        PlanSizes compared = compare(Direction.SHORT, null,
                List.of("1.0650", "1.0725001", "1.1086", "1.0725"), List.of("1.0625"), "30");

        assertThat(compared.stops()).extracting(stop -> stop.refusal() == null ? null : stop.refusal().code())
                .containsExactly("STOP_LOSS_ON_WRONG_SIDE", "PRICE_PRECISION_NOT_ALLOWED", "RISK_AMOUNT_TOO_SMALL",
                        null);
        assertThat(compared.stops().get(2).refusal().detail()).contains("40.00 USD");
        assertThat(compared.stops().get(2).largestQuantity()).isEqualTo("25000");
        assertThat(compared.stops().get(3).quantity()).isEqualTo("7000");

        PlanSizes.Stop tooMuch = compare(Direction.SHORT, null, List.of("1.0725"), List.of(), "800")
                .stops().getFirst();
        assertThat(tooMuch.refusal().code()).isEqualTo("RISK_AMOUNT_ABOVE_MAX_EXPOSURE");
        assertThat(tooMuch.quantity()).isNull();
        assertThat(tooMuch.largestQuantity()).isEqualTo("187000");
        limits("3", "200000");
        PlanSizes.Stop nothing = compare(Direction.SHORT, null, List.of("1.0725"), List.of(), null)
                .stops().getFirst();
        assertThat(nothing.refusal().code()).isEqualTo("ACCOUNT_LIMIT_ALLOWS_NO_QUANTITY");
        assertThat(nothing.refusal().detail()).contains("Perte par position", "aucune quantité");
        assertThat(nothing.largestQuantity()).isNull();
    }

    @Test
    void refusesTheWholeComparisonWhenNothingCanBeCompared() {
        refusesComparison("TAKE_PROFIT_ON_WRONG_SIDE", List.of("1.0700"));
        doThrow(new RiskEvaluationException("ACCOUNT_FACTS_TOO_OLD", "old", 422)).when(positionLimits).of(any(), any());
        refusesComparison("ACCOUNT_FACTS_TOO_OLD", List.of());
        market(InstrumentProductType.CFD, false);
        refusesComparison("MARKET_NOT_TRADABLE", List.of());
        when(brokerAccounts.findByIdAndOwnerId(brokerAccount.id(), ownerId)).thenReturn(Optional.empty());
        refusesComparison("PLAN_PREPARATION_NOT_AUTHORIZED", List.of());
        grant(false);
        refusesComparison("PLAN_PREPARATION_NOT_AUTHORIZED", List.of());
    }

    @Test
    void comparesWithoutStoringOrCreatingAnything() {
        compare(Direction.SHORT, null, List.of("1.0725"), List.of("1.0625"), "200");

        verifyNoInteractions(preparations, manualPlans, plans);
    }

    private void refusesComparison(String code, List<String> targets) {
        assertThatThrownBy(() -> compare(Direction.SHORT, null, List.of("1.0725"), targets, "200"))
                .isInstanceOf(AgentOperationException.class).hasMessage(code);
    }

    private PlanSizes compare(Direction direction, String limitPrice, List<String> stops, List<String> targets,
                              String amount) {
        return sizes.compare(agent, brokerAccount.id(), new PlanSizes.Query(marketId, direction,
                limitPrice == null ? EntryType.MARKET : EntryType.LIMIT,
                limitPrice == null ? null : new BigDecimal(limitPrice), stops.stream().map(BigDecimal::new).toList(),
                targets.stream().map(BigDecimal::new).toList(), amount == null ? null : new BigDecimal(amount)), "c");
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private String detailOf(Request request, String code) {
        refuses(request, 422, code);
        try {
            prepare(request);
        } catch (AgentOperationException refusal) {
            return refusal.detail();
        }
        throw new AssertionError("not refused");
    }

    private Request risking(String amount) {
        return sized(shortAtMarket(), null, new BigDecimal(amount));
    }

    private static Request sized(Request from, BigDecimal quantity, BigDecimal riskAmount) {
        return new Request(from.brokerAccountId(), from.marketId(), from.direction(), from.entryType(),
                from.entryPrice(), quantity, from.stopLoss(), from.stopRationale(), from.takeProfits(), from.thesis(),
                from.confirmationConditions(), from.invalidationConditions(), from.managementRules(), riskAmount, null, null);
    }

    private void limits(String loss, String value) {
        doReturn(new PositionLimits(new BigDecimal(loss), new BigDecimal(value)))
                .when(positionLimits).of(accountId, ownerId);
    }

    @Test
    void keepsTheEntryPriceLimitOfTheTraderWithThePlan() {
        var prepared = prepare(limited(shortAtMarket(), "1.0680"));

        assertThat(createdPlan(1).entryPriceLimit()).isEqualByComparingTo("1.0680");
        // The value stored with the plan, not the one that was sent.
        assertThat(prepared.entryPriceLimit()).isEqualTo("1.068");
        assertThatThrownBy(() -> prepare(limited(shortAtMarket(), "1.0681"))).hasMessage("IDEMPOTENCY_CONFLICT");
    }

    @Test
    void refusesAnEntryPriceLimitThatDoesNotFitThePlan() {
        refuses(limited(shortAtMarket(), "1.0687"), 422, "ENTRY_PRICE_LIMIT_ALREADY_PASSED");
        refuses(limited(shortAtMarket(), "1.0625"), 422, "ENTRY_PRICE_LIMIT_BEYOND_TARGET");
        refuses(limited(shortAtMarket(), "1.068001"), 422, "PRICE_PRECISION_NOT_ALLOWED");
        refuses(limited(request(Direction.SHORT, EntryType.LIMIT, "1.0690", "1000", "1.0725", "1.0625"), "1.0680"),
                422, "ENTRY_PRICE_LIMIT_ONLY_AT_MARKET");
    }

    @Test
    void aRequestWithoutALimitKeepsTheDigestItHadBefore() throws Exception {
        assertThat(new ObjectMapper().writeValueAsString(shortAtMarket())).doesNotContain("entryPriceLimit");
    }

    @Test
    void keepsTheIdeaBehindThePlan() {
        UUID ideaId = UUID.randomUUID();
        idea(ideaId, marketId, "SHORT", null, NOW.plusSeconds(3600));
        Request request = from(shortAtMarket(), ideaId);
        prepare(request);
        assertThat(stored.getFirst().ideaId()).isEqualTo(ideaId);

        // A retry finds the same plan, even after the end of the idea.
        idea(ideaId, marketId, "SHORT", "STOP", NOW.minusSeconds(1));
        assertThat(prepare(request).tradePlanId()).isEqualTo(planId);
        assertThatThrownBy(() -> prepare(shortAtMarket())).hasMessage("IDEMPOTENCY_CONFLICT");
    }

    @Test
    void refusesAnIdeaThatIsUnknownDifferentOrEnded() {
        UUID ideaId = UUID.randomUUID();
        Request request = from(shortAtMarket(), ideaId);
        refuses(request, 422, "IDEA_NOT_FOUND");
        idea(ideaId, UUID.randomUUID(), "SHORT", null, NOW.plusSeconds(3600));
        refuses(request, 422, "IDEA_DOES_NOT_MATCH_PLAN");
        idea(ideaId, marketId, "LONG", null, NOW.plusSeconds(3600));
        refuses(request, 422, "IDEA_DOES_NOT_MATCH_PLAN");
        idea(ideaId, marketId, "SHORT", null, NOW);
        refuses(request, 422, "IDEA_ENDED");
        idea(ideaId, marketId, "SHORT", "STOP", NOW.plusSeconds(3600));
        refuses(request, 422, "IDEA_ENDED");
        when(ideas.find(ownerId, List.of(ideaId))).thenThrow(new IllegalStateException("down"));
        refuses(request, 503, "IDEA_UNAVAILABLE");
        assertThat(stored).isEmpty();
    }

    @Test
    void aRequestWithoutAnIdeaKeepsTheDigestItHadBefore() throws Exception {
        assertThat(new ObjectMapper().writeValueAsString(shortAtMarket())).doesNotContain("ideaId");
        prepare(shortAtMarket());
        verifyNoInteractions(ideas);
    }

    private void idea(UUID ideaId, UUID market, String direction, String outcome, Instant endsAt) {
        doReturn(List.of(new IdeaClient.Idea(ideaId, "CLAUDE", market, "EUR/USD", direction, NOW, endsAt,
                new BigDecimal("1.0686"), new BigDecimal("1.0725"), new BigDecimal("1.0625"), false, outcome, null,
                null))).when(ideas).find(ownerId, List.of(ideaId));
    }

    private static Request from(Request from, UUID ideaId) {
        return new Request(from.brokerAccountId(), from.marketId(), from.direction(), from.entryType(),
                from.entryPrice(), from.quantity(), from.stopLoss(), from.stopRationale(), from.takeProfits(),
                from.thesis(), from.confirmationConditions(), from.invalidationConditions(),
                from.managementRules(), null, null, ideaId);
    }

    private AgentPlanPreparationDtos.Prepared prepare(Request request) {
        return service.prepare(agent, request, KEY, "c");
    }

    private void refuses(Request request, int status, String code) {
        assertThatThrownBy(() -> prepare(request)).isInstanceOfSatisfying(AgentOperationException.class, refusal -> {
            assertThat(refusal.getMessage()).isEqualTo(code);
            assertThat(refusal.status()).isEqualTo(status);
        });
        verify(manualPlans, never()).create(any(), any(), any());
    }

    private ManualTradePlanRequest createdPlan(int calls) {
        return createdPlan(calls, calls - 1);
    }

    private ManualTradePlanRequest createdPlan(int calls, int index) {
        ArgumentCaptor<ManualTradePlanRequest> request = ArgumentCaptor.forClass(ManualTradePlanRequest.class);
        verify(manualPlans, times(calls)).create(eq(ownerId), request.capture(), any());
        return request.getAllValues().get(index);
    }

    private Request shortAtMarket() {
        return request(Direction.SHORT, EntryType.MARKET, null, "1000", "1.0725", "1.0625");
    }

    private Request request(Direction direction, EntryType type, String entry, String quantity, String stop,
                            String target) {
        return new Request(brokerAccount.id(), marketId, direction, type, entry == null ? null : new BigDecimal(entry),
                new BigDecimal(quantity), new BigDecimal(stop), "Above the last high",
                List.of(new Target(new BigDecimal(target), new BigDecimal("100"))), "Trend",
                List.of("Close below 1.0680"), List.of("Close above 1.0725"), null, null, null, null);
    }

    private Request limited(Request from, String limit) {
        return new Request(from.brokerAccountId(), from.marketId(), from.direction(), from.entryType(),
                from.entryPrice(), from.quantity(), from.stopLoss(), from.stopRationale(), from.takeProfits(),
                from.thesis(), from.confirmationConditions(), from.invalidationConditions(),
                from.managementRules(), null, new BigDecimal(limit), null);
    }

    private void grant(boolean allowed) {
        var decision = mock(AgentAuthorizationService.Decision.class);
        when(decision.allowed()).thenReturn(allowed);
        when(decision.grantId()).thenReturn(UUID.randomUUID());
        when(authorization.authorize(eq(agent.agentId()), eq(AgentPermission.PLANS_CREATE),
                eq(AgentResourceType.BROKER_ACCOUNT), eq(brokerAccount.id()), any())).thenReturn(decision);
    }

    private void market(InstrumentProductType type, boolean tradable) {
        market(type, tradable, "USD");
    }

    private void market(InstrumentProductType type, boolean tradable, String quote) {
        MarketState state = mock(MarketState.class);
        when(state.isTradable()).thenReturn(tradable);
        MarketResponse market = MarketResponse.builder().marketId(marketId).provider(MarketProvider.CTRADER)
                .symbol("EUR/USD").baseAsset("EUR").quoteAsset(quote).productType(type)
                .quantityUnit("UNDERLYING_UNITS").contractMultiplier(BigDecimal.ONE).contractSourceId("contract")
                .contractSourceVersion(1L).contractObservedAt(NOW).marketState(state)
                .marketConstraints(new MarketConstraints(new BigDecimal("1000"), new BigDecimal("1000"), null,
                        new BigDecimal("0.00001"), 0, 5)).build();
        when(markets.findAll()).thenReturn(List.of(market));
    }

    private void price(String price, String status) {
        price(price, status, null);
    }

    private void price(String price, String status, String gbpToUsd) {
        doReturn(snapshot(price, status, gbpToUsd)).when(valuation)
                .valueReadOnly(eq("USD"), eq(NOW), any(), any(), any());
    }

    private void acquiredPrice(String price, String status) {
        doReturn(snapshot(price, status, null)).when(priceAcquisition)
                .value(eq("USD"), eq(NOW), any(), any(), any());
    }

    private MarketValuationPort.Snapshot snapshot(String price, String status, String gbpToUsd) {
        BigDecimal rate = gbpToUsd == null ? BigDecimal.ONE : new BigDecimal(gbpToUsd);
        List<MarketValuationPort.ConversionLeg> legs = gbpToUsd == null ? List.of()
                : List.of(new MarketValuationPort.ConversionLeg("GBP", "USD", rate, "MID", "observation", NOW, NOW));
        var fact = new MarketValuationPort.Fact("INSTRUMENT", "proposed", marketId, null, null,
                new BigDecimal(price).multiply(rate), new BigDecimal(price), rate, status, "observation", NOW, NOW,
                NOW, NOW, legs);
        return new MarketValuationPort.Snapshot(UUID.randomUUID(), 1, "USD", NOW, NOW, "policy", "PT5M", true,
                List.of(fact), "{}");
    }

    private PlanTransport plan() {
        return new PlanTransport(planId, 1, null, "PROPOSED", "MANUAL", ownerId, UUID.randomUUID(), 1, NOW,
                "EUR/USD", "SHORT", "CTRADER", "CFD", "MARKET", null, new BigDecimal("1.0725"),
                List.of(new BigDecimal("1.0625")), new BigDecimal("1000"), new BigDecimal("1068.6"),
                new BigDecimal("3.90"), new BigDecimal("1.56"), NOW.plus(Duration.ofHours(1)), "Trend", Set.of(),
                Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), NOW, accountId, null, new BigDecimal("1.0680"), null);
    }
}
