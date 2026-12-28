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
    private final ManualTradePlanOrchestrationService manualPlans = mock(ManualTradePlanOrchestrationService.class);
    private final OpportunityTradePlanOrchestrationService plans = mock(OpportunityTradePlanOrchestrationService.class);
    private final AgentPlanPreparationService service = new AgentPlanPreparationService(preparations, authorization,
            mock(AgentIdentityRepository.class), brokerAccounts, accounts, markets,
            new InstrumentFinancialContractMapper(), valuation, new CfdRiskProjectionService(), manualPlans, plans,
            new ObjectMapper(), Clock.fixed(NOW, ZoneOffset.UTC));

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
    void refusesWithoutARecentPriceOrAnOpenCfdMarket() {
        price("1.0686", "STALE");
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
                List.of("Close below 1.0680"), List.of("Close above 1.0725"), null);
    }

    private void grant(boolean allowed) {
        var decision = mock(AgentAuthorizationService.Decision.class);
        when(decision.allowed()).thenReturn(allowed);
        when(decision.grantId()).thenReturn(UUID.randomUUID());
        when(authorization.authorize(eq(agent.agentId()), eq(AgentPermission.PLANS_CREATE),
                eq(AgentResourceType.BROKER_ACCOUNT), eq(brokerAccount.id()), any())).thenReturn(decision);
    }

    private void market(InstrumentProductType type, boolean tradable) {
        MarketState state = mock(MarketState.class);
        when(state.isTradable()).thenReturn(tradable);
        MarketResponse market = MarketResponse.builder().marketId(marketId).provider(MarketProvider.CTRADER)
                .symbol("EUR/USD").baseAsset("EUR").quoteAsset("USD").productType(type)
                .quantityUnit("UNDERLYING_UNITS").contractMultiplier(BigDecimal.ONE).contractSourceId("contract")
                .contractSourceVersion(1L).contractObservedAt(NOW).marketState(state)
                .marketConstraints(new MarketConstraints(new BigDecimal("1000"), new BigDecimal("1000"), null,
                        new BigDecimal("0.00001"), 0, 5)).build();
        when(markets.findAll()).thenReturn(List.of(market));
    }

    private void price(String price, String status) {
        var fact = new MarketValuationPort.Fact("INSTRUMENT", "proposed", marketId, null, null,
                new BigDecimal(price), new BigDecimal(price), BigDecimal.ONE, status, "observation", NOW, NOW, NOW, NOW);
        doReturn(new MarketValuationPort.Snapshot(UUID.randomUUID(), 1, "USD", NOW, NOW, "policy", "PT5M", true,
                List.of(fact), "{}")).when(valuation).valueReadOnly(eq("USD"), eq(NOW), any(), any(), any());
    }

    private PlanTransport plan() {
        return new PlanTransport(planId, 1, null, "PROPOSED", "MANUAL", ownerId, UUID.randomUUID(), 1, NOW,
                "EUR/USD", "SHORT", "CTRADER", "CFD", "MARKET", null, new BigDecimal("1.0725"),
                List.of(new BigDecimal("1.0625")), new BigDecimal("1000"), new BigDecimal("1068.6"),
                new BigDecimal("3.90"), new BigDecimal("1.56"), NOW.plus(Duration.ofHours(1)), "Trend", Set.of(),
                Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), NOW, accountId, null);
    }
}
