package com.hope.trading.news.application;

import com.hope.trading.news.config.NewsProviderProperties;
import com.hope.trading.news.domain.EconomicEvent;
import com.hope.trading.news.domain.EconomicEventStatus;
import com.hope.trading.news.domain.ImpactLevel;
import com.hope.trading.news.domain.NewsIdentity;
import com.hope.trading.news.domain.NewsAvailability;
import com.hope.trading.news.persistence.EconomicEventEntity;
import com.hope.trading.news.persistence.EconomicEventRepository;
import com.hope.trading.news.persistence.FinancialNewsItemRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

class NewsCatalogServiceTest {
    @Test
    void reportsUnavailableContextWhenNoProductionProviderIsConfigured() {
        NewsProviderProperties properties = new NewsProviderProperties();
        properties.setEnabled(false);
        NewsCatalogService service = new NewsCatalogService(
                mock(EconomicEventRepository.class), mock(FinancialNewsItemRepository.class), properties,
                mock(org.springframework.beans.factory.ObjectProvider.class),
                mock(org.springframework.beans.factory.ObjectProvider.class));

        NewsCatalogService.NewsContextSnapshot context = service.context(UUID.randomUUID(), Instant.now());

        assertThat(context.status().name()).isEqualTo("UNAVAILABLE");
        assertThat(context.events()).isEmpty();
        assertThat(context.news()).isEmpty();

        NewsReadResult<EconomicEvent> result = service.findEvents(
                new NewsQuery(null, null, null, null, null, 10));
        assertThat(result.message()).contains("No production news provider");
    }

    @Test
    void reportsStaleWhenPersistedFactsExceedTheFreshnessPolicy() {
        EconomicEventRepository events = mock(EconomicEventRepository.class);
        NewsProviderProperties properties = new NewsProviderProperties();
        properties.setEnabled(true);
        properties.setMaxAge(java.time.Duration.ofMinutes(15));
        FinancialNewsSourcePort source = mock(FinancialNewsSourcePort.class);
        ObjectProvider<FinancialNewsSourcePort> sourceProvider = mock(ObjectProvider.class);
        when(sourceProvider.getIfAvailable()).thenReturn(source);
        Instant fetchedAt = Instant.now().minusSeconds(3600);
        EconomicEvent event = new EconomicEvent(
                NewsIdentity.eventId("fixture", "stale"), "fixture", "stale", "CPI", "INFLATION",
                Instant.now(), null, List.of("USD"), List.of(), ImpactLevel.HIGH,
                EconomicEventStatus.SCHEDULED, null, null, null, fetchedAt, fetchedAt, "fixture-v1");
        when(events.findByScheduledAtBetweenOrderByScheduledAtAsc(
                any(), any(), any(), any(), any(), any(PageRequest.class)))
                .thenReturn(List.of(EconomicEventEntity.from(event)));

        NewsCatalogService service = new NewsCatalogService(events,
                mock(FinancialNewsItemRepository.class), properties, sourceProvider,
                providerFor(mock(EconomicCalendarSourcePort.class)));

        NewsReadResult<EconomicEvent> result = service.findEvents(
                new NewsQuery(Instant.now().minusSeconds(60), Instant.now().plusSeconds(60),
                        null, null, null, 10));

        assertThat(result.status()).isEqualTo(com.hope.trading.news.domain.NewsAvailability.STALE);
        assertThat(result.items()).hasSize(1);
        assertThat(result.message()).contains("freshness policy");
    }

    @Test
    void keepsTheNewestPersistedVersionWhenAnEventHasLegacyDuplicateIdentity() {
        EconomicEventRepository events = mock(EconomicEventRepository.class);
        NewsProviderProperties properties = new NewsProviderProperties();
        properties.setEnabled(true);
        properties.setMaxAge(java.time.Duration.ofMinutes(15));
        Instant scheduledAt = Instant.now().plusSeconds(3600);
        Instant freshFetchedAt = Instant.now();
        EconomicEvent old = new EconomicEvent(
                NewsIdentity.eventId("xoomar", "legacy-id"), "xoomar", "census", "legacy-id", "CPI",
                "inflation", scheduledAt, null, List.of(), List.of(), ImpactLevel.MEDIUM,
                EconomicEventStatus.SCHEDULED, null, null, null, null, freshFetchedAt.minusSeconds(3600),
                freshFetchedAt.minusSeconds(3600), "xoomar-v1");
        EconomicEvent fresh = new EconomicEvent(
                NewsIdentity.eventId("xoomar", "current-id"), "xoomar", "census", "current-id", "CPI",
                "inflation", scheduledAt, null, List.of(), List.of(), ImpactLevel.MEDIUM,
                EconomicEventStatus.SCHEDULED, null, null, null, null, freshFetchedAt, freshFetchedAt,
                "xoomar-v1");
        when(events.findByScheduledAtBetweenOrderByScheduledAtAsc(
                any(), any(), any(), any(), any(), any(PageRequest.class)))
                .thenReturn(List.of(EconomicEventEntity.from(old), EconomicEventEntity.from(fresh)));

        NewsReadResult<EconomicEvent> result = new NewsCatalogService(events,
                mock(FinancialNewsItemRepository.class), properties,
                mock(org.springframework.beans.factory.ObjectProvider.class),
                providerFor(mock(EconomicCalendarSourcePort.class)))
                .findEvents(new NewsQuery(Instant.now(), Instant.now().plusSeconds(7200), null, null, null, 10));

        assertThat(result.status()).isEqualTo(NewsAvailability.AVAILABLE);
        assertThat(result.items()).singleElement().extracting(EconomicEvent::sourceEventId)
                .isEqualTo("current-id");
    }

