package com.hope.trading.gateway.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Date; // NOSONAR: JJWT exposes only java.util.Date for these claims.
import java.util.UUID;

@SuppressWarnings("java:S2143") // JJWT exposes only java.util.Date for these claims.
@Component
public final class MarketDataServiceAuthorizationFilter implements GlobalFilter, Ordered {
    private static final String SERVICE_AUTHORIZATION = "X-Service-Authorization";
    private static final String SERVICE_NAME = "trading-core";
    private static final String AUDIENCE = "market-data";
    /** The markets of the cTrader account, for the trader only: an agent cannot see or add one (ADR-118). */
    private static final String CTRADER_MARKETS = "/api/v1/ctrader/markets";

    private final String signingSecret;
    private final String marketDataPath;

    public MarketDataServiceAuthorizationFilter(
            @Value("${security.market-data-service.secret:}") String secret,
            @Value("${security.market-data-service.subscription-path:/api/v1/markets/}") String subscriptionPath) {
        this.signingSecret = secret;
        this.marketDataPath = subscriptionPath;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (CTRADER_MARKETS.equals(exchange.getRequest().getPath().value())
                && exchange.getAttribute(AgentAuthenticationFilter.AGENT_AUTHENTICATED) != null) {
            exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
            return exchange.getResponse().setComplete();
        }
        if (!requiresServiceDelegation(exchange)) {
            return chain.filter(exchange);
        }

        return chain.filter(exchange.mutate().request(request -> request.headers(headers -> {
            headers.remove(SERVICE_AUTHORIZATION);
            headers.set(SERVICE_AUTHORIZATION, "Bearer " + issueToken());
        })).build());
    }

    private boolean requiresServiceDelegation(ServerWebExchange exchange) {
        String path = exchange.getRequest().getPath().value();
        boolean subscription = path.matches(marketDataPath + "[^/]+/subscriptions");
        boolean cTraderAuthorizationStart = "/api/v1/ctrader/authorization".equals(path)
                && HttpMethod.GET.equals(exchange.getRequest().getMethod());
        boolean cTraderAuthorizationStatus = path.matches("/api/v1/ctrader/authorization/[0-9a-fA-F-]{36}")
                && HttpMethod.GET.equals(exchange.getRequest().getMethod());
        return subscription && (HttpMethod.POST.equals(exchange.getRequest().getMethod())
                || HttpMethod.DELETE.equals(exchange.getRequest().getMethod()))
                || cTraderAuthorizationStart || cTraderAuthorizationStatus || CTRADER_MARKETS.equals(path);
    }

    private String issueToken() {
        if (signingSecret.isBlank()) {
            throw new IllegalStateException("Market Data service JWT secret is not configured");
        }
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(SERVICE_NAME)
                .subject(SERVICE_NAME)
                .audience().add(AUDIENCE).and()
                .claim("type", "service")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .id(UUID.randomUUID().toString())
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(signingSecret)))
                .compact();
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
