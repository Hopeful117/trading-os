package com.hope.trading.market_intelligence.application.calendar;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.adapter.news.NewsClient;
import com.hope.trading.market_intelligence.adapter.news.NewsClient.*;
import com.hope.trading.market_intelligence.application.calendar.EconomicCalendar.*;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EconomicCalendarServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-29T14:00:00Z");
    private static final UUID EURUSD = UUID.randomUUID();
    private static final UUID USDJPY = UUID.randomUUID();
    private static final UUID GOLD = UUID.randomUUID();
    private static final UUID INDEX = UUID.randomUUID();
    private static final UUID AUDNZD = UUID.randomUUID();

    private final NewsClient news = mock(NewsClient.class);
    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final EconomicCalendarService service =
            new EconomicCalendarService(news, marketData, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        when(marketData.findMarketsByIds(any())).thenReturn(List.of(market(EURUSD, "EUR/USD", "EUR", "USD"),
                market(USDJPY, "USD/JPY", "USD", "JPY"), market(GOLD, "XAU/USD", "XAU", "USD"),
                market(INDEX, "US30", "US30", "USD"), market(AUDNZD, "AUD/NZD", "AUD", "NZD")));
    }

    @Test
    void givesBothSidesOfAPairAndTheNextImportantAnnouncement() {
        calendar(List.of(american(), european("AVAILABLE", "EUR", "GBP")),
                at("Claims", "2026-12-29T13:30:00Z", "HIGH", "USD"),
                at("Speech", "2026-12-29T15:00:00Z", "LOW", "EUR"),
                at("ECB", "2026-12-30T13:15:00Z", "HIGH", "EUR"),
                at("CPI", "2026-12-30T13:30:00Z", "HIGH", "USD"),
                at("BoE", "2026-12-30T14:00:00Z", "HIGH", "GBP"));

        EconomicCalendar calendar = service.read(List.of(EURUSD, USDJPY), 2, false);

        assertThat(calendar.announcements()).extracting(Announcement::title).containsExactly("Claims", "ECB", "CPI");
        assertThat(calendar.announcements()).extracting(Announcement::minutesFromNow).containsExactly(-30L, 1395L, 1410L);
        assertThat(calendar.announcements()).extracting(Announcement::markets).containsExactly(
                List.of("EUR/USD", "USD/JPY"), List.of("EUR/USD"), List.of("EUR/USD", "USD/JPY"));
        assertThat(calendar.lowImportanceNotListed()).isEqualTo(1);
        assertThat(calendar.markets()).extracting(value -> value.nextHighImportance().title())
                .containsExactly("ECB", "CPI");
        assertThat(calendar.markets()).extracting(Market::uncoveredCurrencies)
                .containsExactly(List.of(), List.of("JPY"));
        verify(news).findCalendar(NOW.minus(Duration.ofHours(24)), NOW.plus(Duration.ofDays(2)));

        EconomicCalendar withLow = service.read(List.of(EURUSD), 2, true);
        assertThat(withLow.announcements()).extracting(Announcement::title).contains("Speech");
        assertThat(withLow.lowImportanceNotListed()).isZero();
    }

    @Test
    void namesTheEuroAsNotCoveredWhenItsSourceIsOldOrAbsent() {
        for (List<CalendarSourceResponse> sources : List.of(
                List.of(american(), european("STALE")), List.of(american(), european("NOT_READ")), List.of(american()))) {
            calendar(sources, at("CPI", "2026-12-30T13:30:00Z", "HIGH", "USD"));

            EconomicCalendar calendar = service.read(List.of(EURUSD), 2, false);

            assertThat(calendar.announcements()).hasSize(1);
            assertThat(calendar.markets().getFirst().uncoveredCurrencies()).containsExactly("EUR");
            assertThat(calendar.sources()).hasSize(sources.size());
        }
    }

    @Test
    void looksOnlyAtTheDollarForGoldAndAnIndex() {
        calendar(List.of(american()), at("CPI", "2026-12-30T13:30:00Z", "HIGH", "USD"));

        EconomicCalendar calendar = service.read(List.of(GOLD, INDEX), 2, false);

        assertThat(calendar.markets()).allSatisfy(market -> {
            assertThat(market.currencies()).containsExactly("USD");
            assertThat(market.uncoveredCurrencies()).isEmpty();
        });
        assertThat(calendar.announcements().getFirst().markets()).containsExactly("XAU/USD", "US30");
    }

    @Test
    void saysThatNothingIsCoveredForAPairOutsideTheSources() {
        calendar(List.of(american()), at("CPI", "2026-12-30T13:30:00Z", "HIGH", "USD"));

        EconomicCalendar calendar = service.read(List.of(AUDNZD), 2, false);

        assertThat(calendar.announcements()).isEmpty();
        assertThat(calendar.markets().getFirst().uncoveredCurrencies()).containsExactly("AUD", "NZD");
        assertThat(calendar.markets().getFirst().nextHighImportance()).isNull();
    }

    @Test
    void keepsAnnouncementsWithoutACurrencyOrWithoutAnHour() {
        calendar(List.of(american()), announcement("Holiday", LocalDate.parse("2026-12-29"), null, "HIGH", "USD"),
                at("Unknown", "2026-12-30T10:00:00Z", "MEDIUM"));

        EconomicCalendar calendar = service.read(List.of(EURUSD), 2, false);

        assertThat(calendar.withoutKnownCurrency()).extracting(Announcement::title).containsExactly("Unknown");
        assertThat(calendar.announcements()).singleElement().satisfies(value -> {
            assertThat(value.scheduledAt()).isNull();
            assertThat(value.minutesFromNow()).isNull();
        });
        assertThat(calendar.markets().getFirst().nextHighImportance().title()).isEqualTo("Holiday");
    }

    @Test
    void namesAnUnknownMarketAndStillAnswersForTheOthers() {
        calendar(List.of(american()));
        UUID unknown = UUID.randomUUID();

        EconomicCalendar calendar = service.read(List.of(unknown, EURUSD), 2, false);

        assertThat(calendar.unknownMarkets()).containsExactly(unknown);
        assertThat(calendar.markets()).extracting(Market::symbol).containsExactly("EUR/USD");
    }

    @Test
    void refusesInsteadOfGivingAnEmptyCalendar() {
        when(news.findCalendar(any(), any())).thenThrow(new IllegalStateException("down")).thenReturn(null);
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(() -> service.read(List.of(EURUSD), 2, false))
                    .isInstanceOfSatisfying(MarketReadingException.class,
                            refusal -> assertThat(refusal.code()).isEqualTo("ECONOMIC_CALENDAR_UNAVAILABLE"));
        }
    }

    @Test
    void limitsTheRequest() {
        List<UUID> eleven = java.util.stream.Stream.generate(UUID::randomUUID).limit(11).toList();
        assertThatIllegalArgumentException().isThrownBy(() -> service.read(List.of(), 2, false));
        assertThatIllegalArgumentException().isThrownBy(() -> service.read(eleven, 2, false));
        assertThatIllegalArgumentException().isThrownBy(() -> service.read(List.of(EURUSD), 0, false));
        assertThatIllegalArgumentException().isThrownBy(() -> service.read(List.of(EURUSD), 8, false));
        verifyNoInteractions(news);
    }

    private void calendar(List<CalendarSourceResponse> sources, CalendarAnnouncementResponse... announcements) {
        when(news.findCalendar(any(), any())).thenReturn(new CalendarResponse(sources, List.of(announcements)));
    }

    private static CalendarSourceResponse american() {
        return new CalendarSourceResponse("xoomar", "AVAILABLE", NOW, NOW, List.of("US"), List.of("USD"), "Data: XOOMAR");
    }

    private static CalendarSourceResponse european(String status, String... currencies) {
        return new CalendarSourceResponse("biquote", status, NOW, NOW, List.of(), List.of(currencies), "Data: biquote");
    }

    private static CalendarAnnouncementResponse at(String title, String time, String importance, String... currencies) {
        Instant value = Instant.parse(time);
        return announcement(title, value.atOffset(ZoneOffset.UTC).toLocalDate(), value, importance, currencies);
    }

    private static CalendarAnnouncementResponse announcement(String title, LocalDate day, Instant time,
                                                             String importance, String... currencies) {
        return new CalendarAnnouncementResponse("test", title, null, null, null, day, time, importance,
                List.of(currencies), null, null, null, null);
    }

    private static MarketResponse market(UUID id, String symbol, String base, String quote) {
        return new MarketResponse(id, "CTRADER", symbol, base, quote, null);
    }
}