    @Test
    void keepsFinancialNewsUnavailableWhenTheGlobalProviderSwitchIsDisabled() {
        NewsProviderProperties properties = new NewsProviderProperties();
        properties.setEnabled(false);
        FinancialNewsSourcePort source = mock(FinancialNewsSourcePort.class);

        NewsCatalogService service = new NewsCatalogService(
                mock(EconomicEventRepository.class), mock(FinancialNewsItemRepository.class), properties,
                providerFor(source), mock(org.springframework.beans.factory.ObjectProvider.class));

        NewsReadResult<com.hope.trading.news.domain.FinancialNewsItem> result = service.findNews(
                new NewsQuery(null, null, null, null, null, 10));

        assertThat(result.status()).isEqualTo(NewsAvailability.UNAVAILABLE);
        assertThat(result.message()).contains("No production news provider");
    }

    @Test
    void keepsEconomicContextAvailableWhenOnlyCalendarProviderIsConfigured() {
        EconomicEventRepository events = mock(EconomicEventRepository.class);
        NewsProviderProperties properties = new NewsProviderProperties();
        properties.setEnabled(true);
        Instant scheduledAt = Instant.now().plusSeconds(3600);
        EconomicEvent event = new EconomicEvent(
                NewsIdentity.eventId("xoomar", "event-1"), "xoomar", "event-1", "CPI", "inflation",
                scheduledAt, null, List.of("USD"), List.of(), ImpactLevel.HIGH,
                EconomicEventStatus.SCHEDULED, null, null, null, scheduledAt, Instant.now(), "xoomar-v1");
        when(events.findByScheduledAtBetweenOrderByScheduledAtAsc(
                any(), any(), any(), any(), any(), any(PageRequest.class)))
                .thenReturn(List.of(EconomicEventEntity.from(event)));

        NewsCatalogService service = new NewsCatalogService(events,
                mock(FinancialNewsItemRepository.class), properties,
                mock(org.springframework.beans.factory.ObjectProvider.class),
                providerFor(mock(EconomicCalendarSourcePort.class)));

        NewsCatalogService.NewsContextSnapshot context = service.context(null, scheduledAt);

        assertThat(context.status()).isEqualTo(com.hope.trading.news.domain.NewsAvailability.AVAILABLE);
        assertThat(context.events()).hasSize(1);
        assertThat(context.news()).isEmpty();
    }

    @Test
    void exposesUnsupportedCalendarProviderState() {
        EconomicCalendarSourcePort source = new EconomicCalendarSourcePort() {
            @Override
            public java.util.List<EconomicEvent> economicEvents(Instant from, Instant to) {
                return java.util.List.of();
            }

            @Override
            public NewsAvailability availability() {
                return NewsAvailability.UNSUPPORTED;
            }
        };
        NewsCatalogService service = new NewsCatalogService(mock(EconomicEventRepository.class),
                mock(FinancialNewsItemRepository.class), new NewsProviderProperties(),
                mock(org.springframework.beans.factory.ObjectProvider.class), providerFor(source));

        NewsReadResult<EconomicEvent> result = service.findEvents(
                new NewsQuery(null, null, null, null, null, 10));

        assertThat(result.status()).isEqualTo(NewsAvailability.UNSUPPORTED);
        assertThat(result.message()).contains("unsupported");
    }

    @Test
    void exposesIncompleteNewsProviderState() {
        FinancialNewsSourcePort source = new FinancialNewsSourcePort() {
            @Override
            public java.util.List<com.hope.trading.news.domain.FinancialNewsItem> financialNews(
                    Instant from, Instant to) {
                return java.util.List.of();
            }

            @Override
            public NewsAvailability availability() {
                return NewsAvailability.INCOMPLETE;
            }
        };
        NewsProviderProperties properties = new NewsProviderProperties();
        properties.setEnabled(true);
        NewsCatalogService service = new NewsCatalogService(mock(EconomicEventRepository.class),
                mock(FinancialNewsItemRepository.class), properties, providerFor(source),
                mock(org.springframework.beans.factory.ObjectProvider.class));

        NewsReadResult<com.hope.trading.news.domain.FinancialNewsItem> result = service.findNews(
                new NewsQuery(null, null, null, null, null, 10));

        assertThat(result.status()).isEqualTo(NewsAvailability.INCOMPLETE);
        assertThat(result.message()).contains("incomplete");
    }

