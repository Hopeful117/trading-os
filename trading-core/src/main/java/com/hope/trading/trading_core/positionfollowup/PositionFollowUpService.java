package com.hope.trading.trading_core.positionfollowup;

import com.hope.trading.trading_core.dashboard.model.OpenPositionDashboardView;
import com.hope.trading.trading_core.dashboard.model.PositionSource;
import com.hope.trading.trading_core.ideaoverlap.IdeaOverlap.Direction;
import com.hope.trading.trading_core.market_data.helper.MarketProvider;
import com.hope.trading.trading_core.positionfollowup.PositionFollowUp.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Compares the open positions with their markets. It changes no position and no rule (Story 0283). */
@Service
@RequiredArgsConstructor
@Slf4j
public class PositionFollowUpService {
    /** Market Intelligence reads ten markets at most. */
    static final int MAX_MARKETS = 10;
    private static final Duration ANNOUNCEMENTS_AHEAD = Duration.ofHours(24);

    private final OpenMarketsClient markets;
    private final Clock clock;

    public PositionFollowUp follow(List<OpenPositionDashboardView> positions, Instant observedAt) {
        List<UUID> known = positions.stream().map(OpenPositionDashboardView::marketId)
                .filter(Objects::nonNull).distinct().toList();
        List<UUID> asked = known.stream().limit(MAX_MARKETS).toList();
        OpenMarketsClient.Readings readings = asked.isEmpty() ? null : read("readings", () -> markets.readings(asked));
        Map<UUID, OpenMarketsClient.Reading> byMarket = readings == null ? Map.of() : readings.readings().stream()
                .collect(Collectors.toMap(OpenMarketsClient.Reading::marketId, Function.identity()));
        Map<UUID, String> notRead = readings == null ? Map.of() : readings.notRead().stream()
                .collect(Collectors.toMap(OpenMarketsClient.NotRead::marketId, OpenMarketsClient.NotRead::reason));
        List<Position> followed = positions.stream().map(position -> {
            UUID marketId = position.marketId();
            OpenMarketsClient.Reading reading = marketId == null ? null : byMarket.get(marketId);
            String reason = Direction.of(position) == null ? "POSITION_DIRECTION_UNKNOWN"
                    : marketId == null ? "MARKET_NOT_FOUND"
                    : !asked.contains(marketId) ? "TOO_MANY_MARKETS"
                    : reading == null ? notRead.getOrDefault(marketId, "MARKET_READING_UNAVAILABLE") : null;
            return follow(position, reason == null ? reading : null, reason);
        }).toList();
        return new PositionFollowUp(observedAt, followed, announcements(positions, known, asked), List.of(Cost.values()));
    }

    private static <T> T read(String part, java.util.function.Supplier<T> request) {
        try {
            return request.get();
        } catch (RuntimeException exception) {
            log.warn("Position follow-up could not read part={} errorType={}", part, exception.getClass().getSimpleName());
            return null;
        }
    }

    private static Position follow(OpenPositionDashboardView position, OpenMarketsClient.Reading reading, String reason) {
        Direction direction = Direction.of(position);
        boolean buying = direction == Direction.LONG;
        ClosePrice close = reading == null ? null : closePrice(reading.referencePrice(), buying);
        BigDecimal price = close == null ? null : close.price();
        // Kraken snapshots give neither, and older cTrader snapshots have no opening time and no target.
        boolean fromCTrader = MarketProvider.CTRADER.name().equals(position.provider());
        boolean local = position.source() == PositionSource.TRADING_CORE;
        Protection stop = protection(position.stopLoss(), position.entryPrice(), price, direction, false,
                local || fromCTrader);
        Protection target = protection(position.takeProfit(), position.entryPrice(), price, direction, true,
                local || fromCTrader && position.openedAt() != null);
        BigDecimal move = price == null || position.entryPrice() == null ? null
                : buying ? price.subtract(position.entryPrice()) : position.entryPrice().subtract(price);
        BigDecimal ratio = stop.distance() == null || target.distance() == null ? null
                : target.distance().divide(stop.distance(), 2, RoundingMode.HALF_UP);
        return new Position(position.positionId(), position.marketId(), position.symbol(), direction,
                position.quantity(), position.entryPrice(), position.openedAt(), reason, close, move, stop, target, ratio,
                reading == null ? List.of() : reading.timeframes().stream()
                        .map(timeframe -> timeframe(timeframe, price, direction, move, stop, target)).toList(),
                reading == null || reading.dayAndWeek() == null ? null
                        : dayAndWeek(reading.dayAndWeek(), price, stop, target));
    }

    private static ClosePrice closePrice(OpenMarketsClient.ReferencePrice reference, boolean buying) {
        BigDecimal quoted = buying ? reference.bid() : reference.ask();
        boolean usable = quoted != null && quoted.signum() > 0;
        return new ClosePrice(usable ? quoted : reference.price(), usable ? buying ? PriceSource.BID : PriceSource.ASK
                : PriceSource.valueOf(reference.source()), reference.observedAt(), reference.ageSeconds());
    }

