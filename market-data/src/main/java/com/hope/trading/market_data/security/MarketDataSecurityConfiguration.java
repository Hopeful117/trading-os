package com.hope.trading.market_data.security;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpMethod;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(ServiceJwtProperties.class)
public class MarketDataSecurityConfiguration {
    private static final String ROLE_SERVICE = "ROLE_SERVICE";

    @Bean
    ServiceJwtAuthenticationFilter serviceJwtAuthenticationFilter(
            ServiceJwtService serviceJwt, ServiceJwtProperties properties) {
        return new ServiceJwtAuthenticationFilter(serviceJwt, properties);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                             ServiceJwtAuthenticationFilter serviceJwtFilter)
            throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/internal/**").hasAuthority(ROLE_SERVICE)
                        .requestMatchers(HttpMethod.GET, "/api/v1/ctrader/authorization/callback").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/ctrader/authorization").hasAuthority(ROLE_SERVICE)
                        .requestMatchers(HttpMethod.GET, "/api/v1/ctrader/authorization/*").hasAuthority(ROLE_SERVICE)
                        .requestMatchers("/api/v1/ctrader/markets").hasAuthority(ROLE_SERVICE)
                        .requestMatchers(HttpMethod.POST, "/api/v1/markets/synchronize").hasAuthority(ROLE_SERVICE)
                        .requestMatchers(HttpMethod.POST, "/api/v1/markets/*/subscriptions").hasAuthority(ROLE_SERVICE)
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/markets/*/subscriptions").hasAuthority(ROLE_SERVICE)
                        .requestMatchers("/ws/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/markets/**").permitAll()
                        .anyRequest().denyAll())
                .addFilterBefore(serviceJwtFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
