package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.UsualSpreadResponse;
import com.hope.trading.market_intelligence.application.reading.TradeIdeaCheck.SpreadAhead;
import com.hope.trading.market_intelligence.application.reading.TradeIdeaCheck.SpreadAheadStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Finds the hour with the widest usual spread that a trade can cross in the next 24 hours. It blocks nothing. */
@Service
public class SpreadAheadService {
    private static final Logger log = LoggerFactory.getLogger(SpreadAheadService.class);
    private static final int HOURS = 24;
    private static final int ENOUGH_DAYS = 5;
    private static final int FRIDAY_CLOSE = 17;
    private static final BigDecimal WARNING_PERCENT = BigDecimal.valueOf(50);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final MarketDataClient marketData;
    private final Clock clock;

    public SpreadAheadService(MarketDataClient marketData, Clock clock) {
        this.marketData = marketData;
        this.clock = clock;
    }

    /** Without an answer, the spread ahead is unknown, and the rest of the check stays. */
    public SpreadAhead read(UUID marketId, BigDecimal stopDistance) {
        try {
            return widest(marketData.findUsualSpreads(marketId), stopDistance);
        } catch (RuntimeException exception) {
            log.warn("Usual spreads unavailable market={} errorType={}", marketId, exception.getClass().getSimpleName());
            return unknown(0, 0);
        }
    }

    private SpreadAhead widest(UsualSpreadResponse usual, BigDecimal stopDistance) {
        ZoneId zone = ZoneId.of(usual.timeZone());
        Map<Integer, UsualSpreadResponse.Hour> byHour = usual.hours().stream()
                .collect(Collectors.toMap(UsualSpreadResponse.Hour::hour, Function.identity()));
        Instant first = clock.instant().truncatedTo(ChronoUnit.HOURS);
        int open = 0;
        int measured = 0;
        Instant widestStart = null;
        UsualSpreadResponse.Hour widest = null;
        for (int ahead = 0; ahead < HOURS; ahead++) {
            Instant start = first.plus(ahead, ChronoUnit.HOURS);
            ZonedDateTime local = start.atZone(zone);
            if (closed(local)) continue;
            open++;
            UsualSpreadResponse.Hour hour = byHour.get(local.getHour());
            if (hour == null) continue;
            measured++;
            if (widest == null || hour.usualMaximumSpread().compareTo(widest.usualMaximumSpread()) > 0) {
                widest = hour;
                widestStart = start;
            }
        }
        if (widest == null) return unknown(open, measured);
        BigDecimal percent = widest.usualMaximumSpread().multiply(HUNDRED).divide(stopDistance, MathContext.DECIMAL64);
        return new SpreadAhead(
                widest.days() < ENOUGH_DAYS ? SpreadAheadStatus.FEW_DAYS_MEASURED : SpreadAheadStatus.AVAILABLE,
                open, measured, widestStart, widest.days(), plain(widest.averageSpread()),
                plain(widest.usualMaximumSpread()), plain(widest.largestSpread()),
                percent.setScale(2, RoundingMode.HALF_UP), percent.compareTo(WARNING_PERCENT) >= 0);
    }

    private static boolean closed(ZonedDateTime local) {
        return switch (local.getDayOfWeek()) {
            case FRIDAY -> local.getHour() >= FRIDAY_CLOSE;
            case SATURDAY -> true;
            case SUNDAY -> local.getHour() < FRIDAY_CLOSE;
            default -> false;
        };
    }

    private static SpreadAhead unknown(int open, int measured) {
        return new SpreadAhead(SpreadAheadStatus.UNKNOWN, open, measured, null, null, null, null, null, null, false);
    }

    /** The averages are stored with 18 decimals. Seven are enough for a price. */
    private static BigDecimal plain(BigDecimal value) {
        BigDecimal rounded = value.setScale(7, RoundingMode.HALF_UP).stripTrailingZeros();
        return rounded.scale() < 0 ? rounded.setScale(0) : rounded;
    }
}
