package com.hope.trading.market_data.service;

import com.hope.trading.market_data.dto.UsualSpreadResponse;
import com.hope.trading.market_data.model.HourlySpread;
import com.hope.trading.market_data.repository.HourlySpreadRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/** Measures the spread of each finished hour from the stored prices, and gives the usual one for each hour of the day. */
@Service
@Slf4j
@RequiredArgsConstructor
public class HourlySpreadService {
    /** In New York time, the daily pause stays at 17:00 in summer and in winter. */
    static final ZoneId ZONE = ZoneId.of("America/New_York");
    static final Duration WINDOW = Duration.ofDays(60);
    static final int MINIMUM_MINUTES = 30;
    /** A full hour holds several thousand prices, and the same thread watches the freshness of cTrader. */
    static final int HOURS_PER_RUN = 50;
    private static final int FRIDAY_CLOSE = 17;
    private static final Duration HOUR = Duration.ofHours(1);
    /** The last prices of the hour have the time to be stored. */
    private static final Duration DELAY = Duration.ofMinutes(5);

    private final HourlySpreadRepository spreads;
    private final Clock clock;

    /** Returns the number of hours read. The next run continues where this one stops. */
    public int measureFinishedHours() {
        int read = 0;
        for (UUID marketId : spreads.cTraderMarkets()) {
            if (read >= HOURS_PER_RUN) break;
            try {
                read += measure(marketId, HOURS_PER_RUN - read);
            } catch (RuntimeException exception) {
                log.warn("Hourly spreads not measured market={} errorType={}", marketId,
                        exception.getClass().getSimpleName());
            }
        }
        return read;
    }

    private int measure(UUID marketId, int limit) {
        Instant end = clock.instant().minus(DELAY).truncatedTo(ChronoUnit.HOURS);
        Instant from = spreads.lastHour(marketId).map(last -> last.plus(HOUR))
                .orElseGet(() -> end.minus(WINDOW));
        int read = 0;
        while (read < limit) {
            Optional<Instant> next = spreads.firstPriceFrom(marketId, from)
                    .map(price -> price.truncatedTo(ChronoUnit.HOURS)).filter(hour -> hour.isBefore(end));
            if (next.isEmpty()) break;
            Instant hour = next.get();
            HourlySpread.measure(hour, spreads.quotes(marketId, hour.minus(HourlySpread.LONGEST_VALIDITY), hour.plus(HOUR)))
                    .ifPresent(spread -> spreads.save(marketId, spread));
            from = hour.plus(HOUR);
            read++;
        }
        return read;
    }

    public UsualSpreadResponse usual(UUID marketId) {
        TreeMap<Integer, List<HourlySpread>> byHour = new TreeMap<>();
        for (HourlySpread spread : spreads.since(marketId, clock.instant().minus(WINDOW))) {
            ZonedDateTime local = spread.hourStart().atZone(ZONE);
            if (spread.measuredMinutes() >= MINIMUM_MINUTES && !weekend(local)) {
                byHour.computeIfAbsent(local.getHour(), hour -> new ArrayList<>()).add(spread);
            }
        }
        return new UsualSpreadResponse(marketId, ZONE.getId(), byHour.entrySet().stream()
                .map(entry -> hour(entry.getKey(), entry.getValue())).toList());
    }

    /** Sunday evening is left out too: the first prices of the week are not those of a usual day. */
    private static boolean weekend(ZonedDateTime local) {
        DayOfWeek day = local.getDayOfWeek();
        return day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY
                || day == DayOfWeek.FRIDAY && local.getHour() >= FRIDAY_CLOSE;
    }

    private static UsualSpreadResponse.Hour hour(int hour, List<HourlySpread> days) {
        List<BigDecimal> maximums = days.stream().map(HourlySpread::maximum).sorted().toList();
        return new UsualSpreadResponse.Hour(hour, days.size(),
                middle(days.stream().map(HourlySpread::average).sorted().toList()), middle(maximums), maximums.getLast());
    }

    private static BigDecimal middle(List<BigDecimal> sorted) {
        BigDecimal low = sorted.get((sorted.size() - 1) / 2);
        BigDecimal high = sorted.get(sorted.size() / 2);
        return low.add(high).multiply(new BigDecimal("0.5"));
    }
}
