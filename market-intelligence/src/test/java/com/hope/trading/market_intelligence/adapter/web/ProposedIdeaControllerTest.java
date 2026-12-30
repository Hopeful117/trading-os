package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.ideas.CheckedIdeas;
import com.hope.trading.market_intelligence.application.ideas.IdeaProducer;
import com.hope.trading.market_intelligence.application.ideas.ProposedIdeas;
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

class ProposedIdeaControllerTest {
    private final IdeaProducer ideas = mock(IdeaProducer.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ProposedIdeaController(ideas))
            .setControllerAdvice(new MarketIntelligenceExceptionHandler()).build();

    @Test
    void answersAnAuthenticatedCallerOnly() throws Exception {
        when(ideas.read()).thenReturn(new ProposedIdeas(Instant.EPOCH, List.of(),
                new CheckedIdeas.Rules(24, 60, 30, false, false, false)));
        var request = get("/api/v1/intelligence/trade-ideas");

        mvc.perform(request).andExpect(status().isUnauthorized());
        verifyNoInteractions(ideas);
        mvc.perform(request.principal(new UsernamePasswordAuthenticationToken(new MiAgentPrincipal(UUID.randomUUID(),
                        UUID.randomUUID(), UUID.randomUUID(), 1, "token"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.measuredWith.finishedIdeasForAnAverage").value(30));
    }
}
