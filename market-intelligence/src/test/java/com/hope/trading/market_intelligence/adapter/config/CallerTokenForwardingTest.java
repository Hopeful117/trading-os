package com.hope.trading.market_intelligence.adapter.config;

import com.hope.trading.market_intelligence.adapter.broker.HistoricalFeeScheduleClient;
import com.hope.trading.market_intelligence.adapter.news.NewsClient;
import com.hope.trading.market_intelligence.adapter.tradingcore.TradingCoreAccountClient;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.cloud.openfeign.FeignAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/** What really leaves for the other services while a request of Claude is being answered. */
class CallerTokenForwardingTest {
    private static final String AGENT_TOKEN = "Bearer agent-token";

    private final AtomicReference<Headers> received = new AtomicReference<>();
    private HttpServer server;

    @BeforeEach
    void anAgentIsCalling() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            received.set(exchange.getRequestHeaders());
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", AGENT_TOKEN);
        request.addHeader("X-Correlation-ID", "correlation");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clean() {
        RequestContextHolder.resetRequestAttributes();
        server.stop(0);
    }

    @Test
    void theCalendarIsReadWithTheServiceCredentialOnly() {
        call(NewsClient.class, client -> client.findCalendar(Instant.EPOCH, Instant.EPOCH));

        assertServiceCredentialOnly();
    }

    @Test
    void theHistoricalFeesAreReadWithTheServiceCredentialOnly() {
        call(HistoricalFeeScheduleClient.class, client -> client.findEligible(
                UUID.randomUUID(), "CTRADER", "CFD", "EURUSD", Instant.EPOCH, Instant.EPOCH));

        assertServiceCredentialOnly();
    }

    @Test
    void tradingCoreStillReceivesTheCallerWhoseRightsItChecks() {
        call(TradingCoreAccountClient.class, client -> client.findAgentTradingAccount(UUID.randomUUID()));

        assertThat(received.get().get("Authorization")).containsExactly(AGENT_TOKEN);
        assertThat(received.get().get("X-Correlation-ID")).containsExactly("correlation");
    }

    private void assertServiceCredentialOnly() {
        assertThat(received.get()).doesNotContainKey("Authorization");
        assertThat(received.get().getFirst("X-Service-Authorization")).startsWith("Bearer ey");
        assertThat(received.get().get("X-Correlation-ID")).containsExactly("correlation");
    }

    private <T> void call(Class<T> type, Consumer<T> request) {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(FeignAutoConfiguration.class,
                        HttpMessageConvertersAutoConfiguration.class, JacksonAutoConfiguration.class))
                .withUserConfiguration(Clients.class)
                .withPropertyValues(
                        "spring.cloud.openfeign.client.config.news-service.url=" + url,
                        "spring.cloud.openfeign.client.config.trading-core.url=" + url,
                        "spring.cloud.openfeign.client.config.marketIntelligenceHistoricalFeeScheduleClient.url=" + url,
                        "MARKET_INTELLIGENCE_NEWS_SERVICE_JWT_SECRET=" + secret,
                        "MARKET_INTELLIGENCE_BROKER_SERVICE_JWT_SECRET=" + secret)
                .run(context -> request.accept(context.getBean(type)));
    }

    @Configuration
    @Import(FeignAuthorizationConfiguration.class)
    @EnableFeignClients(clients = {NewsClient.class, HistoricalFeeScheduleClient.class,
            TradingCoreAccountClient.class})
    static class Clients { }
}
