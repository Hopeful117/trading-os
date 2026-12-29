package com.hope.trading.market_intelligence.adapter.config;

import feign.RequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Applies to every Feign client. It must not forward the token of the caller: a service that receives
 * our service credential would also check that token, and refuse the call when it belongs to an agent.
 */
@Configuration
public class FeignAuthorizationConfiguration {
    @Bean
    RequestInterceptor authenticatedRequestInterceptor() {
        return template -> {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                String correlationId = attributes.getRequest().getHeader("X-Correlation-ID");
                if (correlationId != null && !correlationId.isBlank()) {
                    template.header("X-Correlation-ID", correlationId);
                }
            }
        };
    }
}
