package com.hope.trading.market_intelligence.adapter.news;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.openfeign.FeignAutoConfiguration;
import org.springframework.cloud.openfeign.FeignClientBuilder;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** The two services must write and read the times in the same way. */
class NewsClientCalendarTest {
    @Test
    void sendsIsoTimesAndReadsTheAnswerOfTheNewsService() throws Exception {
        AtomicReference<String> query = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/news/calendar", exchange -> {
            query.set(exchange.getRequestURI().getQuery());
            byte[] body = """
                    {"sources": [{"name": "biquote", "status": "AVAILABLE", "readAt": "2026-12-29T14:00:00Z",
                      "readUntil": "2027-01-06T14:00:00Z", "countries": ["EU"], "coveredCurrencies": ["EUR"],
                      "attribution": "Data: biquote"}],
                     "announcements": [{"source": "biquote", "title": "ECB", "agency": null, "country": "EU",
                      "period": null, "day": "2026-12-30", "scheduledAt": null, "importance": "HIGH",
                      "currencies": ["EUR"], "previousValue": "2.0", "forecastValue": null, "actualValue": null,
                      "unit": "percent"}]}""".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(FeignAutoConfiguration.class,
                    org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration.class,
                    org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration.class)).run(context -> {
                NewsClient client = new FeignClientBuilder(context).forType(NewsClient.class, "calendar-test")
                        .url("http://127.0.0.1:" + server.getAddress().getPort()).build();

                var answer = client.findCalendar(
                        Instant.parse("2026-12-28T14:00:00Z"), Instant.parse("2026-12-31T14:00:00Z"));

                assertThat(query.get()).isEqualTo("from=2026-12-28T14:00:00Z&to=2026-12-31T14:00:00Z");
                assertThat(answer.sources().getFirst().readAt()).isEqualTo("2026-12-29T14:00:00Z");
                assertThat(answer.announcements().getFirst().day()).isEqualTo("2026-12-30");
                assertThat(answer.announcements().getFirst().scheduledAt()).isNull();
            });
        } finally {
            server.stop(0);
        }
    }
}
