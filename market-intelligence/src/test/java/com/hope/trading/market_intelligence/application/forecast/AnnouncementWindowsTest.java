package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.application.calendar.EconomicCalendar;
import com.hope.trading.market_intelligence.application.calendar.EconomicCalendarService;
import com.hope.trading.market_intelligence.application.forecast.AnnouncementCheck.Category;
import com.hope.trading.market_intelligence.application.forecast.AnnouncementCheck.Status;
import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AnnouncementWindowsTest {
    private static final UUID MARKET = UUID.randomUUID();
    private static final Instant START = Instant.parse("2027-01-13T12:00:00Z");
    private static final Instant END = START.plus(Duration.ofHours(4));

    private final EconomicCalendarService calendar = mock(EconomicCalendarService.class);
    private final AnnouncementWindows windows = new AnnouncementWindows(calendar);

    @Test
    void findsAKnownAnnouncementFromTheStartToBeforeTheEnd() {
        read("EUR/USD", List.of("EUR", "USD"), END,
                announcement("CPI (Consumer Price Index)", "USD", START, "HIGH"),
                announcement("ECB Interest Rate Decision", "EUR", END, "HIGH"),
                announcement("FOMC Rate Decision", "USD", START.minusSeconds(1), "HIGH"));

        AnnouncementCheck check = check();

        assertThat(check.status()).isEqualTo(Status.ANNOUNCEMENT);
        assertThat(check.categories()).containsExactly(Category.US_CPI);
        assertThat(check.measured()).isEqualTo(AnnouncementCheck.PAST);
        assertThat(check.otherHighImportance()).isEmpty();
    }

    @Test
    void knowsANameOnlyForItsCurrencyAndShowsTheOtherImportantOnes() {
        read("GBP/USD", List.of("GBP", "USD"), END,
                announcement("Inflation Rate YoY", "EUR", START.plusSeconds(60), "HIGH"),
                announcement("GDP q/q", "GBP", START.plusSeconds(60), "HIGH"),
                announcement("Retail Sales m/m", "GBP", START.plusSeconds(60), "MEDIUM"));

        AnnouncementCheck check = check();

        assertThat(check.status()).isEqualTo(Status.NONE_KNOWN);
        assertThat(check.measured()).isNull();
        assertThat(check.otherHighImportance()).extracting(AnnouncementCheck.Item::title)
                .containsExactly("Inflation Rate YoY", "GDP q/q");
    }

    @Test
    void givesNoMeasuredFiguresOnAnotherMarketAndCountsADayWithoutHour() {
        read("USD/JPY", List.of("USD", "JPY"), END, new EconomicCalendar.Announcement("FOMC Rate Decision", "fed", "US",
                null, LocalDate.parse("2027-01-13"), null, null, "HIGH", List.of("USD"), List.of(), null, null, null,
                null, "xoomar"));

        AnnouncementCheck check = check();

        assertThat(check.status()).isEqualTo(Status.ANNOUNCEMENT);
        assertThat(check.measured()).isNull();
        assertThat(check.uncoveredCurrencies()).containsExactly("JPY");
    }

    @Test
    void neverSaysNoneWhenTheCalendarCannotTell() {
        read("EUR/USD", List.of("EUR", "USD"), END.minusSeconds(1));
        assertThat(check().status()).isEqualTo(Status.UNKNOWN);
        assertThat(check().uncoveredCurrencies()).containsExactly("EUR", "USD");

        read("XAU/XAG", List.of(), END);
        assertThat(check().status()).isEqualTo(Status.UNKNOWN);

        when(calendar.read(List.of(MARKET), 1, true)).thenThrow(
                new MarketReadingException("ECONOMIC_CALENDAR_UNAVAILABLE", "The calendar cannot be read", 503));
        assertThat(check()).isEqualTo(AnnouncementCheck.UNREADABLE);
    }

    private AnnouncementCheck check() {
        return windows.check(MARKET, START, END);
    }

    private void read(String symbol, List<String> currencies, Instant readUntil,
                      EconomicCalendar.Announcement... announcements) {
        List<String> covered = currencies.stream().filter(value -> !value.equals("JPY")).toList();
        when(calendar.read(List.of(MARKET), 1, true)).thenReturn(new EconomicCalendar(START, START, END,
                List.of(new EconomicCalendar.Source("test", "AVAILABLE", START, readUntil, List.of(), covered, null)),
                List.of(new EconomicCalendar.Market(MARKET, symbol, currencies, List.of(), null)),
                Arrays.asList(announcements), 0, List.of(), List.of()));
    }

    private static EconomicCalendar.Announcement announcement(String title, String currency, Instant at,
                                                              String importance) {
        return new EconomicCalendar.Announcement(title, null, null, null,
                at.atOffset(ZoneOffset.UTC).toLocalDate(), at, null, importance, List.of(currency), List.of(), null,
                null, null, null, "test");
    }
}
