package com.hope.trading.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Map;

/**
 * Public routing contract of Trading OS (STORY-0019).
 *
 * <p>Convention: each exposed domain owns its complete public prefix
 * ({@code /api/v1/<domain>/**}) and the Gateway routes by prefix without any
 * path rewrite. Internal {@code /internal/**} endpoints are deliberately NOT
 * routed.</p>
 *
 * <p>{@code gateway.targets.<service>} may override the default
 * {@code lb://<service>} target — used by integration tests to prove real
 * HTTP request → Gateway → downstream routing without service discovery.</p>
 */
@Configuration
@ConfigurationProperties(prefix = "gateway")
public class GatewayRouteConfig {

    private final Map<String, String> targets = new HashMap<>();

    public Map<String, String> getTargets() {
        return targets;
    }

    @Bean
    public RouteLocator customRoutes(RouteLocatorBuilder builder) {
        return marketRoutes(builder,
                (service, defaultUri) -> targets.getOrDefault(service, defaultUri));
    }

    /** Single source of truth for the public route table. */
    static RouteLocator marketRoutes(
            RouteLocatorBuilder builder,
            java.util.function.BiFunction<String, String, String> uriFor) {
        return builder.routes()

                .route("authentication", r -> r
                        .path("/api/v1/users/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("agent-token-exchange", r -> r
                        .path("/api/v1/agents/token")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("agent-operation-requests", r -> r
                        .path("/api/v1/agent/operation-requests", "/api/v1/agent/operation-requests/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("agent-management", r -> r
                        .path("/api/v1/agents", "/api/v1/agents/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("research-scopes", r -> r
                        .path("/api/v1/research-scopes", "/api/v1/research-scopes/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("agent-business-read", r -> r
                         .path("/api/v1/agent/**")
                         .uri(uriFor.apply("trading-core", "lb://trading-core"))
                 )
                .route("trade-plan-approvals", r -> r
                        .path("/api/v1/trade-plan-approvals/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("execution-authorizations", r -> r
                        .path("/api/v1/execution-authorizations/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("challenge-lifecycle", r -> r
                        .path("/api/v1/challenges/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("challenge-account", r -> r
                        .path("/api/v1/accounts/*/challenge/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("accounts", r -> r
                        .path("/api/v1/accounts/**", "/api/v2/accounts/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                 )
                .route("trades", r -> r
                        .path("/api/v1/trades/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("broker-credential-commands", r -> r
                        .path(
                                 "/api/v1/broker-accounts/*/credentials",
                                 "/api/v1/broker-accounts/*/validate",
                                 "/api/v1/broker-accounts/*/connection-status"
                         )
                         .uri(uriFor.apply("broker-service", "lb://broker-service"))
                )
                .route("broker-account-provisioning", r -> r
                        .path("/api/v1/broker-accounts/*/provision-account")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                 )
                 .route("ctrader-authorization", r -> r
                        .path(
                                "/api/v1/broker-accounts/ctrader/authorization/callback",
                                "/api/v1/broker-accounts/*/ctrader/authorization",
                                "/api/v1/broker-accounts/*/ctrader/authorization/**"
                        )
                          .uri(uriFor.apply("broker-service", "lb://broker-service"))
                  )
                 .route("ctrader-read-only-validation", r -> r
                         .path("/api/v1/broker-accounts/*/ctrader/validation")
                         .uri(uriFor.apply("broker-service", "lb://broker-service"))
                 )
                 .route("ctrader-market-data-authorization", r -> r
                        .path(
                                "/api/v1/ctrader/authorization",
                                "/api/v1/ctrader/authorization/**",
                                "/api/v1/ctrader/markets"
                        )
                        .uri(uriFor.apply("market-data", "lb://market-data"))
                )
                .route("broker-accounts", r -> r
                        .path("/api/v1/broker-accounts/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                 )
                .route("risk-profile-catalog", r -> r
                        .path("/api/v1/risk-profiles/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("trade-planning-profiles", r -> r
                        .path("/api/v1/trade-planning-profiles/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("trade-plan-risk-evaluations", r -> r
                        // Covers public TradePlan orchestration and creation
                        // (/api/v1/trade-plans/analyses/**) owned by Trading Core.
                        .path("/api/v1/trade-plans/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )
                .route("opportunities", r -> r
                        // Market Intelligence trader-facing opportunity API.
                        // Deliberately a dedicated prefix so it can never be
                        // captured by the intelligence route again (STORY-0019).
                        .path("/api/v1/opportunities/**")
                        .uri(uriFor.apply("market-intelligence", "lb://market-intelligence"))
                )
                .route("passive-awareness", r -> r
                        .path("/api/v1/passive-awareness/**")
                        .uri(uriFor.apply("market-intelligence", "lb://market-intelligence"))
                )
                .route("markets", r -> r
                        .path("/api/v1/markets/**")
                                .uri(uriFor.apply("market-data", "lb://market-data"))
                )
                .route("markets-data-websocket", r -> r
                        .path("/ws/market-data")
                        // The token is checked here. Behind the Gateway, the address can be logged.
                        .filters(f -> f.removeRequestParameter("access_token"))
                        .uri(uriFor.apply("market-data-ws", "lb:ws://market-data"))
                )
                .route("news", r -> r
                        .path("/api/v1/news/**")
                        .uri(uriFor.apply("news-service", "lb://news-service"))
                )
                .route("market-intelligence", r -> r
                        .path("/api/v1/intelligence/**")
                        .uri(uriFor.apply("market-intelligence", "lb://market-intelligence"))
                )
                .route("executions", r -> r
                        .path("/api/v1/executions/**")
                        .uri(uriFor.apply("trading-core", "lb://trading-core"))
                )

                .build();
    }
}
