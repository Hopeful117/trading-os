package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketPriceSnapshotResponse;
import com.hope.trading.market_intelligence.application.calendar.EconomicCalendar;
import com.hope.trading.market_intelligence.application.calendar.EconomicCalendarService;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastService;
import com.hope.trading.market_intelligence.application.forecast.TouchChances;
import com.hope.trading.market_intelligence.application.reading.MarketReading;
import com.hope.trading.market_intelligence.application.reading.MarketReadingService;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendDirection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What is around a new idea (Story 0306). It never changes the idea. A part that cannot be read is absent, never
 * guessed.
 */
@Component
public class IdeaContext {
    private static final Logger log = LoggerFactory.getLogger(IdeaContext.class);
    private static final int CALENDAR_DAYS = 2;

    private final EconomicCalendarService calendar;
    private final MarketReadingService readings;
    private final RangeForecastService forecasts;

    public IdeaContext(EconomicCalendarService calendar, MarketReadingService readings,
                       RangeForecastService forecasts) {
        this.calendar = calendar;
        this.readings = readings;
        this.forecasts = forecasts;
    }

    /** The distances are from the price that closes the idea, both above zero. */
    public Map<String, BigDecimal> read(UUID marketId, TradeDirection direction, Instant now, Instant endsAt,
                                        MarketPriceSnapshotResponse price, BigDecimal toStop, BigDecimal toTarget) {
        Map<String, BigDecimal> context = new LinkedHashMap<>();
        part("calendar", marketId, () -> announcements(context, marketId, now, endsAt));
        part("trend", marketId, () -> trend(context, marketId, direction, price));
        part("chances", marketId, () -> chances(context, marketId, toStop, toTarget));
        return context;
    }

    /** The same parts without an idea (Story 0311): a trend is 1 up, -1 down and 0 without one. */
    public Map<String, BigDecimal> market(UUID marketId, Instant now, Instant until, MarketPriceSnapshotResponse price) {
        Map<String, BigDecimal> market = new LinkedHashMap<>();
        part("calendar", marketId, () -> announcements(market, marketId, now, until));
        part("trend", marketId, () -> trend(market, marketId, TradeDirection.LONG, price));
        return market;
    }

    private static void part(String name, UUID marketId, Runnable read) {
        try {
            read.run();
        } catch (RuntimeException exception) {
            log.warn("Idea context absent part={} market={} errorType={}", name, marketId,
                    exception.getClass().getSimpleName());
        }
    }

    private void announcements(Map<String, BigDecimal> context, UUID marketId, Instant now, Instant endsAt) {
        EconomicCalendar read = calendar.read(List.of(marketId), CALENDAR_DAYS, false);
        EconomicCalendar.Market market = read.markets().getFirst();
        int uncovered = market.uncoveredCurrencies().size();
        context.put("currenciesNotCovered", BigDecimal.valueOf(uncovered));
        // With no covered currency, a count of zero would look like a calm day.
        if (uncovered >= market.currencies().size()) return;
        List<EconomicCalendar.Announcement> during = read.announcements().stream()
                .filter(value -> "HIGH".equals(value.importance()) && during(value, now, endsAt)).toList();
        context.put("highImportanceAnnouncements", BigDecimal.valueOf(during.size()));
        during.stream().filter(value -> value.scheduledAt() != null).map(EconomicCalendar.Announcement::scheduledAt)
                .min(Instant::compareTo).ifPresent(first -> context.put("minutesToFirstAnnouncement",
                        BigDecimal.valueOf(Duration.between(now, first).toMinutes())));
    }

    /** With only the day, every announcement of the days of the idea counts. */
    private static boolean during(EconomicCalendar.Announcement value, Instant now, Instant endsAt) {
        if (value.scheduledAt() != null) {
            return !value.scheduledAt().isBefore(now) && !value.scheduledAt().isAfter(endsAt);
        }
        return value.day() != null && !value.day().isBefore(now.atZone(ZoneOffset.UTC).toLocalDate())
                && !value.day().isAfter(endsAt.atZone(ZoneOffset.UTC).toLocalDate());
    }

    private void trend(Map<String, BigDecimal> context, UUID marketId, TradeDirection direction,
                       MarketPriceSnapshotResponse price) {
        for (MarketReading.Timeframe timeframe : readings.readAllLevels(marketId, price).timeframes()) {
            String name = switch (timeframe.interval()) {
                case "FOUR_HOURS" -> "trendFourHours";
                case "ONE_HOUR" -> "trendOneHour";
                default -> null;
            };
            TrendDirection trend = timeframe.direction();
            if (name == null || trend == null || trend == TrendDirection.UNKNOWN) continue;
            int with = trend == TrendDirection.NEUTRAL ? 0
                    : (trend == TrendDirection.UP) == (direction == TradeDirection.LONG) ? 1 : -1;
            context.put(name, BigDecimal.valueOf(with));
        }
    }

    private void chances(Map<String, BigDecimal> context, UUID marketId, BigDecimal toStop, BigDecimal toTarget) {
        TouchChances chances = forecasts.chances(marketId, List.of(toStop, toTarget));
        context.put("stopTouchedInFourHoursOutOf100", BigDecimal.valueOf(chances.outOf100().get(0)));
        context.put("targetTouchedInFourHoursOutOf100", BigDecimal.valueOf(chances.outOf100().get(1)));
        context.put("chancesTrackRecord", BigDecimal.valueOf(switch (chances.trackRecord().status()) {
            case BETTER_THAN_USUAL -> 1;
            case NOT_VERIFIED_YET -> 0;
            case NOT_BETTER_THAN_USUAL -> -1;
        }));
    }
}
