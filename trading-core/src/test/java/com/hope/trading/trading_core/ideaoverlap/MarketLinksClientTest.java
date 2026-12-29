package com.hope.trading.trading_core.ideaoverlap;

import com.fasterxml.jackson.databind.ObjectMapper;
import feign.Feign;
import feign.Response;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.support.SpringMvcContract;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** The request and the answer, as Market Intelligence writes them in InternalMarketLinksController. */
class MarketLinksClientTest {
    @Test
    void sendsOnlyMarketsAndReadsTheLinks() {
        UUID idea = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        AtomicReference<String> url = new AtomicReference<>();
        ObjectMapper json = new ObjectMapper();
        MarketLinksClient client = Feign.builder().contract(new SpringMvcContract())
                .decoder((response, type) -> json.readValue(response.body().asInputStream(), json.constructType(type)))
                .client((request, options) -> {
                    url.set(request.url());
                    return Response.builder().request(request).status(200).body("""
                            {"marketId":"%s","linkedFrom":0.7,"links":[
                             {"marketId":"%s","value":-0.85,"days":60,"linked":true,"reason":null,"problemMarketId":null},
                             {"marketId":"%s","value":null,"days":null,"linked":false,"reason":"OLD_DATA",
                              "problemMarketId":"%s"}]}
                            """.formatted(idea, first, second, second), StandardCharsets.UTF_8).build();
                }).target(MarketLinksClient.class, "http://market-intelligence");

        var links = client.linksTo(idea, List.of(first, second)).links();

        assertThat(url.get()).isEqualTo("http://market-intelligence/internal/v1/market-links/" + idea
                + "?otherMarketIds=" + first + "&otherMarketIds=" + second);
        assertThat(links.getFirst().value()).isEqualByComparingTo("-0.85");
        assertThat(links.getFirst().linked()).isTrue();
        assertThat(links.getLast().reason()).isEqualTo("OLD_DATA");
        assertThat(links.getLast().problemMarketId()).isEqualTo(second);
    }
}
