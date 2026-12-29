package com.hope.trading.market_intelligence.adapter.news;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@FeignClient(name = "news-service", configuration = NewsFeignConfiguration.class)
public interface NewsClient {
    @GetMapping("/internal/v1/news/context/{marketId}")
    NewsContextResponse findContext(@PathVariable UUID marketId,
                                    @RequestParam("currencies") List<String> currencies);

    /** The last read of each calendar source, sorted by time (Story 0278). */
    @GetMapping("/internal/v1/news/calendar")
    CalendarResponse findCalendar(@RequestParam("from") Instant from,
                                  @RequestParam("to") Instant to);

    record CalendarResponse(List<CalendarSourceResponse> sources, List<CalendarAnnouncementResponse> announcements) { }

    record CalendarSourceResponse(String name, String status, Instant readAt, Instant readUntil,
                                  List<String> countries, List<String> coveredCurrencies, String attribution) { }

    record CalendarAnnouncementResponse(String source, String title, String agency, String country, String period,
                                        LocalDate day, Instant scheduledAt, String importance,
                                        List<String> currencies, String previousValue, String forecastValue,
                                        String actualValue, String unit) { }

    record NewsContextResponse(String status, List<NewsEventResponse> events,
                               List<NewsItemResponse> news, Instant sourceOccurredAt,
                               Instant fetchedAt, String message,
                               List<String> uncoveredCurrencies) {
        public NewsContextResponse(String status, List<NewsEventResponse> events,
                                   List<NewsItemResponse> news, Instant sourceOccurredAt,
                                   Instant fetchedAt, String message) {
            this(status, events, news, sourceOccurredAt, fetchedAt, message, List.of());
        }
    }

    record NewsEventResponse(UUID id, String sourceName, String source, String sourceEventId,
                              String title, String category, Instant scheduledAt, Instant actualAt,
                              List<String> currencies, String impact, String status,
                              String previousValue, String consensusValue, String actualValue,
                              String unit, Instant sourceUpdatedAt, Instant fetchedAt,
                              String normalizationVersion) {
    }

    record NewsItemResponse(UUID id, String sourceName, String sourceItemId, String title,
                             String summary, String canonicalUrl,
                             Instant publishedAt, String publisher, List<String> categories,
                             List<String> currencies, List<UUID> marketIds, String impact,
                             Instant sourceUpdatedAt, Instant fetchedAt, String normalizationVersion) {
    }
}
