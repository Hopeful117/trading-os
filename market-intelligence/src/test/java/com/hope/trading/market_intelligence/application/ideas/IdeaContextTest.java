package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.application.calendar.EconomicCalendar;
import com.hope.trading.market_intelligence.application.calendar.EconomicCalendarService;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastService;
import com.hope.trading.market_intelligence.application.forecast.TouchChances;
import com.hope.trading.market_intelligence.application.reading.MarketReading;
import com.hope.trading.market_intelligence.application.reading.MarketReadingService;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendDirection;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class IdeaContextTest {
    private static final Instant NOW = Instant.parse("2027-02-10T14:03:00Z");
    private static final Instant END = NOW.plus(Duration.ofHours(24));

    private final UUID market = UUID.randomUUID();
    private final EconomicCalendarService calendar = mock(EconomicCalendarService.class);
    private final MarketReadingService readings = mock(MarketReadingService.class);
    private final RangeForecastService forecasts = mock(RangeForecastService.class);
    private final IdeaContext context = new IdeaContext(calendar, readings, forecasts);

    @Test
    void keepsWhatCanBeRead() {
        announcements(List.of(), List.of(announcement("HIGH", NOW.plusSeconds(3600), null),
                announcement("HIGH", null, LocalDate.of(2027, 2, 11)),
                announcement("HIGH", NOW.minusSeconds(60), null), announcement("HIGH", END.plusSeconds(60), null),
                announcement("MEDIUM", NOW.plusSeconds(60), null)));
        MarketReading reading = mock(MarketReading.class);
        List<MarketReading.Timeframe> timeframes = List.of(timeframe("FOUR_HOURS", TrendDirection.DOWN),
                timeframe("ONE_HOUR", TrendDirection.UNKNOWN), timeframe("FIFTEEN_MINUTES", TrendDirection.UP));
        when(reading.timeframes()).thenReturn(timeframes);
        when(readings.readAllLevels(any(), any())).thenReturn(reading);
        when(forecasts.chances(any(), any())).thenReturn(new TouchChances(NOW, END, List.of(40, 7),
                new TouchChances.Record(TouchChances.Status.NOT_VERIFIED_YET, 3, 100, List.of()), null));

        assertThat(read(TradeDirection.SHORT)).containsExactly(
                Map.entry("currenciesNotCovered", BigDecimal.ZERO),
                Map.entry("highImportanceAnnouncements", BigDecimal.valueOf(2)),
                Map.entry("minutesToFirstAnnouncement", BigDecimal.valueOf(60)),
                Map.entry("trendFourHours", BigDecimal.ONE),
                Map.entry("stopTouchedInFourHoursOutOf100", BigDecimal.valueOf(40)),
                Map.entry("targetTouchedInFourHoursOutOf100", BigDecimal.valueOf(7)),
                Map.entry("chancesTrackRecord", BigDecimal.ZERO));
    }

    @Test
    void saysNothingOfAnUncoveredOrUnreadPart() {
        announcements(List.of("EUR", "USD"), List.of());
        when(readings.readAllLevels(any(), any())).thenThrow(new IllegalStateException("down"));
        when(forecasts.chances(any(), any())).thenThrow(new IllegalStateException("down"));
        assertThat(read(TradeDirection.LONG)).containsExactly(Map.entry("currenciesNotCovered", BigDecimal.valueOf(2)));

        when(calendar.read(any(), anyInt(), anyBoolean())).thenThrow(new IllegalStateException("down"));
        assertThat(read(TradeDirection.LONG)).isEmpty();
    }

    private Map<String, BigDecimal> read(TradeDirection direction) {
        return context.read(market, direction, NOW, END, null, BigDecimal.ONE, BigDecimal.TEN);
    }

    private void announcements(List<String> uncovered, List<EconomicCalendar.Announcement> announcements) {
        when(calendar.read(any(), anyInt(), anyBoolean())).thenReturn(new EconomicCalendar(NOW, NOW, END, List.of(),
                List.of(new EconomicCalendar.Market(market, "EUR/USD", List.of("EUR", "USD"), uncovered, null)),
                announcements, 0, List.of(), List.of()));
    }

    private static EconomicCalendar.Announcement announcement(String importance, Instant at, LocalDate day) {
        return new EconomicCalendar.Announcement("t", null, null, null, day, at, null, importance, List.of("USD"),
                List.of("EUR/USD"), null, null, null, null, "s");
    }

    private static MarketReading.Timeframe timeframe(String interval, TrendDirection direction) {
        MarketReading.Timeframe timeframe = mock(MarketReading.Timeframe.class);
        when(timeframe.interval()).thenReturn(interval);
        when(timeframe.direction()).thenReturn(direction);
        return timeframe;
    }
}
