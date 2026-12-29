package com.hope.trading.trading_core.positionfollowup;

import com.hope.trading.trading_core.dashboard.model.OpenPositionDashboardView;
import com.hope.trading.trading_core.dashboard.model.PositionSource;
import com.hope.trading.trading_core.helper.TradeType;
import com.hope.trading.trading_core.positionfollowup.OpenMarketsClient.*;
import com.hope.trading.trading_core.positionfollowup.PositionFollowUp.Position;
import com.hope.trading.trading_core.positionfollowup.PositionFollowUp.PriceSource;
import com.hope.trading.trading_core.positionfollowup.PositionFollowUp.ProtectionStatus;
import com.hope.trading.trading_core.positionfollowup.PositionFollowUp.TrendRelation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

/** Bid 109, ask 110. Levels every five points from 90 to 130, and an ATR of 10. */
class PositionFollowUpServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");

    private final OpenMarketsClient markets = mock(OpenMarketsClient.class);
    private final PositionFollowUpService service =
            new PositionFollowUpService(markets, Clock.fixed(NOW, ZoneOffset.UTC));
    private final UUID euro = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(markets.readings(any())).thenReturn(new Readings(List.of(reading(euro)), List.of()));
        when(markets.calendar(any())).thenReturn(new Calendar(List.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void measuresABuyFromTheBid() {
        Position position = follow(position(TradeType.BUY, "105", "99", "124"));

        assertThat(position.reason()).isNull();
        assertThat(position.closePrice().price()).isEqualByComparingTo("109");
        assertThat(position.closePrice().source()).isEqualTo(PriceSource.BID);
        assertThat(position.moveSinceEntry()).isEqualByComparingTo("4");
        assertThat(position.stopLoss().status()).isEqualTo(ProtectionStatus.SET);
        assertThat(position.stopLoss().distance()).isEqualByComparingTo("10");
        assertThat(position.stopLoss().atOrBeyondEntry()).isFalse();
        assertThat(position.target().distance()).isEqualByComparingTo("15");
        assertThat(position.remainingRewardRisk()).isEqualByComparingTo("1.5");
        var hour = position.timeframes().getFirst();
        assertThat(hour.trend()).isEqualTo(TrendRelation.WITH_POSITION);
        assertThat(hour.moveSinceEntryInAtr()).isEqualByComparingTo("0.4");
        assertThat(hour.stopDistanceInAtr()).isEqualByComparingTo("1");
        assertThat(hour.targetDistanceInAtr()).isEqualByComparingTo("1.5");
        assertThat(hour.levelsBeforeStop()).extracting(level -> level.price().toPlainString())
                .containsExactly("105", "100");
        assertThat(hour.levelsBeforeTarget()).extracting(level -> level.price().toPlainString())
                .containsExactly("110", "115", "120");
        assertThat(hour.levelsBeforeTarget().getFirst().distanceInAtr()).isEqualByComparingTo("0.1");
        assertThat(position.dayAndWeek().beforeTarget()).extracting(PositionFollowUp.Reference::type)
                .containsExactly("PREVIOUS_DAY_HIGH");
        assertThat(position.dayAndWeek().beforeStop()).extracting(PositionFollowUp.Reference::type)
                .containsExactly("PREVIOUS_DAY_LOW");
    }

    @Test
    void measuresASellFromTheAsk() {
        Position position = follow(position(TradeType.SELL, "105", "120", "100"));

        assertThat(position.closePrice().price()).isEqualByComparingTo("110");
        assertThat(position.closePrice().source()).isEqualTo(PriceSource.ASK);
        assertThat(position.moveSinceEntry()).isEqualByComparingTo("-5");
        assertThat(position.stopLoss().distance()).isEqualByComparingTo("10");
        assertThat(position.stopLoss().atOrBeyondEntry()).isFalse();
        assertThat(position.target().distance()).isEqualByComparingTo("10");
        var hour = position.timeframes().getFirst();
        assertThat(hour.trend()).isEqualTo(TrendRelation.AGAINST_POSITION);
        // A level exactly on the stop or on the target is on the way. The one on the price is not.
        assertThat(hour.levelsBeforeStop()).extracting(level -> level.price().toPlainString())
                .containsExactly("115", "120");
        assertThat(hour.levelsBeforeTarget()).extracting(level -> level.price().toPlainString())
                .containsExactly("105", "100");
    }

    @Test
    void namesAStopThatProtectsTheEntry() {
        assertThat(follow(position(TradeType.BUY, "100", "100", null)).stopLoss().atOrBeyondEntry()).isTrue();
        assertThat(follow(position(TradeType.SELL, "120", "115", null)).stopLoss().atOrBeyondEntry()).isTrue();
    }

    @Test
    void saysThatThePriceHasPassedTheStopOrTheTarget() {
        Position stopped = follow(position(TradeType.BUY, "115", "109", "130"));
        assertThat(stopped.stopLoss().status()).isEqualTo(ProtectionStatus.PASSED);
        assertThat(stopped.stopLoss().distance()).isNull();
        assertThat(stopped.remainingRewardRisk()).isNull();
        assertThat(stopped.timeframes().getFirst().levelsBeforeStop()).isEmpty();

        Position reached = follow(position(TradeType.SELL, "130", "140", "112"));
        assertThat(reached.target().status()).isEqualTo(ProtectionStatus.PASSED);
        assertThat(reached.stopLoss().status()).isEqualTo(ProtectionStatus.SET);
    }

    @Test
    void separatesAMissingStopFromAnUnknownOne() {
        Position none = follow(position(TradeType.BUY, "105", null, null));
        assertThat(none.stopLoss().status()).isEqualTo(ProtectionStatus.MISSING);
        assertThat(none.target().status()).isEqualTo(ProtectionStatus.MISSING);

        // A snapshot stored before this change has neither the opening time nor the target.
        Position old = follow(view(euro, TradeType.BUY, "105", "99", null, "CTRADER", null));
        assertThat(old.target().status()).isEqualTo(ProtectionStatus.UNKNOWN);
        Position other = follow(view(euro, TradeType.BUY, "105", null, null, null, NOW));
        assertThat(other.stopLoss().status()).isEqualTo(ProtectionStatus.UNKNOWN);
    }

    @Test
    void keepsAPositionWhoseMarketCannotBeRead() {
        UUID slow = UUID.randomUUID();
        when(markets.readings(List.of(euro, slow))).thenReturn(new Readings(List.of(reading(euro)),
                List.of(new NotRead(slow, "TIME_LIMIT"))));

        PositionFollowUp followed = service.follow(List.of(position(TradeType.BUY, "105", "99", "124"),
                view(slow, TradeType.BUY, "100", "101", "120", "CTRADER", NOW),
                view(null, TradeType.BUY, "100", "90", "120", "CTRADER", NOW)), NOW);

        assertThat(followed.positions()).extracting(Position::reason)
                .containsExactly(null, "TIME_LIMIT", "MARKET_NOT_FOUND");
        Position unread = followed.positions().get(1);
        assertThat(unread.closePrice()).isNull();
        assertThat(unread.stopLoss().price()).isEqualByComparingTo("101");
        assertThat(unread.stopLoss().atOrBeyondEntry()).isTrue();
        assertThat(unread.timeframes()).isEmpty();
        assertThat(followed.announcements().problem()).isEqualTo("SOME_MARKETS_NOT_COVERED");
    }

    @Test
    void returnsThePositionsWithoutTheMarketsAndWithoutTheCalendar() {
        when(markets.readings(any())).thenThrow(new IllegalStateException("down"));
        when(markets.calendar(any())).thenThrow(new IllegalStateException("down"));

        PositionFollowUp followed = service.follow(List.of(position(TradeType.BUY, "105", "99", "124")), NOW);

        assertThat(followed.positions().getFirst().reason()).isEqualTo("MARKET_READING_UNAVAILABLE");
        assertThat(followed.announcements().problem()).isEqualTo("ECONOMIC_CALENDAR_UNAVAILABLE");
    }

    @Test
    void keepsTheAnnouncementsOfTheNextTwentyFourHours() {
        when(markets.calendar(List.of(euro))).thenReturn(new Calendar(
                List.of(new Source("XOOMAR", "AVAILABLE", NOW, NOW, List.of("USD"), null)),
                List.of(new CalendarMarket("EUR/USD", List.of("EUR"))),
                List.of(announcement("past", NOW.minusSeconds(1), null), announcement("soon", NOW.plusSeconds(7200), null),
                        announcement("later", NOW.plusSeconds(90000), null),
                        announcement("yesterday", null, LocalDate.parse("2026-12-28")),
                        announcement("today", null, LocalDate.parse("2026-12-29"))),
                List.of(announcement("unknown currency", NOW.plusSeconds(60), null))));

        var announcements = service.follow(List.of(position(TradeType.BUY, "105", "99", "124")), NOW).announcements();

        assertThat(announcements.problem()).isNull();
        assertThat(announcements.list()).extracting(Announcement::title)
                .containsExactly("soon", "today", "unknown currency");
        assertThat(announcements.uncoveredCurrencies()).containsExactly("EUR");
        assertThat(announcements.sources()).extracting(Source::name, Source::status)
                .containsExactly(tuple("XOOMAR", "AVAILABLE"));
    }

    @Test
    void readsNothingForAnAccountWithoutAPosition() {
        PositionFollowUp followed = service.follow(List.of(), NOW);
        assertThat(followed.positions()).isEmpty();
        assertThat(followed.announcements().problem()).isNull();
        verifyNoInteractions(markets);
    }

    @Test
    void readsTenMarketsAtMost() {
        List<OpenPositionDashboardView> positions = IntStream.range(0, 11).mapToObj(index ->
                view(UUID.randomUUID(), TradeType.BUY, "105", null, null, "CTRADER", NOW)).toList();

        PositionFollowUp followed = service.follow(positions, NOW);

        verify(markets).readings(argThat(asked -> asked.size() == 10));
        assertThat(followed.positions().getLast().reason()).isEqualTo("TOO_MANY_MARKETS");
        assertThat(followed.announcements().problem()).isEqualTo("SOME_MARKETS_NOT_COVERED");
    }

    @Test
    void usesTheLastCandleWhenThereIsNoQuote() {
        Reading full = reading(euro);
        when(markets.readings(any())).thenReturn(new Readings(List.of(new Reading(euro, new ReferencePrice(
                new BigDecimal("108"), "LAST_CLOSED_CANDLE", null, null, NOW, 0), full.timeframes(), null)), List.of()));

        Position position = follow(position(TradeType.BUY, "105", "99", "124"));

        assertThat(position.closePrice().source()).isEqualTo(PriceSource.LAST_CLOSED_CANDLE);
        assertThat(position.moveSinceEntry()).isEqualByComparingTo("3");
        assertThat(position.dayAndWeek()).isNull();
    }

    private Position follow(OpenPositionDashboardView position) {
        return service.follow(List.of(position), NOW).positions().getFirst();
    }

    private OpenPositionDashboardView position(TradeType side, String entry, String stop, String target) {
        return view(euro, side, entry, stop, target, "CTRADER", NOW);
    }

    private static OpenPositionDashboardView view(UUID marketId, TradeType side, String entry, String stop,
                                                  String target, String provider, Instant openedAt) {
        return new OpenPositionDashboardView("900", null, marketId, "EUR/USD", side, BigDecimal.ONE,
                new BigDecimal(entry), null, stop == null ? null : new BigDecimal(stop),
                target == null ? null : new BigDecimal(target), null, null, null, null, null, null, null, false,
                openedAt, null, NOW, PositionSource.BROKER, null, null, provider, NOW, null);
    }

    private static Announcement announcement(String title, Instant at, LocalDate day) {
        return new Announcement(title, "US", day, at, null, "HIGH", List.of("USD"), List.of("EUR/USD"),
                null, null, null, null, "XOOMAR");
    }

    private static Reading reading(UUID marketId) {
        List<Level> levels = IntStream.iterate(90, price -> price <= 130, price -> price + 5)
                .mapToObj(price -> new Level("HIGH", BigDecimal.valueOf(price), NOW, false)).toList();
        return new Reading(marketId, new ReferencePrice(new BigDecimal("109.5"), "MIDDLE_OF_BID_AND_ASK",
                new BigDecimal("109"), new BigDecimal("110"), NOW, 0),
                List.of(new Timeframe("ONE_HOUR", "AVAILABLE", "UP", new Atr(BigDecimal.TEN),
                        levels.subList(4, levels.size()), levels.subList(0, 4))),
                new DayAndWeek("AVAILABLE", new Period(new BigDecimal("118"), new BigDecimal("101")),
                        new Period(new BigDecimal("140"), new BigDecimal("80"))));
    }
}
