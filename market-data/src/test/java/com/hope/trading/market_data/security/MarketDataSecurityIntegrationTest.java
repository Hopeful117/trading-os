package com.hope.trading.market_data.security;

import com.hope.trading.market_data.service.MarketPriceSnapshotService;
import com.hope.trading.market_data.service.MarketFactsService;
import com.hope.trading.market_data.service.MarketSynchronization;
import com.hope.trading.market_data.service.OrderBookReplayService;
import com.hope.trading.market_data.service.OrderBookRetentionService;
import com.hope.trading.market_data.service.OrderBookEvidenceSegmentBackfillService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import java.util.Base64;
import java.util.Date;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MarketDataSecurityIntegrationTest {
    private static final String SECRET =
            "YWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFh";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MarketPriceSnapshotService snapshotService;

    @MockitoBean
    private MarketFactsService marketFactsService;

    @MockitoBean
    private MarketSynchronization marketSynchronization;

    @MockitoBean
    private OrderBookReplayService orderBookReplayService;

    @MockitoBean
    private OrderBookRetentionService orderBookRetentionService;

    @MockitoBean
    private OrderBookEvidenceSegmentBackfillService backfillService;

    @Test
    void internalSnapshotRequiresServiceCredential() throws Exception {
        mockMvc.perform(post("/internal/markets/prices/snapshot")
                        .contentType("application/json")
                        .content("{\"marketIds\":[]}"))
                .andExpect(status().isUnauthorized());
    }

    /** cTrader is off in this test: a service passes the security and finds nothing. */
    @Test
    void theMarketsOfTheAccountNeedAServiceCredential() throws Exception {
        for (var request : java.util.List.of(get("/api/v1/ctrader/markets"), post("/api/v1/ctrader/markets"))) {
            mockMvc.perform(request).andExpect(status().isUnauthorized());
            mockMvc.perform(request.header("X-Service-Authorization", "Bearer " + serviceToken()))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void validTradingCoreCredentialCanUseInternalSnapshot() throws Exception {
        mockMvc.perform(post("/internal/markets/prices/snapshot")
                        .header("X-Service-Authorization", "Bearer " + serviceToken())
                        .contentType("application/json")
                        .content("{\"marketIds\":[]}"))
                .andExpect(status().isOk());
    }

    @Test
    void credentialSignedForAnotherServiceIsRejected() throws Exception {
        mockMvc.perform(post("/internal/markets/prices/snapshot")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("other-service"))
                        .contentType("application/json")
                        .content("{\"marketIds\":[]}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void marketIntelligenceCredentialCanUseOnlyMarketFactsEndpoint() throws Exception {
        mockMvc.perform(get("/internal/v1/market-facts/00000000-0000-0000-0000-000000000001")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("market-intelligence"))
                        .param("interval", "ONE_MINUTE")
                        .param("activityWindowMinutes", "3")
                        .param("readinessLookbackCandles", "3")
                        .param("minimumCompletedCandles", "1")
                        .param("maxObservationAgeSeconds", "300"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/internal/markets/prices/snapshot")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("market-intelligence"))
                        .contentType("application/json")
                        .content("{\"marketIds\":[]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void marketIntelligenceCredentialCanUseOrderBookReplay() throws Exception {
        org.mockito.Mockito.when(orderBookReplayService.replay(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(25),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.isNull())).thenReturn(
                org.mockito.Mockito.mock(com.hope.trading.market_data.model.OrderBookReplayResult.class));

        mockMvc.perform(get("/internal/v1/order-book/replay/00000000-0000-0000-0000-000000000001")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("market-intelligence"))
                        .param("depth", "25")
                        .param("asOf", "2026-10-20T00:00:00Z"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/internal/v1/order-book/replay/00000000-0000-0000-0000-000000000001")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("market-intelligence"))
                        .param("depth", "25")
                        .param("asOf", "2026-10-20T00:00:00Z")
                        .param("semanticIdentity", "order-book-replay:v1:sample"))
                .andExpect(status().isOk());
        org.mockito.Mockito.verify(orderBookReplayService, org.mockito.Mockito.times(2)).replay(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(25),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void tradingCoreCredentialCannotUseMarketIntelligenceReplayEndpoint() throws Exception {
        mockMvc.perform(get("/internal/v1/order-book/replay/00000000-0000-0000-0000-000000000001")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("trading-core"))
                        .param("depth", "25")
                        .param("asOf", "2026-10-20T00:00:00Z"))
                .andExpect(status().isForbidden());
    }

    @Test
    void bothAuthorizedServicesCanUseRetentionEndpoint() throws Exception {
        String body = "{\"dependencyKey\":\"test\",\"consumerType\":\"TEST\","
                + "\"consumerIdentity\":\"sample\",\"artifactId\":null,\"sequenceId\":null,"
                + "\"reason\":\"test\"}";
                mockMvc.perform(post("/internal/v1/order-book/retention/dependencies")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("trading-core"))
                        .contentType("application/json").content(body))
                .andExpect(status().isOk());
        mockMvc.perform(post("/internal/v1/order-book/retention/dependencies")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("market-intelligence"))
                        .contentType("application/json").content(body))
                .andExpect(status().isOk());
    }

    @Test
    void unauthorizedServiceCannotUseRetentionEndpoint() throws Exception {
        mockMvc.perform(post("/internal/v1/order-book/retention/dependencies")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("other-service"))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authorizedServiceCanPromoteReplayArtifact() throws Exception {
        org.mockito.Mockito.when(orderBookRetentionService.promote(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("research:test"),
                org.mockito.ArgumentMatchers.eq("test promotion"))).thenReturn(null);

        mockMvc.perform(post("/internal/v1/order-book/retention/artifacts")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("market-intelligence"))
                        .contentType("application/json")
                        .content("{\"replay\":null,\"semanticIdentity\":\"research:test\","
                                + "\"promotionReason\":\"test promotion\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void unavailableCanonicalReplayIsReportedAsAConflict() throws Exception {
        org.mockito.Mockito.when(orderBookRetentionService.promoteCanonical(
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt(),
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any()))
                .thenThrow(new com.hope.trading.market_data.exception.OrderBookReplayUnavailableException(
                        "only an available replay can be promoted; status=UNAVAILABLE"));

        mockMvc.perform(post("/internal/v1/order-book/retention/artifacts/canonical")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("market-intelligence"))
                        .contentType("application/json")
                        .content("{\"depth\":25}"))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.code").value("ORDER_BOOK_REPLAY_UNAVAILABLE"));
    }

    @Test
    void unauthorizedServiceCannotPromoteReplayArtifact() throws Exception {
        mockMvc.perform(post("/internal/v1/order-book/retention/artifacts")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("other-service"))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authorizedServiceCanCheckReusableReplayArtifact() throws Exception {
        org.mockito.Mockito.when(orderBookRetentionService.isReusableArtifact("research:test"))
                .thenReturn(true);

        mockMvc.perform(get("/internal/v1/order-book/retention/artifacts/research:test/reusable")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("market-intelligence")))
                .andExpect(status().isOk());
    }

    @Test
    void unauthorizedServiceCannotCheckReusableReplayArtifact() throws Exception {
        mockMvc.perform(get("/internal/v1/order-book/retention/artifacts/research:test/reusable")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("other-service")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authorizedServiceCanPreviewRetention() throws Exception {
        org.mockito.Mockito.when(orderBookRetentionService.previewRetirement()).thenReturn(
                new OrderBookRetentionService.RetirementPreview("fingerprint", Instant.now(), List.of()));

        mockMvc.perform(get("/internal/v1/order-book/retention/preview")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("market-intelligence")))
                .andExpect(status().isOk());
    }

    @Test
    void unauthorizedServiceCannotPreviewRetention() throws Exception {
        mockMvc.perform(get("/internal/v1/order-book/retention/preview")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("other-service")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authorizedServiceCanRunOneBoundedBackfillBatch() throws Exception {
        org.mockito.Mockito.when(backfillService.backfill(1, 10)).thenReturn(
                new OrderBookEvidenceSegmentBackfillService.BackfillResult(
                        1, 1, 25, 1, 1, 0, 1, true, java.time.Duration.ofMillis(12)));

        mockMvc.perform(post("/internal/v1/order-book/retention/backfill")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("market-intelligence"))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isOk());
    }

    @Test
    void unauthorizedServiceCannotRunBackfill() throws Exception {
        mockMvc.perform(post("/internal/v1/order-book/retention/backfill")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("other-service"))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownServiceCannotUseMarketFactsEndpoint() throws Exception {
        mockMvc.perform(get("/internal/v1/market-facts/00000000-0000-0000-0000-000000000001")
                        .header("X-Service-Authorization", "Bearer " + serviceToken("other-service"))
                        .param("interval", "ONE_MINUTE")
                        .param("activityWindowMinutes", "3")
                        .param("readinessLookbackCandles", "3")
                        .param("minimumCompletedCandles", "1")
                        .param("maxObservationAgeSeconds", "300"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void publicCatalogueRemainsAvailableWithoutServiceCredential() throws Exception {
        mockMvc.perform(get("/api/v1/markets"))
                .andExpect(status().isOk());
    }

    @Test
    void marketSynchronizationRequiresServiceCredential() throws Exception {
        mockMvc.perform(post("/api/v1/markets/synchronize"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void subscriptionMutationRequiresServiceCredential() throws Exception {
        mockMvc.perform(post("/api/v1/markets/00000000-0000-0000-0000-000000000001/subscriptions")
                        .contentType("application/json")
                        .content("{\"type\":\"TICKER\",\"parameters\":{}}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void serviceCredentialCanUseMarketSynchronization() throws Exception {
        mockMvc.perform(post("/api/v1/markets/synchronize")
                        .header("X-Service-Authorization", "Bearer " + serviceToken()))
                .andExpect(status().isOk());
    }

    @Test
    void cTraderAuthorizationStatusRequiresServiceCredential() throws Exception {
        mockMvc.perform(get("/api/v1/ctrader/authorization/00000000-0000-0000-0000-000000000001"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void serviceCredentialCanReachCTraderAuthorizationStatus() throws Exception {
        // cTrader is disabled in this profile: 404 proves the request passed the security chain.
        mockMvc.perform(get("/api/v1/ctrader/authorization/00000000-0000-0000-0000-000000000001")
                        .header("X-Service-Authorization", "Bearer " + serviceToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void cTraderAuthorizationCallbackStaysReachableWithoutServiceCredential() throws Exception {
        mockMvc.perform(get("/api/v1/ctrader/authorization/callback"))
                .andExpect(status().isNotFound());
    }

    private String serviceToken() {
        return serviceToken("trading-core");
    }

    private String serviceToken(String issuer) {
        Instant now = Instant.now();
        SecretKey key = Keys.hmacShaKeyFor(Base64.getDecoder().decode(SECRET));
        return Jwts.builder()
                .issuer(issuer)
                .subject(issuer)
                .audience().add("market-data").and()
                .claim("type", "service")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .id(UUID.randomUUID().toString())
                .signWith(key)
                .compact();
    }
}
