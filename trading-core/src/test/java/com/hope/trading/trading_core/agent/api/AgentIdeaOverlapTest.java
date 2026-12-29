package com.hope.trading.trading_core.agent.api;

import com.hope.trading.trading_core.agent.application.AgentAuthorizationService;
import com.hope.trading.trading_core.agent.model.AgentPermission;
import com.hope.trading.trading_core.agent.model.AgentResourceType;
import com.hope.trading.trading_core.broker.apiClient.BrokerAccountSnapshotV2Client;
import com.hope.trading.trading_core.broker.dto.BrokerAccountSnapshotV2Dto;
import com.hope.trading.trading_core.broker.dto.BrokerPositionSnapshotV2Dto;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.dashboard.integration.BrokerDashboardMapper;
import com.hope.trading.trading_core.dashboard.integration.MarketDataDashboardMapper;
import com.hope.trading.trading_core.dashboard.service.PositionQueryService;
import com.hope.trading.trading_core.dashboard.service.PositionValuationService;
import com.hope.trading.trading_core.ideaoverlap.IdeaOverlapService;
import com.hope.trading.trading_core.ideaoverlap.MarketLinksClient;
import com.hope.trading.trading_core.market_data.apiClient.MarketDataClient;
import com.hope.trading.trading_core.market_data.dto.MarketResponse;
import com.hope.trading.trading_core.market_data.helper.MarketProvider;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.User;
import com.hope.trading.trading_core.positionfollowup.OpenMarketsClient;
import com.hope.trading.trading_core.positionfollowup.PositionFollowUpService;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.security.AgentPrincipal;
import com.hope.trading.trading_core.service.TradingCalculatorService;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import feign.FeignException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AgentIdeaOverlapTest {
    private static final Instant NOW = Instant.now();

    private final BrokerAccountRepository brokerAccounts = mock(BrokerAccountRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final AgentAuthorizationService authorization = mock(AgentAuthorizationService.class);
    private final BrokerAccountSnapshotV2Client broker = mock(BrokerAccountSnapshotV2Client.class);
    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final MarketLinksClient marketLinks = mock(MarketLinksClient.class);
    private final OpenMarketsClient openMarkets = mock(OpenMarketsClient.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AgentBusinessController(brokerAccounts, accounts,
                    authorization, null, new PositionQueryService(marketData, new MarketDataDashboardMapper(),
                    new PositionValuationService(mock(TradingCalculatorService.class))), broker, new BrokerDashboardMapper(), null, null, null, null,
                    new IdeaOverlapService(marketData, marketLinks), new PositionFollowUpService(openMarkets,
                    Clock.systemUTC())))
            .setControllerAdvice(new AgentBusinessExceptionHandler()).build();

    private final UUID owner = UUID.randomUUID();
    private final UUID agentId = UUID.randomUUID();
    private final UUID brokerAccountId = UUID.randomUUID();
    private final UUID euro = UUID.randomUUID();
    private final UUID pound = UUID.randomUUID();
    private final Account account = new Account();

    @BeforeEach
    void setUp() {
        BrokerAccount brokerAccount = mock(BrokerAccount.class);
        when(brokerAccount.executionMode()).thenReturn(ExecutionMode.LIVE);
        when(brokerAccount.providerRegistrationReference()).thenReturn(BrokerAccountService.CTRADER_PROVIDER);
        when(brokerAccounts.findByIdAndOwnerId(brokerAccountId, owner)).thenReturn(Optional.of(brokerAccount));
        User user = new User();
        user.setUserId(owner);
        account.setAccountId(UUID.randomUUID());
        account.setBaseCurrency("USD");
        account.setUser(user);
        when(accounts.findByBrokerAccountId(brokerAccountId)).thenReturn(Optional.of(account));
        grant(true);
        when(marketData.findAll()).thenReturn(List.of(market(euro, MarketProvider.CTRADER, "EUR"),
                market(UUID.randomUUID(), MarketProvider.KRAKEN, "EUR"), market(pound, MarketProvider.CTRADER, "GBP")));
        when(marketLinks.linksTo(pound, List.of(euro))).thenReturn(new MarketLinksClient.LinksToMarket(pound,
                new BigDecimal("0.7"), List.of(new MarketLinksClient.LinkTo(euro, new BigDecimal("0.8"), 60, true, null, null))));
    }

    @Test
    void comparesTheIdeaWithACTraderPositionWhoseSymbolExistsElsewhere() throws Exception {
        snapshot(NOW, List.of(euroPosition()), List.of());

        overlap(pound).andExpect(status().isOk())
                .andExpect(jsonPath("$.positions[0].marketId").value(euro.toString()))
                .andExpect(jsonPath("$.positions[0].result").value("SAME_WAY"))
                .andExpect(jsonPath("$.positions[0].link").value(0.8))
                .andExpect(jsonPath("$.assets[1].asset").value("USD"))
                .andExpect(jsonPath("$.assets[1].idea").value("SELLS"))
                .andExpect(jsonPath("$.assets[1].positionsSelling").value(1));
        verify(accounts, never()).save(any());
        verify(brokerAccounts, never()).save(any());
    }

    @Test
    void thePositionsReadGivesTheMarketOfACTraderPosition() throws Exception {
        snapshot(NOW, List.of(euroPosition()), List.of());

        mvc.perform(get("/api/v1/agent/broker-accounts/{id}/positions", brokerAccountId).principal(agent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].marketId").value(euro.toString()));
    }

    @Test
    void positionsThatCannotBeProvenGiveAnErrorAndNeverAnEmptyList() throws Exception {
        snapshot(NOW, List.of(), List.of());
        overlap(pound).andExpect(status().isOk()).andExpect(jsonPath("$.positions").isEmpty());

        snapshot(NOW, List.of(), List.of("SYMBOL_MAPPING_UNAVAILABLE:42"));
        overlap(pound).andExpect(status().isServiceUnavailable());
        snapshot(NOW.minusSeconds(1800), List.of(), List.of());
        overlap(pound).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("UPSTREAM_UNAVAILABLE"));
        when(broker.getAccountSnapshot(brokerAccountId)).thenThrow(new IllegalStateException("down"));
        overlap(pound).andExpect(status().isServiceUnavailable());
    }

    @Test
    void refusesAnAgentWithoutThePermissionAndTheAccountOfAnotherOwner() throws Exception {
        grant(false);
        overlap(pound).andExpect(status().isForbidden());
        followUp().andExpect(status().isForbidden());

        grant(true);
        when(brokerAccounts.findByIdAndOwnerId(brokerAccountId, owner)).thenReturn(Optional.empty());
        overlap(pound).andExpect(status().isForbidden());
        followUp().andExpect(status().isForbidden());
        verifyNoInteractions(broker, marketData, marketLinks, openMarkets);
    }

    @Test
    void explainsAnUnknownMarketAndAnUnavailableCatalogue() throws Exception {
        snapshot(NOW, List.of(), List.of());
        overlap(UUID.randomUUID()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MARKET_NOT_FOUND"));

        when(marketData.findAll()).thenThrow(mock(FeignException.class));
        overlap(pound).andExpect(status().isServiceUnavailable());
    }

    @Test
    void readsThePaperPositionsWithoutTheBroker() throws Exception {
        BrokerAccount paper = mock(BrokerAccount.class);
        when(paper.executionMode()).thenReturn(ExecutionMode.PAPER);
        when(brokerAccounts.findByIdAndOwnerId(brokerAccountId, owner)).thenReturn(Optional.of(paper));
        account.setTrades(List.of());

        overlap(pound).andExpect(status().isOk()).andExpect(jsonPath("$.positions").isEmpty());
        verifyNoInteractions(broker);
    }

    @Test
    void followsAPositionWithTheTargetAndTheOpeningTimeOfTheBroker() throws Exception {
        Instant openedAt = Instant.parse("2026-12-29T08:00:00Z");
        snapshot(NOW, List.of(new BrokerPositionSnapshotV2Dto("EUR/USD", new BigDecimal("1000"), new BigDecimal("1.17"),
                NOW, "900", null, new BigDecimal("1.16"), new BigDecimal("1.20"), openedAt)), List.of());
        when(openMarkets.readings(List.of(euro))).thenReturn(new OpenMarketsClient.Readings(List.of(), List.of(
                new OpenMarketsClient.NotRead(euro, "CANDLES_UNAVAILABLE"))));

        followUp().andExpect(status().isOk())
                .andExpect(jsonPath("$.positions[0].reason").value("CANDLES_UNAVAILABLE"))
                .andExpect(jsonPath("$.positions[0].target.price").value(1.20))
                .andExpect(jsonPath("$.positions[0].openedAt").value(openedAt.toString()))
                .andExpect(jsonPath("$.announcements.problem").value("ECONOMIC_CALENDAR_UNAVAILABLE"));

        snapshot(NOW, List.of(), List.of("SYMBOL_MAPPING_UNAVAILABLE:42"));
        followUp().andExpect(status().isServiceUnavailable());
    }

    private ResultActions followUp() throws Exception {
        return mvc.perform(get("/api/v1/agent/broker-accounts/{id}/position-follow-up", brokerAccountId)
                .principal(agent()));
    }

    private ResultActions overlap(UUID marketId) throws Exception {
        return mvc.perform(get("/api/v1/agent/broker-accounts/{id}/idea-overlap", brokerAccountId)
                .param("marketId", marketId.toString()).param("direction", "LONG").principal(agent()));
    }

    private void grant(boolean allowed) {
        when(authorization.authorize(agentId, AgentPermission.POSITIONS_READ, AgentResourceType.BROKER_ACCOUNT,
                brokerAccountId, null)).thenReturn(new AgentAuthorizationService.Decision(
                        allowed, allowed ? null : "MISSING_OR_INEFFECTIVE_GRANT"));
    }

    private void snapshot(Instant observedAt, List<BrokerPositionSnapshotV2Dto> positions, List<String> reasons) {
        when(broker.getAccountSnapshot(brokerAccountId)).thenReturn(new BrokerAccountSnapshotV2Dto(brokerAccountId,
                BrokerAccountService.CTRADER_PROVIDER, "1", Map.of(), positions, observedAt, null, List.of(), List.of(),
                "COMPLETE", "FRESH", observedAt, observedAt, reasons));
    }

    private static BrokerPositionSnapshotV2Dto euroPosition() {
        return new BrokerPositionSnapshotV2Dto("EUR/USD", new BigDecimal("1000"), new BigDecimal("1.17"),
                NOW, "900", null, null);
    }

    private static MarketResponse market(UUID marketId, MarketProvider provider, String base) {
        return MarketResponse.builder().marketId(marketId).provider(provider).symbol(base + "/USD").baseAsset(base)
                .quoteAsset("USD").productType(provider == MarketProvider.CTRADER
                        ? InstrumentProductType.CFD : InstrumentProductType.SPOT).build();
    }

    private UsernamePasswordAuthenticationToken agent() {
        return new UsernamePasswordAuthenticationToken(
                new AgentPrincipal(agentId, owner, UUID.randomUUID(), 1, "token"), null);
    }
}
