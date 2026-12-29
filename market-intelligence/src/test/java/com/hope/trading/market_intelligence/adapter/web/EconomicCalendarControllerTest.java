package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.calendar.EconomicCalendar;
import com.hope.trading.market_intelligence.application.calendar.EconomicCalendarService;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class EconomicCalendarControllerTest {
    private final UUID marketId = UUID.randomUUID();
    private final EconomicCalendarService calendar = mock(EconomicCalendarService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new EconomicCalendarController(calendar))
            .setControllerAdvice(new MarketIntelligenceExceptionHandler()).build();

    @Test
    void readsTwoDaysByDefaultAndExplainsARefusal() throws Exception {
        when(calendar.read(List.of(marketId), 2, false)).thenReturn(new EconomicCalendar(Instant.EPOCH, Instant.EPOCH,
                Instant.EPOCH, List.of(), List.of(), List.of(), 3, List.of(), List.of()));
        when(calendar.read(List.of(marketId), 7, true)).thenThrow(
                new MarketReadingException("ECONOMIC_CALENDAR_UNAVAILABLE", "down", 503));
        var request = get("/api/v1/intelligence/economic-calendar").param("marketIds", marketId.toString());

        mvc.perform(request).andExpect(status().isUnauthorized());
        verifyNoInteractions(calendar);
        var agent = new UsernamePasswordAuthenticationToken(
                new MiAgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, "token"), null, List.of());
        mvc.perform(request.principal(agent)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lowImportanceNotListed").value(3));
        mvc.perform(request.param("days", "7").param("includeLow", "true"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ECONOMIC_CALENDAR_UNAVAILABLE"))
                .andExpect(jsonPath("$.nextStep").value("RETRY_LATER"));
    }
}
