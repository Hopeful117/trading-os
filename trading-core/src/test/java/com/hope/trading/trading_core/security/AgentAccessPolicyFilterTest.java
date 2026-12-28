package com.hope.trading.trading_core.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AgentAccessPolicyFilterTest {
    private final AgentAccessPolicyFilter filter = new AgentAccessPolicyFilter();

    @Test
    void allowsOnlyTheDedicatedAgentBusinessPrefix() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(agentAuthentication());
        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/agent/broker-accounts");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        assertThat(response.getStatus()).isEqualTo(200);
        SecurityContextHolder.clearContext();
    }

    @Test
    void keepsDefaultDenyForHumanOnlyRoutes() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(agentAuthentication());
        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/agents");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);

        verifyNoInteractions(chain);
        assertThat(response.getStatus()).isEqualTo(403);
        SecurityContextHolder.clearContext();
    }

    @Test
    void allowsConfirmedPlanDecisionsButNotTheTradersOwnDecisionRoute() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(agentAuthentication());
        UUID id = UUID.randomUUID();

        assertThat(statusOf("POST", "/api/v1/agent/trade-plans/" + id + "/versions/1/decision-forms")).isEqualTo(200);
        assertThat(statusOf("POST", "/api/v1/agent/trade-plan-decision-forms/" + id + "/decision")).isEqualTo(200);
        assertThat(statusOf("GET", "/api/v1/agent/trade-plan-decision-forms/" + id)).isEqualTo(403);
        assertThat(statusOf("POST", "/api/v1/trade-plans/" + id + "/versions/1/decisions")).isEqualTo(403);
        assertThat(statusOf("GET", "/api/v1/trade-plans/" + id + "/client-decision")).isEqualTo(403);
        SecurityContextHolder.clearContext();
    }

    @Test
    void allowsPreparingAPlanButNotTheTradersOwnCreationRoute() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(agentAuthentication());

        assertThat(statusOf("POST", "/api/v1/agent/trade-plans/manual")).isEqualTo(200);
        assertThat(statusOf("GET", "/api/v1/agent/trade-plans/manual")).isEqualTo(403);
        assertThat(statusOf("POST", "/api/v1/trade-plans/manual")).isEqualTo(403);
        assertThat(statusOf("GET", "/api/v1/trade-plans/" + UUID.randomUUID() + "/agent-preparation")).isEqualTo(403);
        SecurityContextHolder.clearContext();
    }

    @Test
    void refusesTheRiskPolicyOfAnAccount() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(agentAuthentication());
        String policy = "/broker-accounts/" + UUID.randomUUID() + "/risk-policy";

        assertThat(statusOf("GET", "/api/v1" + policy)).isEqualTo(403);
        assertThat(statusOf("POST", "/api/v1" + policy + "/changes")).isEqualTo(403);
        assertThat(statusOf("POST", "/api/v1/agent" + policy + "/changes")).isEqualTo(403);
        SecurityContextHolder.clearContext();
    }

    private int statusOf(String method, String path) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(method, path), response, mock(FilterChain.class));
        return response.getStatus();
    }

    @Test
    void deniesUnsupportedAgentBusinessRoutesAndMethods() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(agentAuthentication());
        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/agent/broker-accounts");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);

        verifyNoInteractions(chain);
        assertThat(response.getStatus()).isEqualTo(403);
        SecurityContextHolder.clearContext();
    }

    @Test
    void allowsAgentMarketCapabilityQueries() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(agentAuthentication());
        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest request = new MockHttpServletRequest(
                "POST", "/api/v1/agent/broker-accounts/" + UUID.randomUUID() + "/market-capabilities");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        assertThat(response.getStatus()).isEqualTo(200);
        SecurityContextHolder.clearContext();
    }

    @Test
    void allowsAgentTradePlanCreationFromAnOpportunity() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(agentAuthentication());
        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest request = new MockHttpServletRequest(
                "POST", "/api/v1/agent/trade-plans/opportunities/" + UUID.randomUUID());
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        assertThat(response.getStatus()).isEqualTo(200);
        SecurityContextHolder.clearContext();
    }

    private UsernamePasswordAuthenticationToken agentAuthentication() {
        return new UsernamePasswordAuthenticationToken(
                new AgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, "token"), null);
    }
}
