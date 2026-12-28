package com.hope.trading.broker_service.broker;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Date;
import com.hope.trading.broker_service.broker.application.service.BrokerOperationServices.GetRiskSnapshotService;
import com.hope.trading.broker_service.broker.application.service.BrokerOperationServices.GetAccountSnapshotV2Service;
import com.hope.trading.broker_service.broker.application.service.BrokerOperationServices.GetTechnicalCapabilitiesService;
import com.hope.trading.broker_service.broker.application.service.BrokerOperationServices.PreviewMarginService;
import com.hope.trading.broker_service.broker.infrastructure.persistence.HistoricalFeeScheduleRepository;
import com.hope.trading.broker_service.broker.domain.capability.SnapshotTrigger;
import com.hope.trading.broker_service.broker.domain.exception.BrokerExceptions.BrokerAuthorizationException;
import com.hope.trading.broker_service.broker.domain.model.BrokerModels.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class BrokerApiSecurityIntegrationTest {
    @Autowired MockMvc mvc;
    @MockitoBean GetRiskSnapshotService riskSnapshots;
    @MockitoBean GetAccountSnapshotV2Service accountSnapshotsV2;
    @MockitoBean GetTechnicalCapabilitiesService technicalCapabilities;
    @MockitoBean PreviewMarginService marginPreviews;
    @MockitoBean HistoricalFeeScheduleRepository historicalFeeSchedules;
    @Test void internalApiRequiresServiceJwtAndValidatesDtos() throws Exception {mvc.perform(post("/internal/v1/executions").contentType(MediaType.APPLICATION_JSON).content("{}" )).andExpect(status().isUnauthorized());mvc.perform(post("/internal/v1/executions").header("X-Service-Authorization","Bearer "+serviceToken()).contentType(MediaType.APPLICATION_JSON).content("{}" )).andExpect(status().isBadRequest());}
    @Test void historicalFeesRequiresServiceJwt() throws Exception {
        mvc.perform(get("/internal/v1/historical-fees/eligible")
                .queryParam("brokerAccountId", UUID.randomUUID().toString())
                .queryParam("provider", "KRAKEN")
                .queryParam("productType", "LINEAR_PERPETUAL")
                .queryParam("instrument", "PF_XBTUSD")
                .queryParam("executionTime", "2026-10-19T16:00:00Z")
                .queryParam("researchCutoff", "2026-10-19T18:00:00Z"))
                .andExpect(status().isUnauthorized());
    }
    @Test void ctraderOAuthCallbackIsReachableWithoutUserJwt() throws Exception {
         mvc.perform(get("/api/v1/broker-accounts/ctrader/authorization/callback")
                 .queryParam("state", "invalid"))
                 .andExpect(status().isSeeOther())
                 .andExpect(header().string("Location", "http://localhost:17085/accounts?ctrader=failed"));
    }
    @Test void ctraderInstrumentMetadataRequiresUserJwt() throws Exception {
        mvc.perform(get("/internal/v1/broker-accounts/{id}/ctrader/instrument/metadata", UUID.randomUUID())
                .queryParam("instrument", "EURUSD"))
                .andExpect(status().isUnauthorized());
    }
    @Test void publicCtraderValidationRequiresUserJwt() throws Exception {
        mvc.perform(get("/api/v1/broker-accounts/{id}/ctrader/validation", UUID.randomUUID())
                .queryParam("instrument", "EURUSD"))
                .andExpect(status().isUnauthorized());
    }

    @Test void historicalFeesAllowsAuthorizedServiceOnly() throws Exception {
        mvc.perform(get("/internal/v1/historical-fees/eligible")
                .queryParam("brokerAccountId", UUID.randomUUID().toString())
                .queryParam("provider", "KRAKEN")
                .queryParam("productType", "LINEAR_PERPETUAL")
                .queryParam("instrument", "PF_XBTUSD")
                .queryParam("executionTime", "2026-10-19T16:00:00Z")
                .queryParam("researchCutoff", "2026-10-19T18:00:00Z")
                .header("X-Service-Authorization", "Bearer " + serviceToken()))
                .andExpect(status().isNotFound());
    }
    @Test void historicalFeesAllowsMarketIntelligenceService() throws Exception {
        mvc.perform(get("/internal/v1/historical-fees/eligible")
                .queryParam("brokerAccountId", UUID.randomUUID().toString())
                .queryParam("provider", "KRAKEN")
                .queryParam("productType", "LINEAR_PERPETUAL")
                .queryParam("instrument", "PF_XBTUSD")
                .queryParam("executionTime", "2026-10-19T16:00:00Z")
                .queryParam("researchCutoff", "2026-10-19T18:00:00Z")
                .header("X-Service-Authorization", "Bearer " + serviceTokenWithIssuer(
                        "market-intelligence", "broker-service", Instant.now().plusSeconds(60),
                        java.util.Base64.getDecoder().decode("QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI="))))
                .andExpect(status().isNotFound());
    }
    @Test void riskSnapshotUsesAuthenticatedOwner() throws Exception {
        UUID account=UUID.randomUUID(),owner=UUID.fromString("11111111-1111-1111-1111-111111111111");
        Instant from=Instant.parse("2026-08-01T00:00:00Z"),to=Instant.parse("2026-08-02T00:00:00Z");
        when(riskSnapshots.get(owner,account,from,to)).thenReturn(new RiskSnapshot(account,1,to,
                SnapshotCompleteness.COMPLETE,List.of(),Map.of(),new AccountRiskFacts("USD",null,null,null,null),
                List.of(),List.of(),List.of()));
        mvc.perform(get("/internal/v1/broker-accounts/{id}/risk-snapshot",account)
                .queryParam("from",from.toString()).queryParam("to",to.toString())
                .header("X-Actor-Id",UUID.randomUUID().toString())
                .header("X-Service-Authorization","Bearer "+serviceToken(owner))).andExpect(status().isOk());
        verify(riskSnapshots).get(owner,account,from,to);
    }
    @Test void riskSnapshotRejectsCrossAccountAccess() throws Exception {
        UUID account=UUID.randomUUID(),owner=UUID.fromString("11111111-1111-1111-1111-111111111111");
        Instant from=Instant.parse("2026-08-01T00:00:00Z"),to=Instant.parse("2026-08-02T00:00:00Z");
        when(riskSnapshots.get(owner,account,from,to)).thenThrow(new BrokerAuthorizationException("denied"));
        mvc.perform(get("/internal/v1/broker-accounts/{id}/risk-snapshot",account)
                .queryParam("from",from.toString()).queryParam("to",to.toString())
                .header("X-Service-Authorization","Bearer "+serviceToken(owner))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BROKER_AUTHORIZATION_FAILED"));
    }
    @Test void riskSnapshotRequiresDelegatedActor() throws Exception {
        UUID account=UUID.randomUUID();
        Instant from=Instant.parse("2026-08-01T00:00:00Z"),to=Instant.parse("2026-08-02T00:00:00Z");
        mvc.perform(get("/internal/v1/broker-accounts/{id}/risk-snapshot",account)
                .queryParam("from",from.toString()).queryParam("to",to.toString())
                .header("X-Service-Authorization","Bearer "+serviceTokenWithoutActor()))
                .andExpect(status().isForbidden());
    }
    @Test void accountSnapshotV2RequiresDelegatedActor() throws Exception {
        mvc.perform(get("/internal/v2/broker-accounts/{id}/snapshot", UUID.randomUUID())
                .header("X-Service-Authorization", "Bearer " + serviceTokenWithoutActor()))
                .andExpect(status().isForbidden());
    }
    @Test void accountSnapshotV2UsesAuthenticatedOwner() throws Exception {
        UUID account = UUID.randomUUID();
        UUID owner = UUID.fromString("11111111-1111-1111-1111-111111111111");
        when(accountSnapshotsV2.get(owner, account, SnapshotTrigger.USER_REQUEST)).thenReturn(new BrokerAccountSnapshotV2(
                account, com.hope.trading.broker_service.connection.domain.BrokerProviderId.KRAKEN,
                "external-1", Map.of("USD", new java.math.BigDecimal("1000")), List.of(),
                Instant.parse("2026-10-23T10:00:00Z")));

        mvc.perform(get("/internal/v2/broker-accounts/{id}/snapshot", account)
                .header("X-Service-Authorization", "Bearer " + serviceToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.brokerAccountId").value(account.toString()))
                .andExpect(jsonPath("$.externalAccountId").value("external-1"))
                .andExpect(jsonPath("$.balances.USD").value(1000));
        verify(accountSnapshotsV2).get(owner, account, SnapshotTrigger.USER_REQUEST);
    }
    @Test void accountSnapshotV2AcceptsAnAutomaticTriggerOnlyFromAKnownList() throws Exception {
        UUID account = UUID.randomUUID();
        UUID owner = UUID.fromString("11111111-1111-1111-1111-111111111111");
        mvc.perform(get("/internal/v2/broker-accounts/{id}/snapshot", account)
                .queryParam("trigger", "AUTOMATIC")
                .header("X-Service-Authorization", "Bearer " + serviceToken(owner)))
                .andExpect(status().isOk());
        verify(accountSnapshotsV2).get(owner, account, SnapshotTrigger.AUTOMATIC);
        mvc.perform(get("/internal/v2/broker-accounts/{id}/snapshot", account)
                .queryParam("trigger", "OTHER")
                .header("X-Service-Authorization", "Bearer " + serviceToken(owner)))
                .andExpect(status().isBadRequest());
    }
    @Test void technicalCapabilitiesRequiresDelegatedActor() throws Exception {
        mvc.perform(get("/internal/v1/broker-accounts/{id}/capabilities",UUID.randomUUID())
                .queryParam("instrument","BTC/USD")
                .header("X-Service-Authorization","Bearer "+serviceTokenWithoutActor()))
                .andExpect(status().isForbidden());
    }
    @Test void technicalCapabilitiesAcceptsAuthenticatedDelegatedActor() throws Exception {
        UUID account=UUID.randomUUID(),owner=UUID.fromString("11111111-1111-1111-1111-111111111111");
        when(technicalCapabilities.get(owner,account,"BTC/USD")).thenReturn(new TechnicalCapabilities(account,"KRAKEN","BTC/USD",1,
                Instant.parse("2026-08-01T00:00:00Z"),List.of(OrderType.MARKET,OrderType.LIMIT),List.of(java.math.BigDecimal.ONE,new java.math.BigDecimal("2")),List.of(java.math.BigDecimal.ONE)));
        mvc.perform(get("/internal/v1/broker-accounts/{id}/capabilities",account).queryParam("instrument","BTC/USD")
                .header("X-Service-Authorization","Bearer "+serviceToken(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.supportedBuyLeverageLevels[1]").value(2))
                .andExpect(jsonPath("$.supportedSellLeverageLevels[0]").value(1));
        verify(technicalCapabilities).get(owner,account,"BTC/USD");
    }
    @Test void technicalCapabilitiesBatchAcceptsAuthenticatedDelegatedActor() throws Exception {
        UUID account=UUID.randomUUID(),owner=UUID.fromString("11111111-1111-1111-1111-111111111111");
        when(technicalCapabilities.get(owner,account,List.of("BTC/USD","ETH/USD"))).thenReturn(List.of());
        mvc.perform(post("/internal/v1/broker-accounts/{id}/capabilities/batch",account)
                .contentType(MediaType.APPLICATION_JSON).content("{\"instruments\":[\"BTC/USD\",\"ETH/USD\"]}")
                .header("X-Service-Authorization","Bearer "+serviceToken(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$",hasSize(0)));
        verify(technicalCapabilities).get(owner,account,List.of("BTC/USD","ETH/USD"));
    }
    @Test void marginPreviewAcceptsAuthenticatedDelegatedActor() throws Exception {
        UUID account=UUID.randomUUID(),owner=UUID.fromString("11111111-1111-1111-1111-111111111111");
        when(marginPreviews.preview(any(MarginPreviewRequest.class),eq(owner))).thenReturn(new MarginPreview(account,"BTC/USD",
                new java.math.BigDecimal("100"),"USD","KRAKEN_ASSET_PAIRS_MARGIN",1,Instant.parse("2026-08-01T00:00:00Z")));
        mvc.perform(post("/internal/v1/broker-accounts/{id}/margin-preview",account).contentType(MediaType.APPLICATION_JSON)
                .content("{\"brokerAccountId\":\""+account+"\",\"instrument\":\"BTC/USD\",\"side\":\"BUY\",\"quantity\":1,\"price\":100}")
                .header("X-Service-Authorization","Bearer "+serviceToken(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(100)).andExpect(jsonPath("$.currency").value("USD"));
        verify(marginPreviews).preview(any(MarginPreviewRequest.class),eq(owner));
    }
    @Test void marginPreviewRejectsPathAndBodyAccountMismatch() throws Exception {
        UUID pathAccount=UUID.randomUUID(),bodyAccount=UUID.randomUUID();
        mvc.perform(post("/internal/v1/broker-accounts/{id}/margin-preview",pathAccount)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"brokerAccountId\":\""+bodyAccount+"\",\"instrument\":\"BTC/USD\",\"side\":\"BUY\",\"quantity\":1,\"price\":100}")
                .header("X-Service-Authorization","Bearer "+serviceToken()))
                .andExpect(status().isBadRequest());
    }
    @Test void rejectsInvalidSignature() throws Exception {assertUnauthorized(serviceTokenWithKey("broker-service", Instant.now().plusSeconds(60),
            java.util.Base64.getDecoder().decode("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")));}
    @Test void rejectsExpiredToken() throws Exception {assertUnauthorized(serviceTokenWithKey("broker-service", Instant.now().minusSeconds(1),
            java.util.Base64.getDecoder().decode("QUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUE=")));}
    @Test void rejectsWrongAudience() throws Exception {assertUnauthorized(serviceTokenWithKey("market-data", Instant.now().plusSeconds(60),
            java.util.Base64.getDecoder().decode("QUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUE=")));}
    @Test void rejectsUnauthorizedValidCaller() throws Exception {assertForbidden(serviceTokenWithIssuer("other-service", "broker-service", Instant.now().plusSeconds(60),
            java.util.Base64.getDecoder().decode("QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=")));}
    private String serviceToken(){return serviceToken(UUID.fromString("11111111-1111-1111-1111-111111111111"));}
    private String serviceToken(UUID actor){return serviceTokenWithKey("broker-service",Instant.now().plusSeconds(60),java.util.Base64.getDecoder().decode("QUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUE="),actor);}
    private String serviceTokenWithoutActor(){return serviceTokenWithKey("broker-service",Instant.now().plusSeconds(60),java.util.Base64.getDecoder().decode("QUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUE="));}
    private String serviceTokenWithKey(String audience,Instant expiration,byte[] key){return serviceTokenWithKey(audience,expiration,key,null);}
    private String serviceTokenWithKey(String audience,Instant expiration,byte[] key,UUID actor){return serviceTokenWithIssuer("trading-core",audience,expiration,key,actor);}
    private String serviceTokenWithIssuer(String issuer,String audience,Instant expiration,byte[] key){return serviceTokenWithIssuer(issuer,audience,expiration,key,null);}
    private String serviceTokenWithIssuer(String issuer,String audience,Instant expiration,byte[] key,UUID actor){var builder=Jwts.builder().subject(issuer).issuer(issuer).audience().add(audience).and().claim("type","service").issuedAt(Date.from(Instant.now())).expiration(Date.from(expiration));if(actor!=null)builder.claim("actor_id",actor.toString());return builder.signWith(Keys.hmacShaKeyFor(key)).compact();}
    private void assertUnauthorized(String token) throws Exception {mvc.perform(get("/internal/v1/broker-accounts/{id}/risk-snapshot",UUID.randomUUID()).queryParam("from",Instant.now().toString()).queryParam("to",Instant.now().plusSeconds(1).toString()).header("X-Service-Authorization","Bearer "+token)).andExpect(status().isUnauthorized());}
    private void assertForbidden(String token) throws Exception {mvc.perform(get("/internal/v1/broker-accounts/{id}/risk-snapshot",UUID.randomUUID()).queryParam("from",Instant.now().toString()).queryParam("to",Instant.now().plusSeconds(1).toString()).header("X-Service-Authorization","Bearer "+token)).andExpect(status().isForbidden());}
}
