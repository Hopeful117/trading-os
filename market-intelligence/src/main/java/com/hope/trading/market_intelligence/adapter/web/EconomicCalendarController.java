package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.calendar.EconomicCalendar;
import com.hope.trading.market_intelligence.application.calendar.EconomicCalendarService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Public announcements only, for the trader and for an authenticated agent (Story 0278). */
@RestController
@RequestMapping("/api/v1/intelligence")
public class EconomicCalendarController {
    private final EconomicCalendarService calendar;

    public EconomicCalendarController(EconomicCalendarService calendar) {
        this.calendar = calendar;
    }

    @GetMapping("/economic-calendar")
    public ResponseEntity<EconomicCalendar> read(Authentication authentication, @RequestParam List<UUID> marketIds,
                                                 @RequestParam(defaultValue = "2") int days,
                                                 @RequestParam(defaultValue = "false") boolean includeLow) {
        MarketReadingController.requireActor(authentication);
        return ResponseEntity.ok(calendar.read(marketIds, days, includeLow));
    }
}
