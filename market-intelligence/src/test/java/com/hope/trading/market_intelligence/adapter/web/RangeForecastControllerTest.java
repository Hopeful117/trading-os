package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.forecast.RangeForecastService;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.security.MiAgentPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RangeForecastControllerTest {
    private final RangeForecastService forecasts = mock(RangeForecastService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new RangeForecastController(forecasts))
            .setControllerAdvice(new MarketIntelligenceExceptionHandler()).build();

    @Test
    void answersAnAuthenticatedCallerAndExplainsARefusal() throws Exception {
        UUID market = UUID.randomUUID();
        when(forecasts.read(market)).thenThrow(new MarketReadingException("FORECAST_MARKET_CLOSES", "Closes", 409));
        var request = get("/api/v1/intelligence/range-forecasts/" + market);

        mvc.perform(request).andExpect(status().isUnauthorized());
        verifyNoInteractions(forecasts);
        mvc.perform(request.principal(new UsernamePasswordAuthenticationToken(new MiAgentPrincipal(UUID.randomUUID(),
                        UUID.randomUUID(), UUID.randomUUID(), 1, "token"), null, List.of())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FORECAST_MARKET_CLOSES"))
                .andExpect(jsonPath("$.nextStep").value("RETRY_LATER"));
    }
}
