package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.ideas.CheckedIdea;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdeaService;
import com.hope.trading.market_intelligence.application.ideas.CheckedIdeas;
import com.hope.trading.market_intelligence.application.reading.MarketComparison;
import com.hope.trading.market_intelligence.application.reading.MarketComparisonService;
import com.hope.trading.market_intelligence.application.reading.MarketLinks;
import com.hope.trading.market_intelligence.application.reading.MarketLinksService;
import com.hope.trading.market_intelligence.application.reading.MarketReading;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.reading.MarketReadingService;
import com.hope.trading.market_intelligence.application.reading.TradeIdea;
import com.hope.trading.market_intelligence.application.reading.TradeIdeaService;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendTimeframeAlignment;
import com.hope.trading.market_intelligence.security.MiAgentPrincipal;
import com.hope.trading.market_intelligence.security.MiUserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MarketReadingControllerTest {
    private static final String PATH = "/api/v1/intelligence/market-readings/{marketId}";
    private final UUID marketId = UUID.randomUUID();
    private final MarketReadingService readings = mock(MarketReadingService.class);
    private final TradeIdeaService ideas = mock(TradeIdeaService.class);
    private final MarketComparisonService comparisons = mock(MarketComparisonService.class);
    private final MarketLinksService links = mock(MarketLinksService.class);
    private final CheckedIdeaService checkedIdeas = mock(CheckedIdeaService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new MarketReadingController(readings, ideas, comparisons, links, checkedIdeas),
                    new CheckedIdeaController(checkedIdeas))
            .setControllerAdvice(new MarketIntelligenceExceptionHandler()).build();

    @Test
    void refusesAnUnknownCaller() throws Exception {
        mvc.perform(get(PATH, marketId)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        verifyNoInteractions(readings);
    }

    @Test
    void answersAnAgentAndTheTrader() throws Exception {
        when(readings.read(marketId)).thenReturn(new MarketReading(marketId, "CTRADER", "EUR/USD", Instant.EPOCH,
                null, TrendTimeframeAlignment.CONFLICTING, List.of(), List.of(), null));
        for (Object principal : List.of(
                new MiAgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, "token"),
                new MiUserPrincipal(UUID.randomUUID(), "trader", "trader@example.com"))) {
            mvc.perform(get(PATH, marketId).principal(new UsernamePasswordAuthenticationToken(principal, null, List.of())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.symbol").value("EUR/USD"))
                    .andExpect(jsonPath("$.alignment").value("CONFLICTING"));
        }
    }

    @Test
    void readsThePricesOfAnIdeaAndExplainsARefusal() throws Exception {
        TradeIdea idea = new TradeIdea(marketId, TradeDirection.LONG, EntryType.LIMIT, new BigDecimal("1.10"),
                new BigDecimal("1.12"), List.of(new BigDecimal("1.13"), new BigDecimal("1.14")));
        when(ideas.check(idea)).thenThrow(new MarketReadingException("STOP_LOSS_ON_WRONG_SIDE", "Wrong side", 422));
        var request = get(PATH + "/trade-idea", marketId).param("direction", "LONG").param("entryType", "LIMIT")
                .param("entryPrice", "1.10").param("stopLoss", "1.12").param("targets", "1.13", "1.14");

        mvc.perform(request).andExpect(status().isUnauthorized());
        verifyNoInteractions(ideas);
        mvc.perform(request.principal(new UsernamePasswordAuthenticationToken(
                        new MiAgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, "token"),
                        null, List.of())))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("STOP_LOSS_ON_WRONG_SIDE"))
                .andExpect(jsonPath("$.detail").value("Le stop loss est du mauvais côté du prix d’entrée."))
                .andExpect(jsonPath("$.nextStep").value("CORRECT_REQUEST"));
    }

    @Test
    void keepsAnIdeaForTheOwnerOfTheAgentOnlyWhenItsOriginIsGiven() throws Exception {
        UUID owner = UUID.randomUUID();
        var agent = new UsernamePasswordAuthenticationToken(
                new MiAgentPrincipal(UUID.randomUUID(), owner, UUID.randomUUID(), 1, "token"), null, List.of());
        TradeIdea idea = new TradeIdea(marketId, TradeDirection.LONG, EntryType.MARKET, null,
                new BigDecimal("1.09"), List.of(new BigDecimal("1.13")));
        var request = get(PATH + "/trade-idea", marketId).param("direction", "LONG").param("entryType", "MARKET")
                .param("stopLoss", "1.09").param("targets", "1.13").principal(agent);

        mvc.perform(get(PATH + "/trade-idea", marketId).param("direction", "LONG").param("entryType", "MARKET")
                        .param("stopLoss", "1.09").param("targets", "1.13").param("origin", "MARKET_INTELLIGENCE")
                        .principal(agent)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEA_ORIGIN_RESERVED"));
        mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.ideaId").doesNotExist());
        verifyNoInteractions(checkedIdeas);
        UUID ideaId = UUID.randomUUID();
        when(checkedIdeas.keep(owner, CheckedIdea.Origin.CLAUDE, idea, null)).thenReturn(ideaId);
        mvc.perform(request.param("origin", "CLAUDE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ideaId").value(ideaId.toString()));
        verify(checkedIdeas).keep(owner, CheckedIdea.Origin.CLAUDE, idea, null);

        when(checkedIdeas.read(owner, null)).thenReturn(new CheckedIdeas(Instant.EPOCH,
                new CheckedIdeas.Rules(24, 60, 30, false, false, false), List.of(), List.of(), 4));
        mvc.perform(get("/api/v1/intelligence/checked-ideas")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/intelligence/checked-ideas").principal(agent)).andExpect(status().isOk())
                .andExpect(jsonPath("$.olderIdeasLeftOut").value(4));
    }

    @Test
    void linksTheRequestedMarkets() throws Exception {
        UUID other = UUID.randomUUID();
        when(links.read(List.of(marketId, other))).thenReturn(new MarketLinks(Instant.EPOCH,
                new MarketLinks.Rules(new BigDecimal("0.7"), 60, 40, 3, false), List.of(), null,
                List.of(new MarketLinks.Link("EUR/USD", "GBP/USD", new BigDecimal("0.85"), 60, true)), List.of(), List.of()));
        var request = get("/api/v1/intelligence/market-links").param("marketIds", marketId.toString(), other.toString());

        mvc.perform(request).andExpect(status().isUnauthorized());
        verifyNoInteractions(links);
        mvc.perform(request.principal(new UsernamePasswordAuthenticationToken(
                        new MiAgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, "token"),
                        null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.links[0].value").value(0.85))
                .andExpect(jsonPath("$.links[0].linked").value(true));
    }

    @Test
    void comparesTheRequestedMarkets() throws Exception {
        UUID other = UUID.randomUUID();
        when(comparisons.compare(List.of(marketId, other))).thenReturn(new MarketComparison(Instant.EPOCH,
                new MarketComparison.Rules(new BigDecimal("0.5"), new BigDecimal("100"), false), List.of(), List.of(),
                List.of(new MarketComparison.NotRead(other, MarketComparison.NotReadReason.TIME_LIMIT))));
        var request = get("/api/v1/intelligence/market-comparison")
                .param("marketIds", marketId.toString(), other.toString());

        mvc.perform(request).andExpect(status().isUnauthorized());
        verifyNoInteractions(comparisons);
        mvc.perform(request.principal(new UsernamePasswordAuthenticationToken(
                        new MiAgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, "token"),
                        null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rules.measuredOnPastResults").value(false))
                .andExpect(jsonPath("$.notRead[0].reason").value("TIME_LIMIT"));
    }

    @Test
    void explainsWhyTheReadingIsUnavailable() throws Exception {
        when(readings.read(marketId)).thenThrow(
                new MarketReadingException("MARKET_READING_UNAVAILABLE", "No candle", 503));
        mvc.perform(get(PATH, marketId).principal(new UsernamePasswordAuthenticationToken(
                        new MiUserPrincipal(UUID.randomUUID(), "trader", "trader@example.com"), null, List.of())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("MARKET_READING_UNAVAILABLE"))
                .andExpect(jsonPath("$.nextStep").value("RETRY_LATER"))
                .andExpect(jsonPath("$.timeframes").doesNotExist());
    }
}
