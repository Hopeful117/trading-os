package com.hope.trading.broker_service.security;

import jakarta.servlet.DispatcherType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@RequiredArgsConstructor
public class BrokerSecurityConfiguration {
    private final BrokerJwtAuthenticationFilter filter;
    private final ServiceJwtService serviceJwtService;
    private final ServiceJwtProperties serviceJwtProperties;

    @Bean
    SecurityFilterChain brokerSecurityFilterChain(HttpSecurity http) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request,response,exception) -> response.sendError(401)))
                .authorizeHttpRequests(requests -> requests
                        // The original request was already authorized. Without this, an internal error is
                        // re-checked without authentication, reported as 401, and ends the trader's session.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/api/v1/broker-accounts/ctrader/authorization/callback").permitAll()
                        .requestMatchers("/internal/v1/historical-fees/**").hasRole("SERVICE")
                        .anyRequest().authenticated())
                .addFilterBefore(new ServiceJwtAuthenticationFilter(serviceJwtService, serviceJwtProperties),
                        UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(filter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
