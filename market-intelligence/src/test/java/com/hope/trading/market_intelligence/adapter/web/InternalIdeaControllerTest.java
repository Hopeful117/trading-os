package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.ideas.CheckedIdeaService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InternalIdeaControllerTest {
    private final CheckedIdeaService ideas = mock(CheckedIdeaService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new InternalIdeaController(ideas)).build();
    private final UUID owner = UUID.randomUUID();

    @Test
    void readsTheIdeasOfTheGivenTrader() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        mvc.perform(get("/internal/v1/ideas").param("ownerId", owner.toString())
                .param("ideaIds", first.toString(), second.toString())).andExpect(status().isOk());
        verify(ideas).find(owner, List.of(first, second));

        mvc.perform(get("/internal/v1/ideas/checked").param("ownerId", owner.toString())
                .param("from", "2026-12-01T00:00:00Z").param("until", "2026-12-30T00:00:00Z"))
                .andExpect(status().isOk());
        verify(ideas).between(owner, Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-30T00:00:00Z"));
    }
}
