package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.watch.WatchedMarketsFixture;
import com.hope.trading.market_intelligence.application.watch.WatchedMarketsService;
import com.hope.trading.market_intelligence.security.MiAgentPrincipal;
import com.hope.trading.market_intelligence.security.MiUserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WatchedMarketsControllerTest {
    private static final String PATH = "/api/v1/intelligence/market-watch/markets";
    private final UUID marketId = UUID.randomUUID();
    private final WatchedMarketsService service = mock(WatchedMarketsService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new WatchedMarketsController(service,
            WatchedMarketsFixture.watching(), List.of()))
            .setControllerAdvice(new MarketIntelligenceExceptionHandler()).build();
    private final UsernamePasswordAuthenticationToken trader = new UsernamePasswordAuthenticationToken(
            mock(MiUserPrincipal.class), null, List.of());
    private final UsernamePasswordAuthenticationToken agent = new UsernamePasswordAuthenticationToken(
            new MiAgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, "token"), null, List.of());

    @Test
    void answersTheTraderWithTheListAfterEachChange() throws Exception {
        mvc.perform(get(PATH).principal(trader)).andExpect(status().isOk())
                .andExpect(jsonPath("$.maximum").value(10)).andExpect(jsonPath("$.readingEveryMinutes").value(15));
        mvc.perform(put(PATH + "/" + marketId).principal(trader)).andExpect(status().isOk());
        verify(service).add(marketId);
        mvc.perform(delete(PATH).param("symbol", "EUR/USD").principal(trader)).andExpect(status().isOk());
        verify(service).remove("EUR/USD");
    }

    @Test
    void refusesAnAgentAndAnUnknownCaller() throws Exception {
        for (var request : List.of(get(PATH), put(PATH + "/" + marketId), delete(PATH).param("symbol", "EUR/USD"))) {
            mvc.perform(request).andExpect(status().isUnauthorized());
            mvc.perform(request.principal(agent)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("WATCH_CHANGE_RESERVED_TO_TRADER"));
        }
        verifyNoInteractions(service);
    }
}
