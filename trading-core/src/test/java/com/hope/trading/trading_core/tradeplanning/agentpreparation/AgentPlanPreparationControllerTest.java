package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import com.hope.trading.trading_core.agent.operation.api.AgentOperationExceptionHandler;
import com.hope.trading.trading_core.security.AgentPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AgentPlanPreparationControllerTest {
    private final AgentPlanPreparationService service = mock(AgentPlanPreparationService.class);
    private final PlanSizesService sizes = mock(PlanSizesService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AgentPlanPreparationController(service, sizes))
            .setControllerAdvice(new AgentOperationExceptionHandler(), new AgentPlanPreparationRequestHandler()).build();
    private final AgentPrincipal agent =
            new AgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, "token");
    private final UsernamePasswordAuthenticationToken authentication =
            new UsernamePasswordAuthenticationToken(agent, null, List.of());

    @Test
    void acceptsACompleteRequest() throws Exception {
        send(body("\"1.0725\"", "\"Above the last high\"")).andExpect(status().isOk());

        verify(service).prepare(eq(agent), any(), eq("key"), any());
    }

    @Test
    void refusesAMissingStopLossOrReasonWithTheNameOfTheField() throws Exception {
        send(body("null", "\"Above the last high\"")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PLAN_REQUEST"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.endsWith(": stopLoss.")));
        send(body("\"1.0725\"", "\" \"")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.endsWith(": stopRationale.")));
        send(body("\"abc\"", "\"x\"")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void readsTheStopsAndTheTargetsOfAComparison() throws Exception {
        UUID account = UUID.randomUUID();
        UUID market = UUID.randomUUID();
        mvc.perform(comparison(account, market).param("stopLosses", "1.0725", "1.0755").param("targets", "1.0625")
                .param("riskAmount", "200")).andExpect(status().isOk());

        verify(sizes).compare(eq(agent), eq(account), eq(new PlanSizes.Query(market,
                AgentPlanPreparationDtos.Direction.SHORT, AgentPlanPreparationDtos.EntryType.MARKET, null,
                List.of(new BigDecimal("1.0725"), new BigDecimal("1.0755")), List.of(new BigDecimal("1.0625")),
                new BigDecimal("200"))), any());
    }

    @Test
    void refusesAComparisonWithoutAStopOrWithAWrongValue() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(comparison(id, id)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PLAN_REQUEST"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.endsWith(": stopLosses.")));
        mvc.perform(comparison(id, id).param("stopLosses", "-1")).andExpect(status().isBadRequest());
        mvc.perform(comparison(id, id).param("stopLosses", "abc")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PLAN_REQUEST"));
        mvc.perform(comparison(id, id).param("stopLosses", "1", "2", "3", "4", "5", "6"))
                .andExpect(status().isBadRequest());
        mvc.perform(comparison(id, id).param("stopLosses", "1").principal(
                new UsernamePasswordAuthenticationToken("user", null, List.of()))).andExpect(status().isForbidden());
        verifyNoInteractions(sizes);
    }

    private MockHttpServletRequestBuilder comparison(UUID account, UUID market) {
        return get("/api/v1/agent/broker-accounts/" + account + "/plan-sizes").principal(authentication)
                .param("marketId", market.toString()).param("direction", "SHORT").param("entryType", "MARKET");
    }

    @Test
    void doesNotShowTheRecordToAnAgent() throws Exception {
        mvc.perform(get("/api/v1/trade-plans/" + UUID.randomUUID() + "/agent-preparation").principal(authentication))
                .andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.ResultActions send(String body) throws Exception {
        return mvc.perform(post("/api/v1/agent/trade-plans/manual").principal(authentication)
                .header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String body(String stopLoss, String stopRationale) {
        return """
                {"brokerAccountId":"%s","marketId":"%s","direction":"SHORT","entryType":"MARKET","entryPrice":null,
                 "quantity":"1000","stopLoss":%s,"stopRationale":%s,
                 "takeProfits":[{"price":"1.0625","allocationPercent":"100"}],"thesis":"Trend",
                 "confirmationConditions":["a"],"invalidationConditions":["b"],"managementRules":[]}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), stopLoss, stopRationale);
    }
}
