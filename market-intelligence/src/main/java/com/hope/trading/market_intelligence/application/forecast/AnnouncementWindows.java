package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.application.calendar.EconomicCalendar;
import com.hope.trading.market_intelligence.application.calendar.EconomicCalendarService;
import com.hope.trading.market_intelligence.application.forecast.AnnouncementCheck.Category;
import com.hope.trading.market_intelligence.application.forecast.AnnouncementCheck.Item;
import com.hope.trading.market_intelligence.application.forecast.AnnouncementCheck.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Reads the calendar for the four hours of a forecast (Story 0319). It never makes the forecast fail. */
@Service
public class AnnouncementWindows {
    private static final Logger log = LoggerFactory.getLogger(AnnouncementWindows.class);
    private static final Set<String> MEASURED_MARKETS = Set.of("EUR/USD", "GBP/USD");
    private static final String HIGH = "HIGH";

    private record Name(String currency, String title) { }

    /**
     * The names of the live sources: XOOMAR for the United States, biquote for the euro area and the United Kingdom.
     * A source that renames one still shows it among the other announcements of high importance.
     */
    private static final Map<Name, Category> CATEGORIES = Map.of(
            new Name("USD", "CPI (Consumer Price Index)"), Category.US_CPI,
            new Name("USD", "Nonfarm Payrolls (Employment Situation)"), Category.US_JOBS,
            new Name("USD", "FOMC Rate Decision"), Category.FED,
            new Name("EUR", "ECB Interest Rate Decision"), Category.ECB,
            new Name("GBP", "BoE Interest Rate Decision"), Category.BOE,
            new Name("GBP", "Inflation Rate YoY"), Category.UK_CPI);

    private final EconomicCalendarService calendar;

    public AnnouncementWindows(EconomicCalendarService calendar) {
        this.calendar = calendar;
    }

    /** From {@code start} included to {@code end} excluded. */
    public AnnouncementCheck check(UUID marketId, Instant start, Instant end) {
        try {
            return check(calendar.read(List.of(marketId), 1, true), start, end);
        } catch (RuntimeException exception) {
            log.warn("Forecast announcements unavailable market={} errorType={}",
                    marketId, exception.getClass().getSimpleName());
            return AnnouncementCheck.UNREADABLE;
        }
    }

    private static AnnouncementCheck check(EconomicCalendar read, Instant start, Instant end) {
        if (read.markets().isEmpty()) return AnnouncementCheck.UNREADABLE;
        EconomicCalendar.Market market = read.markets().getFirst();
        List<Item> found = new ArrayList<>();
        List<Item> others = new ArrayList<>();
        for (EconomicCalendar.Announcement value : read.announcements()) {
            if (!inside(value, start, end)) continue;
            Category category = category(value, market.currencies());
            if (category != null) {
                found.add(item(category, value));
            } else if (HIGH.equals(value.importance())) {
                others.add(item(null, value));
            }
        }
        read.withoutKnownCurrency().stream()
                .filter(value -> HIGH.equals(value.importance()) && inside(value, start, end))
                .forEach(value -> others.add(item(null, value)));
        // A currency is covered only if one of its sources was read up to the end of the window.
        List<String> uncovered = market.currencies().stream()
                .filter(currency -> read.sources().stream().noneMatch(source ->
                        source.coveredCurrencies().contains(currency) && source.readUntil() != null
                                && !source.readUntil().isBefore(end)))
                .toList();
        Status status = !found.isEmpty() ? Status.ANNOUNCEMENT
                : uncovered.isEmpty() && !market.currencies().isEmpty() ? Status.NONE_KNOWN : Status.UNKNOWN;
        return new AnnouncementCheck(status, found, others, uncovered,
                status == Status.ANNOUNCEMENT && MEASURED_MARKETS.contains(market.symbol())
                        ? AnnouncementCheck.PAST : null);
    }

    private static Category category(EconomicCalendar.Announcement value, List<String> currencies) {
        return value.currencies().stream().filter(currencies::contains)
                .map(currency -> CATEGORIES.get(new Name(currency, value.title())))
                .filter(found -> found != null).findFirst().orElse(null);
    }

    /** With the day only, any day that the window touches counts. */
    private static boolean inside(EconomicCalendar.Announcement value, Instant start, Instant end) {
        if (value.scheduledAt() != null) {
            return !value.scheduledAt().isBefore(start) && value.scheduledAt().isBefore(end);
        }
        return !value.day().isBefore(day(start)) && !value.day().isAfter(day(end.minusSeconds(1)));
    }

    private static LocalDate day(Instant value) {
        return value.atOffset(ZoneOffset.UTC).toLocalDate();
    }

    private static Item item(Category category, EconomicCalendar.Announcement value) {
        return new Item(category, value.title(), value.scheduledAt(), value.currencies());
    }
}
