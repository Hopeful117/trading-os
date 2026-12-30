package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.LiveOhlcEvidenceSource;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketReadingCandles;
import com.hope.trading.market_intelligence.adapter.marketdata.OhlcResponse;
import com.hope.trading.market_intelligence.application.reading.MarketComparison.Situation;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendContextEngine;
import com.hope.trading.market_intelligence.adapter.marketdata.TrendContextInputMapper;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendContextProfile;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendContextRole;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendContextRoleDefinition;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Reads past hours with the code of the live comparison of markets (Story 0314): each hour, only the candles
 * finished at that time, and the close of the last one as the price.
 */
final class SituationReplay {
    static final UUID MARKET = UUID.fromString("00000000-0000-0000-0000-000000000314");

    private static final class Time extends Clock {
        private Instant now = Instant.EPOCH;

        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
    }

    private final Time time = new Time();
    private final Map<String, List<OhlcResponse>> candles;
    private final MarketComparisonService comparison;

    /** The candles of each interval, from the oldest. An absent interval has no candle. */
    SituationReplay(Map<String, List<OhlcResponse>> candles) {
        this.candles = candles;
        MarketDataClient client = mock(MarketDataClient.class, withSettings().stubOnly());
        when(client.findOhlc(any(), any(), anyInt())).thenAnswer(call ->
                finished(call.getArgument(1), call.getArgument(2)));
        when(client.findPriceSnapshots(any())).thenReturn(List.of());
        Map<TrendContextRole, TrendContextRoleDefinition> roles = new EnumMap<>(TrendContextRole.class);
        roles.put(TrendContextRole.BIAS, role(TrendContextRole.BIAS, "FOUR_HOURS", Duration.ofHours(4), true));
        roles.put(TrendContextRole.SETUP, role(TrendContextRole.SETUP, "ONE_HOUR", Duration.ofHours(1), true));
        roles.put(TrendContextRole.TRIGGER,
                role(TrendContextRole.TRIGGER, "FIFTEEN_MINUTES", Duration.ofMinutes(15), false));
        TrendContextProfile profile = TrendContextProfile.conservativeSwingV1(roles);
        MarketReadingService readings = new MarketReadingService(
                new MarketReadingCandles(new LiveOhlcEvidenceSource(client), profile, time), client,
                new TrendContextInputMapper(), new TrendContextEngine(), profile, time);
        comparison = new MarketComparisonService(readings, profile, time);
    }

    private static TrendContextRoleDefinition role(TrendContextRole role, String interval, Duration duration,
                                                   boolean required) {
        return new TrendContextRoleDefinition(role, interval, duration, required, 60, 60);
    }

    private List<OhlcResponse> finished(String interval, int limit) {
        List<OhlcResponse> all = candles.getOrDefault(interval, List.of());
        int low = 0;
        int high = all.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (all.get(middle).closeTime().isAfter(time.now)) high = middle;
            else low = middle + 1;
        }
        return all.subList(Math.max(0, low - limit), low);
    }

    /** One line: the situations at this time, and whether the two timeframes could be used. */
    String read(Instant now) {
        time.now = now;
        MarketComparisonService.WatchedMarket watched = comparison.readForWatch(MARKET);
        if (watched.failure() != null) return "NOT_READ,";
        List<String> found = new ArrayList<>();
        for (Situation situation : watched.market().situations()) {
            found.add(situation.type() + "|" + String.join("+", situation.intervals()) + "|"
                    + (situation.direction() == null ? "" : situation.direction()) + "|"
                    + (situation.level() == null ? "" : situation.level().price().toPlainString()));
        }
        return (watched.unusableIntervals().isEmpty() ? "OK," : "PARTIAL,") + String.join(";", found);
    }

    static List<OhlcResponse> load(String interval, Duration length, List<Path> files) throws IOException {
        List<OhlcResponse> values = new ArrayList<>();
        for (Path file : files) {
            for (String line : Files.readAllLines(file).stream().skip(1).toList()) {
                String[] fields = line.split(",");
                values.add(candle(interval, Instant.parse(fields[0]), length, new BigDecimal(fields[1]),
                        new BigDecimal(fields[2]), new BigDecimal(fields[3]), new BigDecimal(fields[4])));
            }
        }
        values.sort(java.util.Comparator.comparing(OhlcResponse::openTime));
        return values;
    }

    static OhlcResponse candle(String interval, Instant open, Duration length, BigDecimal first, BigDecimal high,
                               BigDecimal low, BigDecimal close) {
        Instant end = open.plus(length);
        return new OhlcResponse(MARKET, "CTRADER", "REPLAY", interval, open, end, first, high, low, close,
                BigDecimal.ONE, null, null, true, end, false, "replay", end);
    }
}
