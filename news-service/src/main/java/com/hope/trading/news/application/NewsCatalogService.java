package com.hope.trading.news.application;

import com.hope.trading.news.domain.EconomicEvent;
import com.hope.trading.news.domain.FinancialNewsItem;
import com.hope.trading.news.domain.NewsAvailability;
import com.hope.trading.news.config.NewsProviderProperties;
import com.hope.trading.news.persistence.EconomicEventEntity;
import com.hope.trading.news.persistence.EconomicEventRepository;
import com.hope.trading.news.persistence.FinancialNewsItemEntity;
import com.hope.trading.news.persistence.FinancialNewsItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class NewsCatalogService {
    private static final int CONTEXT_LIMIT = 500;
    private final EconomicEventRepository events;
    private final FinancialNewsItemRepository news;
    private final NewsProviderProperties providerProperties;
    private final ObjectProvider<FinancialNewsSourcePort> source;
    private final ObjectProvider<EconomicCalendarSourcePort> economicCalendarSource;

    public NewsCatalogService(EconomicEventRepository events,
                              FinancialNewsItemRepository news,
                              NewsProviderProperties providerProperties,
                              ObjectProvider<FinancialNewsSourcePort> source,
                              ObjectProvider<EconomicCalendarSourcePort> economicCalendarSource) {
        this.events = events;
        this.news = news;
        this.providerProperties = providerProperties;
        this.source = source;
        this.economicCalendarSource = economicCalendarSource;
    }

    @Transactional(readOnly = true)
    public NewsReadResult<EconomicEvent> findEvents(NewsQuery query) {
        EconomicCalendarSourcePort provider = economicCalendarSource.getIfAvailable();
        if (provider == null) {
            return unavailable();
        }
        NewsAvailability providerStatus = provider.availability();
        if (providerStatus != null && providerStatus != NewsAvailability.AVAILABLE) {
            return unavailable(providerStatus);
        }
        Instant from = query.from() == null ? Instant.now().minusSeconds(86400) : query.from();
        Instant to = query.to() == null ? Instant.now().plusSeconds(172800) : query.to();
        List<EconomicEventEntity> entities = events.findByScheduledAtBetweenOrderByScheduledAtAsc(
                        from, to, query.marketId() == null ? null : query.marketId().toString(),
                        query.currency(), query.impact(), PageRequest.of(0, query.limit())).stream()
                .filter(entity -> entity.matches(query.marketId(), query.currency(), null))
                .toList();
        Map<EconomicEventKey, EconomicEvent> latestByEvent = new LinkedHashMap<>();
        entities.stream()
                .map(EconomicEventEntity::toDomain)
                .forEach(event -> latestByEvent.merge(
                        new EconomicEventKey(event.sourceName(), event.source(), event.title(), event.scheduledAt()),
                        event,
                        NewsCatalogService::newer));
        List<EconomicEvent> domainItems = latestByEvent.values().stream()
                .sorted(Comparator.comparing(EconomicEvent::scheduledAt))
                .toList();
        NewsAvailability status = availability(domainItems);
        return new NewsReadResult<>(status, domainItems, Instant.now(), freshnessMessage(status));
    }

    @Transactional(readOnly = true)
    public NewsReadResult<FinancialNewsItem> findNews(NewsQuery query) {
        FinancialNewsSourcePort provider = isProviderAvailable() ? source.getIfAvailable() : null;
        if (provider == null) {
            return unavailable();
        }
        NewsAvailability providerStatus = provider.availability();
        if (providerStatus != null && providerStatus != NewsAvailability.AVAILABLE) {
            return unavailable(providerStatus, provider.availabilityMessage());
        }
        Instant from = query.from() == null ? Instant.now().minusSeconds(172800) : query.from();
        Instant to = query.to() == null ? Instant.now() : query.to();
        List<FinancialNewsItemEntity> entities = news.findByPublishedAtBetweenOrderByPublishedAtDesc(
                        from, to, query.marketId() == null ? null : query.marketId().toString(),
                        query.currency(), query.impact(), PageRequest.of(0, query.limit())).stream()
                .filter(entity -> entity.matches(query.marketId(), query.currency(), null))
                .toList();
        List<FinancialNewsItem> domainItems = entities.stream().map(FinancialNewsItemEntity::toDomain).toList();
        NewsAvailability status = availability(domainItems);
        return new NewsReadResult<>(status, domainItems, Instant.now(), freshnessMessage(status));
    }

    @Transactional
    public void synchronizeEconomicEvents(EconomicCalendarSourcePort source, Instant from, Instant to) {
        source.economicEvents(from, to).forEach(event -> events.save(EconomicEventEntity.from(event)));
    }

    @Transactional
    public void synchronizeFinancialNews(FinancialNewsSourcePort source, Instant from, Instant to) {
        source.financialNews(from, to).forEach(item -> news.save(FinancialNewsItemEntity.from(item)));
    }

    public NewsContextSnapshot context(UUID marketId, Instant now) {
        if (!isEconomicCalendarAvailable() && !isProviderAvailable()) {
            return new NewsContextSnapshot(NewsAvailability.UNAVAILABLE, List.of(), List.of(), null, now,
                    "No production news provider is configured");
        }
        NewsQuery eventQuery = new NewsQuery(now.minusSeconds(86400), now.plusSeconds(172800),
                marketId, null, null, 100);
        NewsQuery newsQuery = new NewsQuery(now.minusSeconds(172800), now, marketId,
                null, null, 100);
        NewsReadResult<EconomicEvent> eventsResult = findEvents(eventQuery);
        NewsReadResult<FinancialNewsItem> newsResult = findNews(newsQuery);
        NewsAvailability status = contextAvailability(eventsResult.status(), newsResult.status());
        return new NewsContextSnapshot(status, eventsResult.items(),
                newsResult.items(), sourceOccurredAt(eventsResult.items(), newsResult.items()), now,
                freshnessMessage(status));
    }

    /**
     * Context of a market found with its currencies, because the calendar provider
     * identifies currencies and not markets. An empty list of events only means "no
     * known event", and only when the calendar itself was read recently.
     */
    @Transactional(readOnly = true)
    public NewsContextSnapshot context(UUID marketId, Set<String> currencies, Instant now) {
        if (currencies == null || currencies.isEmpty()) {
            return context(marketId, now);
        }
        CalendarState calendar = calendarState(now);
        if (calendar.status() != NewsAvailability.AVAILABLE) {
            return new NewsContextSnapshot(calendar.status(), List.of(), List.of(), null,
                    calendar.readAt() == null ? now : calendar.readAt(), calendar.message());
        }
        NewsReadResult<EconomicEvent> window = findEvents(new NewsQuery(
                now.minusSeconds(86400), now.plusSeconds(172800), null, null, null, CONTEXT_LIMIT));
        if (window.items().stream().anyMatch(event -> event.currencies().isEmpty())) {
            return new NewsContextSnapshot(NewsAvailability.INCOMPLETE, List.of(), List.of(), null,
                    calendar.readAt(), "The economic calendar contains events without a currency");
        }
        List<EconomicEvent> found = window.items().stream()
                .filter(event -> event.currencies().stream().anyMatch(value -> matches(currencies, value)))
                .toList();
        Map<UUID, FinancialNewsItem> foundNews = new LinkedHashMap<>();
        NewsAvailability newsStatus = NewsAvailability.UNAVAILABLE;
        for (String currency : currencies) {
            NewsReadResult<FinancialNewsItem> newsResult = findNews(new NewsQuery(
                    now.minusSeconds(172800), now, null, currency, null, 100));
            newsResult.items().forEach(item -> foundNews.put(item.id(), item));
            newsStatus = newsResult.status();
        }
        List<FinancialNewsItem> items = List.copyOf(foundNews.values());
        NewsAvailability itemsStatus = items.isEmpty() ? newsStatus : availability(items);
        NewsAvailability status = contextAvailability(NewsAvailability.AVAILABLE, itemsStatus);
        List<String> uncovered = currencies.stream()
                .filter(currency -> !matches(calendar.coveredCurrencies(), currency)).sorted().toList();
        return new NewsContextSnapshot(status, found, items, sourceOccurredAt(found, items),
                calendar.readAt(), freshnessMessage(status), uncovered);
    }

    private static boolean matches(Set<String> currencies, String value) {
        return currencies.stream().anyMatch(currency -> currency.equalsIgnoreCase(value));
    }

    private CalendarState calendarState(Instant now) {
        EconomicCalendarSourcePort provider = economicCalendarSource.getIfAvailable();
        if (provider == null) {
            return new CalendarState(NewsAvailability.UNAVAILABLE, null,
                    "No economic calendar provider is configured", Set.of());
        }
        NewsAvailability providerStatus = provider.availability();
        if (providerStatus != null && providerStatus != NewsAvailability.AVAILABLE) {
            return new CalendarState(providerStatus, null, statusMessage(providerStatus), Set.of());
        }
        Instant readAt = events.findLatestFetchedAt();
        if (readAt == null) {
            return new CalendarState(NewsAvailability.INCOMPLETE, null,
                    "The economic calendar has not been read yet", Set.of());
        }
        return readAt.plus(providerProperties.maxAge()).isBefore(now)
                ? new CalendarState(NewsAvailability.STALE, readAt,
                        freshnessMessage(NewsAvailability.STALE), Set.of())
                : new CalendarState(NewsAvailability.AVAILABLE, readAt, null, provider.coveredCurrencies());
    }

    private boolean isProviderAvailable() {
        return providerProperties.enabled() && source.getIfAvailable() != null;
    }

    private boolean isEconomicCalendarAvailable() {
        return economicCalendarSource.getIfAvailable() != null;
    }

    private NewsAvailability contextAvailability(NewsAvailability eventsStatus,
                                                  NewsAvailability newsStatus) {
        if (eventsStatus == NewsAvailability.INCOMPLETE || newsStatus == NewsAvailability.INCOMPLETE) {
            return NewsAvailability.INCOMPLETE;
        }
        if (eventsStatus == NewsAvailability.UNSUPPORTED && newsStatus == NewsAvailability.UNSUPPORTED) {
            return NewsAvailability.UNSUPPORTED;
        }
        if (eventsStatus == NewsAvailability.UNSUPPORTED || newsStatus == NewsAvailability.UNSUPPORTED) {
            return NewsAvailability.INCOMPLETE;
        }
        if (eventsStatus == NewsAvailability.STALE || newsStatus == NewsAvailability.STALE) {
            return NewsAvailability.STALE;
        }
        if (eventsStatus == NewsAvailability.AVAILABLE || newsStatus == NewsAvailability.AVAILABLE) {
            return NewsAvailability.AVAILABLE;
        }
        return NewsAvailability.UNAVAILABLE;
    }

    private <T> NewsReadResult<T> unavailable() {
        return unavailable(NewsAvailability.UNAVAILABLE);
    }

    private <T> NewsReadResult<T> unavailable(NewsAvailability status) {
        return unavailable(status, null);
    }

    private <T> NewsReadResult<T> unavailable(NewsAvailability status, String providerMessage) {
        return new NewsReadResult<>(status, List.of(), Instant.now(),
                providerMessage == null ? statusMessage(status) : providerMessage);
    }

    private String statusMessage(NewsAvailability status) {
        return switch (status) {
            case UNSUPPORTED -> "The configured news provider is unsupported";
            case INCOMPLETE -> "The configured news provider returned incomplete data";
            case UNAVAILABLE -> "No production news provider is configured";
            case STALE -> "News data exceeds the configured freshness policy";
            case AVAILABLE -> null;
        };
    }

    private NewsAvailability availability(List<?> items) {
        Instant now = Instant.now();
        boolean stale = items.stream()
                .map(item -> item instanceof EconomicEvent event ? event.fetchedAt()
                        : ((FinancialNewsItem) item).fetchedAt())
                .filter(java.util.Objects::nonNull)
                .anyMatch(fetchedAt -> fetchedAt.plus(providerProperties.maxAge()).isBefore(now));
        return stale ? NewsAvailability.STALE : NewsAvailability.AVAILABLE;
    }

    private String freshnessMessage(NewsAvailability status) {
        return status == NewsAvailability.STALE
                ? "News data exceeds the configured freshness policy" : null;
    }

    private static EconomicEvent newer(EconomicEvent first, EconomicEvent second) {
        Instant firstFetchedAt = first.fetchedAt() == null ? Instant.MIN : first.fetchedAt();
        Instant secondFetchedAt = second.fetchedAt() == null ? Instant.MIN : second.fetchedAt();
        return firstFetchedAt.compareTo(secondFetchedAt) >= 0 ? first : second;
    }

    private Instant sourceOccurredAt(List<EconomicEvent> events, List<FinancialNewsItem> news) {
        return java.util.stream.Stream.concat(
                        events.stream().map(event -> event.sourceUpdatedAt() == null
                                ? event.scheduledAt() : event.sourceUpdatedAt()),
                        news.stream().map(item -> item.sourceUpdatedAt() == null
                                ? item.publishedAt() : item.sourceUpdatedAt()))
                .filter(java.util.Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    public record NewsContextSnapshot(NewsAvailability status,
                                      List<EconomicEvent> events,
                                      List<FinancialNewsItem> news,
                                      Instant sourceOccurredAt,
                                      Instant fetchedAt,
                                      String message,
                                      List<String> uncoveredCurrencies) {
        public NewsContextSnapshot(NewsAvailability status, List<EconomicEvent> events,
                                   List<FinancialNewsItem> news, Instant sourceOccurredAt,
                                   Instant fetchedAt, String message) {
            this(status, events, news, sourceOccurredAt, fetchedAt, message, List.of());
        }
    }

    private record CalendarState(NewsAvailability status, Instant readAt, String message,
                                 Set<String> coveredCurrencies) {
    }

    private record EconomicEventKey(String sourceName, String source, String title, Instant scheduledAt) {
    }
}
