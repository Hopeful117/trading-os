package com.hope.trading.trading_core.config;

import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.helper.Role;
import com.hope.trading.trading_core.security.ServiceJwtProperties;
import com.hope.trading.trading_core.security.ServiceJwtService;
import com.hope.trading.trading_core.security.AgentPrincipal;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import feign.RequestTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BrokerServiceFeignConfigurationTest {
    private final UUID actor = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void attachesBrokerAudienceAndAuthenticatedActor() {
        ServiceJwtProperties properties = properties();
        var interceptor = new BrokerServiceFeignConfiguration(new ServiceJwtService(properties))
                .brokerServiceAuthenticationInterceptor();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(UserDto.builder().userId(actor).role(Role.ROLE_USER).build(), null));
        RequestTemplate template = new RequestTemplate();

        interceptor.apply(template);

        String token = template.headers().get("X-Service-Authorization").iterator().next().substring(7);
        assertThat(token).contains(".");
        assertThat(template.headers()).containsKey("X-Service-Authorization");
        var claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(properties.getSecret())))
                .build().parseSignedClaims(token).getPayload();
        assertThat(claims.getIssuer()).isEqualTo("trading-core");
        assertThat(claims.getAudience()).containsExactly("broker-service");
        assertThat(claims.get("actor_id", String.class)).isEqualTo(actor.toString());
    }

    @Test
    void doesNotInventActorForSystemCall() {
        ServiceJwtProperties properties = properties();
        var interceptor = new BrokerServiceFeignConfiguration(new ServiceJwtService(properties))
                .brokerServiceAuthenticationInterceptor();
        RequestTemplate template = new RequestTemplate();

        interceptor.apply(template);

        String token = template.headers().get("X-Service-Authorization").iterator().next().substring(7);
        var claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(properties.getSecret())))
                .build().parseSignedClaims(token).getPayload();
        assertThat(claims.getAudience()).containsExactly("broker-service");
        assertThat(claims.get("actor_id")).isNull();
    }

    @Test
    void derivesAgentDelegationFromValidatedPrincipalAndIgnoresClientHeader() {
        ServiceJwtProperties properties = properties();
        var interceptor = new BrokerServiceFeignConfiguration(new ServiceJwtService(properties))
                .brokerServiceAuthenticationInterceptor();
        UUID owner = UUID.fromString("22222222-2222-2222-2222-222222222222");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AgentPrincipal(UUID.randomUUID(), owner, UUID.randomUUID(), 1, "token-id"), null));
        RequestTemplate template = new RequestTemplate();
        template.header("X-Delegated-Actor", actor.toString());

        interceptor.apply(template);

        String token = template.headers().get("X-Service-Authorization").iterator().next().substring(7);
        var claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(properties.getSecret())))
                .build().parseSignedClaims(token).getPayload();
        assertThat(claims.get("actor_id", String.class)).isEqualTo(owner.toString());
    }

    @Test
    void aScheduledTaskActsForTheOwnerNamedByTradingCore() {
        assertThat(actorSentWith(null, actor)).isEqualTo(actor.toString());
    }

    @Test
    void aSignedInUserOrAgentIsNeverReplacedByTheNamedOwner() {
        UUID caller = UUID.fromString("22222222-2222-2222-2222-222222222222");

        assertThat(actorSentWith(UserDto.builder().userId(caller).role(Role.ROLE_USER).build(), actor))
                .isEqualTo(caller.toString());
        assertThat(actorSentWith(new AgentPrincipal(UUID.randomUUID(), caller, UUID.randomUUID(), 1, "token-id"),
                actor)).isEqualTo(caller.toString());
    }

    private String actorSentWith(Object principal, UUID namedOwner) {
        ServiceJwtProperties properties = properties();
        SecurityContextHolder.clearContext();
        if (principal != null) SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null));
        RequestTemplate template = new RequestTemplate();
        template.header("X-Internal-Delegated-Actor", namedOwner.toString());

        new BrokerServiceFeignConfiguration(new ServiceJwtService(properties))
                .brokerServiceAuthenticationInterceptor().apply(template);

        String token = template.headers().get("X-Service-Authorization").iterator().next().substring(7);
        return Jwts.parser().verifyWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(properties.getSecret())))
                .build().parseSignedClaims(token).getPayload().get("actor_id", String.class);
    }

    @Test
    void globalFeignConfigurationDoesNotForwardIncomingUserBearer() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer user-token");
        request.addHeader("X-Correlation-ID", "correlation");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        var interceptor = new FeignAuthorizationConfiguration().authenticatedRequestInterceptor();
        RequestTemplate template = new RequestTemplate();

        interceptor.apply(template);

        assertThat(template.headers()).doesNotContainKey("Authorization");
        assertThat(template.headers().get("X-Correlation-ID")).containsExactly("correlation");
    }

    @Test
    void marketIntelligenceUsesItsReceiverSpecificSigningKey() {
        ServiceJwtProperties properties = properties();
        properties.setAudienceSecrets(java.util.Map.of("market-intelligence",
                Base64.getEncoder().encodeToString(new byte[32])));
        var interceptor = new MarketIntelligenceFeignConfiguration(new ServiceJwtService(properties))
                .marketIntelligenceAuthenticationInterceptor();
        RequestTemplate template = new RequestTemplate();

        interceptor.apply(template);

        String token = template.headers().get("X-Service-Authorization").iterator().next().substring(7);
        var claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(
                        properties.getAudienceSecrets().get("market-intelligence"))))
                .build().parseSignedClaims(token).getPayload();
        assertThat(claims.getAudience()).containsExactly("market-intelligence");
    }

    @Test
    void marketIntelligenceDelegatesValidatedAgentOwner() {
        ServiceJwtProperties properties = properties();
        properties.setAudienceSecrets(java.util.Map.of("market-intelligence",
                Base64.getEncoder().encodeToString(new byte[32])));
        UUID owner = UUID.fromString("33333333-3333-3333-3333-333333333333");
        var interceptor = new MarketIntelligenceFeignConfiguration(new ServiceJwtService(properties))
                .marketIntelligenceAuthenticationInterceptor();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AgentPrincipal(UUID.randomUUID(), owner, UUID.randomUUID(), 1, "token-id"), null));
        RequestTemplate template = new RequestTemplate();

        interceptor.apply(template);

        String token = template.headers().get("X-Service-Authorization").iterator().next().substring(7);
        var claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(
                        properties.getAudienceSecrets().get("market-intelligence"))))
                .build().parseSignedClaims(token).getPayload();
        assertThat(claims.get("actor_id", String.class)).isEqualTo(owner.toString());
        assertThat(claims.get("delegated_agent_id", String.class)).isNotBlank();
    }

    private ServiceJwtProperties properties() {
        ServiceJwtProperties properties = new ServiceJwtProperties();
        properties.setEnabled(true);
        properties.setName("trading-core");
        properties.setSecret(Base64.getEncoder().encodeToString(new byte[32]));
        properties.setExpirationSeconds(60);
        return properties;
    }
}
