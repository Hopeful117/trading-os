package com.hope.trading.trading_core.positionfollowup;

import feign.Feign;
import feign.Response;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.support.SpringMvcContract;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The requests and the answers, as Market Intelligence writes them in InternalOpenMarketsController. */
class OpenMarketsClientTest {
    private final List<String> urls = new ArrayList<>();
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();

    @Test
    void sendsOnlyMarketsAndReadsTheReadings() {
        var answer = client("""
                {"readings":[{"marketId":"%s","provider":"CTRADER","symbol":"EUR/USD","readAt":"2026-12-29T12:00:00Z",
                  "referencePrice":{"price":1.17,"source":"MIDDLE_OF_BID_AND_ASK","bid":1.16,"ask":1.18,
                    "observedAt":"2026-12-29T11:59:58Z","ageSeconds":2},"alignment":"ALIGNED","contradictions":[],
                  "timeframes":[{"interval":"ONE_HOUR","status":"AVAILABLE","candles":300,"direction":"UP",
                    "atr":{"period":14,"value":0.002,"ratioToUsual":1.0,"abnormal":false},
                    "levelsAbove":[{"type":"HIGH","price":1.19,"at":"2026-12-29T08:00:00Z","protectedLevel":true,
                      "distance":0.02,"distanceInAtr":10}],"levelsBelow":[],"fartherLevelsNotShown":0}],
                  "dayAndWeek":{"status":"AVAILABLE","previousDay":{"high":1.2,"low":1.1},"previousWeek":null}}],
                 "notRead":[{"marketId":"%s","reason":"TIME_LIMIT"}]}
                """.formatted(first, second)).readings(List.of(first, second));

        assertThat(urls).containsExactly("http://market-intelligence/internal/v1/market-readings?marketIds=" + first
                + "&marketIds=" + second);
        var reading = answer.readings().getFirst();
        assertThat(reading.referencePrice().bid()).isEqualByComparingTo("1.16");
        assertThat(reading.timeframes().getFirst().levelsAbove().getFirst().protectedLevel()).isTrue();
        assertThat(reading.dayAndWeek().previousDay().high()).isEqualByComparingTo("1.2");
        assertThat(answer.notRead().getFirst().reason()).isEqualTo("TIME_LIMIT");
    }

    @Test
    void readsTheCalendar() {
        var answer = client("""
                {"calculatedAt":"2026-12-29T12:00:00Z","sources":[{"name":"XOOMAR","status":"AVAILABLE",
                  "readAt":"2026-12-29T11:00:00Z","readUntil":"2027-01-05T00:00:00Z","countries":["US"],
                  "coveredCurrencies":["USD"],"attribution":null}],
                 "markets":[{"marketId":"%s","symbol":"EUR/USD","currencies":["EUR","USD"],"uncoveredCurrencies":["EUR"]}],
                 "announcements":[{"title":"CPI","country":"US","day":"2026-12-29","scheduledAt":"2026-12-29T13:30:00Z",
                  "minutesFromNow":90,"importance":"HIGH","currencies":["USD"],"markets":["EUR/USD"]}],
                 "lowImportanceNotListed":2,"withoutKnownCurrency":[],"unknownMarkets":[]}
                """.formatted(first)).calendar(List.of(first));

        assertThat(urls).containsExactly("http://market-intelligence/internal/v1/economic-calendar?marketIds=" + first);
        assertThat(answer.announcements().getFirst().scheduledAt()).isEqualTo(Instant.parse("2026-12-29T13:30:00Z"));
        assertThat(answer.announcements().getFirst().day()).isEqualTo(LocalDate.parse("2026-12-29"));
        assertThat(answer.markets().getFirst().uncoveredCurrencies()).containsExactly("EUR");
    }

    private OpenMarketsClient client(String body) {
        JsonMapper json = JsonMapper.builder().build();
        return Feign.builder().contract(new SpringMvcContract())
                .decoder((response, type) -> json.readValue(response.body().asInputStream(), json.constructType(type)))
                .client((request, options) -> {
                    urls.add(request.url());
                    return Response.builder().request(request).status(200).body(body, StandardCharsets.UTF_8).build();
                }).target(OpenMarketsClient.class, "http://market-intelligence");
    }
}
