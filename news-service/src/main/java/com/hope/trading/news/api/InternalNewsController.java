package com.hope.trading.news.api;

import com.hope.trading.news.application.CalendarBook;
import com.hope.trading.news.application.NewsCatalogService;
import com.hope.trading.news.domain.EconomicEvent;
import com.hope.trading.news.domain.FinancialNewsItem;
import com.hope.trading.news.domain.NewsAvailability;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/internal/v1/news")
public class InternalNewsController {
    private final NewsCatalogService catalog;
    private final CalendarBook calendar;

    public InternalNewsController(NewsCatalogService catalog, CalendarBook calendar) {
        this.catalog = catalog;
        this.calendar = calendar;
    }

    /** The announcements of the last read of each source, with the state of each source (Story 0278). */
    @GetMapping("/calendar")
    public ResponseEntity<CalendarBook.CalendarSnapshot> calendar(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return ResponseEntity.ok(calendar.between(from, to, Instant.now()));
    }

    @GetMapping("/context/{marketId}")
    public ResponseEntity<NewsContextResponse> context(
            @PathVariable UUID marketId,
            @RequestParam(required = false) Set<String> currencies) {
        NewsCatalogService.NewsContextSnapshot context =
                catalog.context(marketId, currencies, Instant.now());
        return ResponseEntity.ok(new NewsContextResponse(
                context.status(),
                context.events(),
                context.news(),
                context.sourceOccurredAt(),
                context.fetchedAt(),
                context.message(),
                context.uncoveredCurrencies()));
    }

    public record NewsContextResponse(
            NewsAvailability status,
            List<EconomicEvent> events,
            List<FinancialNewsItem> news,
            Instant sourceOccurredAt,
            Instant fetchedAt,
            String message,
            List<String> uncoveredCurrencies
    ) {
    }
}
