package com.hope.trading.market_intelligence.adapter.config;

import feign.RequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Only for a client whose endpoints check the rights of the caller, user or agent.
 * Not a {@code @Configuration}: it would then apply to every client.
 */
public class CallerAuthorizationFeignConfiguration {
    @Bean
    RequestInterceptor callerAuthorizationInterceptor() {
        return template -> {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                String authorization = attributes.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
                if (authorization != null && !authorization.isBlank()) {
                    template.header(HttpHeaders.AUTHORIZATION, authorization);
                }
            }
        };
    }
}
