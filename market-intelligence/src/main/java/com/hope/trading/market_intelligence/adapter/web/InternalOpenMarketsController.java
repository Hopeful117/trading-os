package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.calendar.EconomicCalendar;
import com.hope.trading.market_intelligence.application.calendar.EconomicCalendarService;
import com.hope.trading.market_intelligence.application.reading.MarketComparisonService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** For Trading Core only. It receives markets, never an account or a position (Story 0283). */
@RestController
@RequestMapping("/internal/v1")
public class InternalOpenMarketsController {
    private final MarketComparisonService markets;
    private final EconomicCalendarService calendar;

    public InternalOpenMarketsController(MarketComparisonService markets, EconomicCalendarService calendar) {
        this.markets = markets;
        this.calendar = calendar;
    }

    @GetMapping("/market-readings")
    public ResponseEntity<MarketComparisonService.Readings> readings(@RequestParam List<UUID> marketIds) {
        return ResponseEntity.ok(markets.readAll(marketIds));
    }

    /** The coming day, without the announcements of low importance. */
    @GetMapping("/economic-calendar")
    public ResponseEntity<EconomicCalendar> calendar(@RequestParam List<UUID> marketIds) {
        return ResponseEntity.ok(calendar.read(marketIds, 1, false));
    }
}