    @Test
    void exposesTheProviderAvailabilityReasonWhenNewsIsUnavailable() {
        FinancialNewsSourcePort source = new FinancialNewsSourcePort() {
            @Override
            public java.util.List<com.hope.trading.news.domain.FinancialNewsItem> financialNews(
                    Instant from, Instant to) {
                return java.util.List.of();
            }

            @Override
            public NewsAvailability availability() {
                return NewsAvailability.UNAVAILABLE;
            }

            @Override
            public String availabilityMessage() {
                return "Alpha Vantage quota or rate limit response";
            }
        };
        NewsProviderProperties properties = new NewsProviderProperties();
        properties.setEnabled(true);

        NewsCatalogService service = new NewsCatalogService(mock(EconomicEventRepository.class),
                mock(FinancialNewsItemRepository.class), properties, providerFor(source),
                mock(org.springframework.beans.factory.ObjectProvider.class));

        NewsReadResult<com.hope.trading.news.domain.FinancialNewsItem> result = service.findNews(
                new NewsQuery(null, null, null, null, null, 10));

        assertThat(result.status()).isEqualTo(NewsAvailability.UNAVAILABLE);
        assertThat(result.message()).isEqualTo("Alpha Vantage quota or rate limit response");
    }

    @Test
    void findsEventsWithTheCurrenciesOfTheMarketAndSaysWhatTheCalendarDoesNotCover() {
        Instant now = Instant.parse("2026-12-29T10:00:00Z");
        NewsCatalogService service = calendarService(now.minusSeconds(60), usdEvent(now, List.of("USD")));

        NewsCatalogService.NewsContextSnapshot euroDollar =
                service.context(UUID.randomUUID(), java.util.Set.of("EUR", "USD"), now);
        assertThat(euroDollar.status()).isEqualTo(NewsAvailability.AVAILABLE);
        assertThat(euroDollar.events()).hasSize(1);
        assertThat(euroDollar.uncoveredCurrencies()).containsExactly("EUR");
        assertThat(euroDollar.fetchedAt()).isEqualTo(now.minusSeconds(60));

        NewsCatalogService.NewsContextSnapshot euroYen =
                service.context(UUID.randomUUID(), java.util.Set.of("EUR", "JPY"), now);
        assertThat(euroYen.events()).isEmpty();
        assertThat(euroYen.uncoveredCurrencies()).containsExactly("EUR", "JPY");
    }

    @Test
    void anEmptyCalendarIsAvailableOnlyWhenItWasReadRecently() {
        Instant now = Instant.parse("2026-12-29T10:00:00Z");
        java.util.Set<String> pair = java.util.Set.of("EUR", "USD");

        assertThat(calendarService(null).context(null, pair, now).status())
                .isEqualTo(NewsAvailability.INCOMPLETE);
        assertThat(calendarService(now.minusSeconds(36 * 60)).context(null, pair, now).status())
                .isEqualTo(NewsAvailability.STALE);
        assertThat(calendarService(now.minusSeconds(34 * 60)).context(null, pair, now).status())
                .isEqualTo(NewsAvailability.AVAILABLE);
    }

    @Test
    void anEventWithoutACurrencyMakesTheContextIncomplete() {
        Instant now = Instant.parse("2026-12-29T10:00:00Z");

        assertThat(calendarService(now, usdEvent(now, List.of()))
                .context(null, java.util.Set.of("EUR", "USD"), now).status())
                .isEqualTo(NewsAvailability.INCOMPLETE);
    }

    private static EconomicEvent usdEvent(Instant now, List<String> currencies) {
        return new EconomicEvent(
                NewsIdentity.eventId("xoomar", "event-1"), "xoomar", "event-1", "CPI", "inflation",
                now.plusSeconds(3600), null, currencies, List.of(), ImpactLevel.HIGH,
                EconomicEventStatus.SCHEDULED, null, null, null, now, now, "xoomar-v1");
    }

    private static NewsCatalogService calendarService(Instant readAt, EconomicEvent... stored) {
        EconomicEventRepository events = mock(EconomicEventRepository.class);
        when(events.findLatestFetchedAt()).thenReturn(readAt);
        when(events.findByScheduledAtBetweenOrderByScheduledAtAsc(
                any(), any(), any(), any(), any(), any(PageRequest.class)))
                .thenReturn(java.util.Arrays.stream(stored).map(EconomicEventEntity::from).toList());
        EconomicCalendarSourcePort calendar = mock(EconomicCalendarSourcePort.class);
        when(calendar.availability()).thenReturn(NewsAvailability.AVAILABLE);
        when(calendar.coveredCurrencies()).thenReturn(java.util.Set.of("USD"));
        NewsProviderProperties properties = new NewsProviderProperties();
        properties.setEnabled(true);
        return new NewsCatalogService(events, mock(FinancialNewsItemRepository.class), properties,
                mock(ObjectProvider.class), providerFor(calendar));
    }

    @SuppressWarnings("unchecked")
    private static <T> org.springframework.beans.factory.ObjectProvider<T> providerFor(T value) {
        org.springframework.beans.factory.ObjectProvider<T> provider = mock(org.springframework.beans.factory.ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
