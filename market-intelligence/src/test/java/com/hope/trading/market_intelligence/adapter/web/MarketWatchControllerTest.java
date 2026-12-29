package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.watch.MarketWatch;
import com.hope.trading.market_intelligence.application.watch.MarketWatchQuery;
import com.hope.trading.market_intelligence.security.MiAgentPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MarketWatchControllerTest {
    private static final Instant SINCE = Instant.parse("2027-01-11T08:00:00.250Z");
    private final MarketWatchQuery watch = mock(MarketWatchQuery.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new MarketWatchController(watch))
            .setControllerAdvice(new MarketIntelligenceExceptionHandler()).build();
    private final UsernamePasswordAuthenticationToken agent = new UsernamePasswordAuthenticationToken(
            new MiAgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, "token"), null, List.of());

    @Test
    void answersAnAuthenticatedCallerForTheRequestedPeriod() throws Exception {
        when(watch.read(SINCE)).thenReturn(new MarketWatch(true, SINCE, SINCE,
                new MarketWatch.Rules(15, 4, false), List.of(), List.of(), 0, List.of()));
        var request = get("/api/v1/intelligence/market-watch").param("since", SINCE.toString());

        mvc.perform(request).andExpect(status().isUnauthorized());
        verifyNoInteractions(watch);
        mvc.perform(request.principal(agent)).andExpect(status().isOk())
                .andExpect(jsonPath("$.on").value(true))
                .andExpect(jsonPath("$.rules.measuredOnPastResults").value(false));
    }

    @Test
    void explainsAPeriodInTheFuture() throws Exception {
        when(watch.read(null)).thenThrow(new MarketReadingException("WATCH_START_IN_THE_FUTURE", "Future", 422));
        mvc.perform(get("/api/v1/intelligence/market-watch").principal(agent))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("Le début de la période demandée est dans le futur."));
    }
}
