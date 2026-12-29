package com.hope.trading.trading_core.positionfollowup;

import com.hope.trading.trading_core.config.MarketIntelligenceFeignConfiguration;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Sends market identifiers only, never the account or the positions. It keeps only the fields used here. */
@FeignClient(name = "market-intelligence", contextId = "openMarketsClient",
        configuration = MarketIntelligenceFeignConfiguration.class)
public interface OpenMarketsClient {
    @GetMapping("/internal/v1/market-readings")
    Readings readings(@RequestParam("marketIds") List<UUID> marketIds);

    @GetMapping("/internal/v1/economic-calendar")
    Calendar calendar(@RequestParam("marketIds") List<UUID> marketIds);

    record Readings(List<Reading> readings, List<NotRead> notRead) { }

    record NotRead(UUID marketId, String reason) { }

    record Reading(UUID marketId, ReferencePrice referencePrice, List<Timeframe> timeframes, DayAndWeek dayAndWeek) { }

    record ReferencePrice(BigDecimal price, String source, BigDecimal bid, BigDecimal ask, Instant observedAt,
                          long ageSeconds) { }

    record Timeframe(String interval, String status, String direction, Atr atr, List<Level> levelsAbove,
                     List<Level> levelsBelow) { }

    record Atr(BigDecimal value) { }

    record Level(String type, BigDecimal price, Instant at, boolean protectedLevel) { }

    record DayAndWeek(String status, Period previousDay, Period previousWeek) { }

    record Period(BigDecimal high, BigDecimal low) { }

    record Calendar(List<Source> sources, List<CalendarMarket> markets, List<Announcement> announcements,
                    List<Announcement> withoutKnownCurrency) { }

    record Source(String name, String status, Instant readAt, Instant readUntil, List<String> coveredCurrencies,
                  String attribution) { }

    record CalendarMarket(String symbol, List<String> uncoveredCurrencies) { }

    record Announcement(String title, String country, LocalDate day, Instant scheduledAt, Long minutesFromNow,
                        String importance, List<String> currencies, List<String> markets, String previousValue,
                        String forecastValue, String actualValue, String unit, String source) { }
}