    /** A target is on the gain side of the price, and a stop loss on the other side. */
    private static Protection protection(BigDecimal value, BigDecimal entry, BigDecimal price, Direction direction,
                                         boolean target, boolean told) {
        if (value == null) {
            return new Protection(told ? ProtectionStatus.MISSING : ProtectionStatus.UNKNOWN, null, null, null);
        }
        int gainSide = direction == Direction.SHORT ? -1 : 1;
        Boolean beyondEntry = entry == null || direction == null ? null : value.compareTo(entry) * gainSide >= 0;
        if (price == null) return new Protection(ProtectionStatus.SET, value, null, beyondEntry);
        BigDecimal distance = value.subtract(price).multiply(BigDecimal.valueOf(target ? gainSide : -gainSide));
        return distance.signum() > 0 ? new Protection(ProtectionStatus.SET, value, distance, beyondEntry)
                : new Protection(ProtectionStatus.PASSED, value, null, beyondEntry);
    }

    private static Timeframe timeframe(OpenMarketsClient.Timeframe reading, BigDecimal price, Direction direction,
                                       BigDecimal move, Protection stop, Protection target) {
        BigDecimal atr = reading.atr() == null || reading.atr().value() == null || reading.atr().value().signum() <= 0
                ? null : reading.atr().value();
        List<Level> levels = Stream.concat(reading.levelsAbove().stream(), reading.levelsBelow().stream())
                .map(level -> {
                    BigDecimal distance = level.price().subtract(price).abs();
                    return new Level(level.type(), level.price(), level.at(), level.protectedLevel(), distance,
                            inAtr(distance, atr));
                })
                .sorted(Comparator.comparing(Level::distance)).toList();
        return new Timeframe(reading.interval(), reading.status(), relation(reading.direction(), direction), atr,
                inAtr(move, atr), inAtr(stop.distance(), atr), inAtr(target.distance(), atr),
                levels.stream().filter(level -> before(price, level.price(), stop)).toList(),
                levels.stream().filter(level -> before(price, level.price(), target)).toList());
    }

    private static DayAndWeek dayAndWeek(OpenMarketsClient.DayAndWeek reading, BigDecimal price, Protection stop,
                                         Protection target) {
        List<Reference> references = new ArrayList<>();
        references(reading.previousDay(), "PREVIOUS_DAY", price, references);
        references(reading.previousWeek(), "PREVIOUS_WEEK", price, references);
        references.sort(Comparator.comparing(Reference::distance));
        return new DayAndWeek(reading.status(),
                references.stream().filter(value -> before(price, value.price(), stop)).toList(),
                references.stream().filter(value -> before(price, value.price(), target)).toList());
    }

    private static void references(OpenMarketsClient.Period period, String name, BigDecimal price,
                                   List<Reference> references) {
        if (period == null) return;
        references.add(new Reference(name + "_HIGH", period.high(), period.high().subtract(price).abs()));
        references.add(new Reference(name + "_LOW", period.low(), period.low().subtract(price).abs()));
    }

    /** After the price now, up to the stop or the target included. */
    private static boolean before(BigDecimal price, BigDecimal level, Protection end) {
        if (end.distance() == null) return false;
        int side = end.price().compareTo(price);
        return level.compareTo(price) == side && level.compareTo(end.price()) != side;
    }

    private static TrendRelation relation(String trend, Direction direction) {
        if ("NEUTRAL".equals(trend)) return TrendRelation.NO_CLEAR_TREND;
        if (!"UP".equals(trend) && !"DOWN".equals(trend)) return TrendRelation.UNKNOWN;
        return "UP".equals(trend) == (direction == Direction.LONG)
                ? TrendRelation.WITH_POSITION : TrendRelation.AGAINST_POSITION;
    }

    private static BigDecimal inAtr(BigDecimal distance, BigDecimal atr) {
        return distance == null || atr == null ? null : distance.divide(atr, 2, RoundingMode.HALF_UP);
    }

    private Announcements announcements(List<OpenPositionDashboardView> positions, List<UUID> known, List<UUID> asked) {
        Instant now = clock.instant();
        Instant until = now.plus(ANNOUNCEMENTS_AHEAD);
        if (asked.isEmpty()) {
            return new Announcements(positions.isEmpty() ? null : "MARKET_NOT_FOUND", until, List.of(), List.of(), List.of());
        }
        OpenMarketsClient.Calendar calendar = read("calendar", () -> markets.calendar(asked));
        if (calendar == null) {
            return new Announcements("ECONOMIC_CALENDAR_UNAVAILABLE", until, List.of(), List.of(), List.of());
        }
        // An announcement without a known currency can concern any position, and its list of currencies is empty.
        List<OpenMarketsClient.Announcement> coming = Stream.concat(calendar.announcements().stream(),
                        calendar.withoutKnownCurrency().stream())
                .filter(value -> value.scheduledAt() != null
                        ? !value.scheduledAt().isBefore(now) && !value.scheduledAt().isAfter(until)
                        : !value.day().isBefore(now.atOffset(ZoneOffset.UTC).toLocalDate()))
                .toList();
        boolean incomplete = known.size() > asked.size()
                || positions.stream().anyMatch(position -> position.marketId() == null);
        return new Announcements(incomplete ? "SOME_MARKETS_NOT_COVERED" : null, until, coming, calendar.sources(),
                calendar.markets().stream().flatMap(market -> market.uncoveredCurrencies().stream()).distinct().toList());
    }
}
