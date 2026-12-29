package com.hope.trading.market_intelligence.application.calendar;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.adapter.news.NewsClient;
import com.hope.trading.market_intelligence.adapter.news.NewsClient.CalendarAnnouncementResponse;
import com.hope.trading.market_intelligence.application.calendar.EconomicCalendar.*;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Selects the announcements that concern some markets (Story 0278). It creates and stores nothing. */
@Service
public class EconomicCalendarService {
    private static final Logger log = LoggerFactory.getLogger(EconomicCalendarService.class);
    static final int MAX_MARKETS = 10;
    static final int MAX_DAYS = 7;
    private static final Duration BEFORE = Duration.ofHours(24);
    private static final String LOW = "LOW";
    private static final String HIGH = "HIGH";
    /** The codes that start with X are metals, funds or tests, apart from a few regional currencies. */
    private static final Set<String> CURRENCIES = Currency.getAvailableCurrencies().stream()
            .map(Currency::getCurrencyCode)
            .filter(code -> !code.startsWith("X") || Set.of("XAF", "XCD", "XOF", "XPF").contains(code))
            .collect(Collectors.toUnmodifiableSet());

    private final NewsClient news;
    private final MarketDataClient marketData;
    private final Clock clock;

    public EconomicCalendarService(NewsClient news, MarketDataClient marketData, Clock clock) {
        this.news = news;
        this.marketData = marketData;
        this.clock = clock;
    }

    public EconomicCalendar read(List<UUID> requested, int days, boolean includeLow) {
        List<UUID> marketIds = requested.stream().distinct().toList();
        if (marketIds.isEmpty() || marketIds.size() > MAX_MARKETS) {
            throw new IllegalArgumentException("Between 1 and " + MAX_MARKETS + " markets are required");
        }
        if (days < 1 || days > MAX_DAYS) {
            throw new IllegalArgumentException("Between 1 and " + MAX_DAYS + " days are required");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant from = now.minus(BEFORE);
        Instant to = now.plus(Duration.ofDays(days));
        Map<UUID, MarketResponse> found = available("markets", () -> marketData.findMarketsByIds(marketIds)).stream()
                .collect(Collectors.toMap(MarketResponse::marketId, market -> market, (first, second) -> first));
        NewsClient.CalendarResponse calendar = available("calendar", () -> news.findCalendar(from, to));

        Set<String> covered = calendar.sources().stream().flatMap(source -> source.coveredCurrencies().stream())
                .collect(Collectors.toSet());
        Map<UUID, List<String>> currencies = new LinkedHashMap<>();
        marketIds.stream().filter(found::containsKey).forEach(id -> currencies.put(id, currencies(found.get(id))));

        List<Announcement> concerned = new ArrayList<>();
        List<Announcement> withoutCurrency = new ArrayList<>();
        for (CalendarAnnouncementResponse value : calendar.announcements()) {
            if (value.currencies().isEmpty()) {
                withoutCurrency.add(announcement(value, List.of(), now));
                continue;
            }
            List<String> symbols = currencies.entrySet().stream()
                    .filter(entry -> !Collections.disjoint(entry.getValue(), value.currencies()))
                    .map(entry -> found.get(entry.getKey()).symbol()).distinct().toList();
            if (!symbols.isEmpty()) {
                concerned.add(announcement(value, symbols, now));
            }
        }
        List<Announcement> listed = concerned.stream()
                .filter(value -> includeLow || !LOW.equals(value.importance())).toList();
        return new EconomicCalendar(now, from, to,
                calendar.sources().stream().map(source -> new Source(source.name(), source.status(), source.readAt(),
                        source.readUntil(), source.countries(), source.coveredCurrencies(), source.attribution()))
                        .toList(),
                currencies.entrySet().stream().map(entry -> new Market(entry.getKey(),
                        found.get(entry.getKey()).symbol(), entry.getValue(),
                        entry.getValue().stream().filter(currency -> !covered.contains(currency)).toList(),
                        next(concerned, entry.getValue(), now))).toList(),
                listed, concerned.size() - listed.size(), List.copyOf(withoutCurrency),
                marketIds.stream().filter(id -> !found.containsKey(id)).toList());
    }

    /** Without this answer nothing can be said, and an empty calendar would be misleading. */
    private static <T> T available(String part, Supplier<T> request) {
        try {
            T value = request.get();
            if (value != null) {
                return value;
            }
            log.warn("Economic calendar read got an empty answer part={}", part);
        } catch (RuntimeException exception) {
            log.warn("Economic calendar read failed part={} errorType={} message={}",
                    part, exception.getClass().getSimpleName(), exception.getMessage());
        }
        throw new MarketReadingException(
                "ECONOMIC_CALENDAR_UNAVAILABLE", "The economic calendar cannot be read", 503);
    }

    private static List<String> currencies(MarketResponse market) {
        return Stream.of(market.baseAsset(), market.quoteAsset()).filter(Objects::nonNull)
                .map(value -> value.trim().toUpperCase(Locale.ROOT)).filter(CURRENCIES::contains).distinct().toList();
    }

    /** The announcements are already sorted by time. */
    private static NextAnnouncement next(List<Announcement> announcements, List<String> currencies, Instant now) {
        return announcements.stream()
                .filter(value -> HIGH.equals(value.importance()))
                .filter(value -> !Collections.disjoint(value.currencies(), currencies))
                .filter(value -> value.scheduledAt() != null ? !value.scheduledAt().isBefore(now)
                        : !value.day().isBefore(now.atOffset(ZoneOffset.UTC).toLocalDate()))
                .findFirst()
                .map(value -> new NextAnnouncement(
                        value.title(), value.day(), value.scheduledAt(), value.minutesFromNow()))
                .orElse(null);
    }

    private static Announcement announcement(CalendarAnnouncementResponse value, List<String> markets, Instant now) {
        return new Announcement(value.title(), value.agency(), value.country(), value.period(), value.day(),
                value.scheduledAt(),
                value.scheduledAt() == null ? null : Duration.between(now, value.scheduledAt()).toMinutes(),
                value.importance(), value.currencies(), markets, value.previousValue(), value.forecastValue(),
                value.actualValue(), value.unit(), value.source());
    }
}
