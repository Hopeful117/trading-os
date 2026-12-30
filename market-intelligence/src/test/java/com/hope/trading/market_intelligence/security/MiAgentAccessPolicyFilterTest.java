package com.hope.trading.market_intelligence.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MiAgentAccessPolicyFilterTest {
    private final MiAgentAccessPolicyFilter filter = new MiAgentAccessPolicyFilter();
    private final UUID scopeId = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @Test
    void allowsHistoricalAgentRoutes() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(agent(), "token"));
        for (String path : new String[]{
                "/api/v1/intelligence/research/readiness",
                "/api/v1/intelligence/research/" + scopeId + "/readiness",
                "/api/v1/intelligence/research/" + scopeId + "/exports",
                "/api/v1/intelligence/research/exports/" + scopeId}) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
            if (path.contains("/exports/") && !path.endsWith("/exports")) {
                request = new MockHttpServletRequest("GET", path);
            }
            MockHttpServletResponse response = new MockHttpServletResponse();
            FilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertThat(response.getStatus()).isNotEqualTo(403);
            assertThat(((MockFilterChain) chain).getRequest()).isNotNull();
        }
    }

    @Test
    void allowsTraderFacingOpportunityAndThesisReads() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(agent(), "token"));
        for (String path : new String[]{
                "/api/v1/opportunities",
                 "/api/v1/opportunities/active",
                 "/api/v1/opportunities/00000000-0000-4000-8000-000000000001",
                 "/api/v1/passive-awareness",
                 "/api/v1/intelligence/market-theses/latest",
                "/api/v1/intelligence/market-theses/00000000-0000-4000-8000-000000000001/versions/1"}) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(new MockHttpServletRequest("GET", path), response, chain);
            assertThat(response.getStatus()).isNotEqualTo(403);
            assertThat(chain.getRequest()).isNotNull();
        }
    }

    @Test
    void allowsAgentMarketScanRoutes() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(agent(), "token"));
        for (String methodAndPath : new String[]{
                "POST /api/v1/intelligence/scans",
                "GET /api/v1/intelligence/scans",
                "GET /api/v1/intelligence/scans/11111111-1111-4111-8111-111111111111"}) {
            String[] parts = methodAndPath.split(" ", 2);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(new MockHttpServletRequest(parts[0], parts[1]), response, chain);
            assertThat(response.getStatus()).isNotEqualTo(403);
            assertThat(chain.getRequest()).isNotNull();
        }
    }

    @Test
    void allowsOnlyTheReadOfOneMarketAmongTheAnalyses() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(agent(), "token"));
        assertThat(statusOf("GET", "/api/v1/intelligence/market-readings/" + scopeId)).isEqualTo(200);
        assertThat(statusOf("GET", "/api/v1/intelligence/market-readings/" + scopeId + "/trade-idea")).isEqualTo(200);
        assertThat(statusOf("GET", "/api/v1/intelligence/market-comparison")).isEqualTo(200);
        assertThat(statusOf("GET", "/api/v1/intelligence/economic-calendar")).isEqualTo(200);
        assertThat(statusOf("GET", "/api/v1/intelligence/market-watch")).isEqualTo(200);
        assertThat(statusOf("GET", "/api/v1/intelligence/market-links")).isEqualTo(200);
        assertThat(statusOf("GET", "/api/v1/intelligence/range-forecasts/" + scopeId)).isEqualTo(200);
        assertThat(statusOf("GET", "/api/v1/intelligence/checked-ideas")).isEqualTo(200);
        assertThat(statusOf("GET", "/api/v1/intelligence/trade-ideas")).isEqualTo(200);
        for (String methodAndPath : new String[]{
                "POST /api/v1/intelligence/range-forecasts/" + scopeId,
                "GET /api/v1/intelligence/range-forecasts",
                "GET /api/v1/intelligence/range-forecasts/" + scopeId + "/anything",
                "POST /api/v1/intelligence/market-links",
                "POST /api/v1/intelligence/checked-ideas",
                "DELETE /api/v1/intelligence/checked-ideas",
                "POST /api/v1/intelligence/trade-ideas",
                "GET /api/v1/intelligence/trade-ideas/anything",
                "GET /api/v1/intelligence/market-links/anything",
                "POST /api/v1/intelligence/market-watch",
                "PUT /api/v1/intelligence/market-watch",
                "DELETE /api/v1/intelligence/market-watch",
                "GET /api/v1/intelligence/market-watch/anything",
                "POST /api/v1/intelligence/economic-calendar",
                "GET /api/v1/intelligence/economic-calendar/anything",
                "GET /api/v1/news/events",
                "GET /internal/v1/news/calendar",
                "POST /api/v1/intelligence/market-comparison",
                "GET /api/v1/intelligence/market-comparison/anything",
                "POST /api/v1/intelligence/market-readings/" + scopeId,
                "GET /api/v1/intelligence/market-readings",
                "GET /api/v1/intelligence/market-readings/" + scopeId + "/anything",
                "POST /api/v1/intelligence/market-readings/" + scopeId + "/trade-idea",
                "GET /api/v1/intelligence/market-readings/" + scopeId + "/trade-idea/anything",
                "GET /api/v1/intelligence/trend-context/" + scopeId,
                "GET /api/v1/intelligence/decision-context/" + scopeId,
                "POST /api/v1/intelligence/analyses"}) {
            String[] parts = methodAndPath.split(" ", 2);
            assertThat(statusOf(parts[0], parts[1])).as(methodAndPath).isEqualTo(403);
        }
    }

    private int statusOf(String method, String path) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(method, path), response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void rejectsHistoricalAgentRoutesWithMalformedPath() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(agent(), "token"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("POST",
                        "/api/v1/intelligence/research/not-a-uuid/readiness"), response, new MockFilterChain());
        assertThat(response.getStatus()).isEqualTo(403);
    }

    private MiAgentPrincipal agent() {
        return new MiAgentPrincipal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, "token-id");
    }
}
