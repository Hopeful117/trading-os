package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.UsualSpreadResponse;
import com.hope.trading.market_intelligence.application.forecast.RangeForecastService;
import com.hope.trading.market_intelligence.application.forecast.TouchChances;
import com.hope.trading.market_intelligence.application.reading.MarketReading.ReferencePrice;
import com.hope.trading.market_intelligence.application.reading.MarketReading.TimeframeStatus;
import com.hope.trading.market_intelligence.application.reading.TradeIdeaCheck.*;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import com.hope.trading.market_intelligence.domain.trendcontext.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TradeIdeaServiceTest {
    private static final UUID MARKET = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-12-29T14:05:00Z");

    private final MarketReadingService readings = mock(MarketReadingService.class);
    private final RangeForecastService forecasts = mock(RangeForecastService.class);
    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private DayAndWeek dayAndWeek = DayAndWeek.without(TimeframeStatus.MISSING);
    private final TradeIdeaService ideas = new TradeIdeaService(readings,
            new SpreadAheadService(marketData, Clock.fixed(NOW, ZoneOffset.UTC)), forecasts);

    @BeforeEach
    void setUp() {
        market(quote("1.0998", "1.1000"));
    }

    @Test
    void measuresABuyAtTheMarketFromTheAsk() {
        TradeIdeaCheck check = check(TradeDirection.LONG, EntryType.MARKET, null, "1.0960", "1.1060", "1.1120");

        assertThat(check.entryPrice()).isEqualByComparingTo("1.1000");
        assertThat(check.currentPrice().source()).isEqualTo(PriceSource.ASK);
        assertThat(check.currentPrice().ageSeconds()).isEqualTo(3);
        assertThat(check.limitOrder()).isNull();
        assertThat(check.stopLoss().distance()).isEqualByComparingTo("0.0040");
        assertThat(check.stopLoss().distancePercent()).isEqualByComparingTo("0.36");
        assertThat(check.spread().value()).isEqualByComparingTo("0.0002");
        assertThat(check.spread().percentOfStopDistance()).isEqualByComparingTo("5");
        assertThat(check.targets()).extracting(Target::number).containsExactly(1, 2);
        assertThat(check.targets()).extracting(target -> target.riskReward().toPlainString())
                .containsExactly("1.50", "3.00");
        assertThat(check.costsNotIncluded()).containsExactly(Cost.COMMISSION, Cost.OVERNIGHT_FEES);

        Timeframe hour = check.timeframes().getFirst();
        assertThat(hour.relationToTrend()).isEqualTo(TrendRelation.WITH_TREND);
        assertThat(hour.stopDistanceInAtr()).isEqualByComparingTo("2");
        assertThat(hour.targetDistancesInAtr()).extracting(value -> value.distanceInAtr().toPlainString())
                .containsExactly("3.00", "6.00");
        assertThat(prices(hour.levelsBeforeStop())).containsExactly("1.0980");
        assertThat(hour.nearestLevelBeyondStop().price()).isEqualByComparingTo("1.0950");
        assertThat(hour.nearestLevelBeyondStop().distance()).isEqualByComparingTo("0.0010");
        assertThat(hour.nearestLevelBeyondStop().distanceInAtr()).isEqualByComparingTo("0.5");
        // The level exactly on the first target is on the way, and the one above the last target is not.
        assertThat(hour.levelsBeforeTargets()).extracting(value -> value.level().price().toPlainString())
                .containsExactly("1.1030", "1.1060", "1.1090");
        assertThat(hour.levelsBeforeTargets()).extracting(TargetLevel::onTheWayToTargets)
                .containsExactly(List.of(1, 2), List.of(1, 2), List.of(2));
    }

    @Test
    void measuresASaleAtTheMarketFromTheBid() {
        TradeIdeaCheck check = check(TradeDirection.SHORT, EntryType.MARKET, null, "1.1038", "1.0918");

        assertThat(check.entryPrice()).isEqualByComparingTo("1.0998");
        assertThat(check.currentPrice().source()).isEqualTo(PriceSource.BID);
        assertThat(check.targets().getFirst().riskReward()).isEqualByComparingTo("2");
        Timeframe hour = check.timeframes().getFirst();
        assertThat(hour.relationToTrend()).isEqualTo(TrendRelation.AGAINST_TREND);
        assertThat(prices(hour.levelsBeforeStop())).containsExactly("1.1030");
        assertThat(hour.nearestLevelBeyondStop().price()).isEqualByComparingTo("1.1060");
        assertThat(hour.levelsBeforeTargets()).extracting(value -> value.level().price().toPlainString())
                .containsExactly("1.0980", "1.0950");
    }

    @Test
    void measuresALimitOrderFromItsOwnPrice() {
        TradeIdeaCheck buy = check(TradeDirection.LONG, EntryType.LIMIT, "1.0970", "1.0940", "1.1030");
        assertThat(buy.entryPrice()).isEqualByComparingTo("1.0970");
        assertThat(buy.limitOrder().distanceFromCurrentPrice()).isEqualByComparingTo("-0.0030");
        assertThat(buy.limitOrder().priceAlreadyPassed()).isFalse();
        assertThat(buy.targets().getFirst().riskReward()).isEqualByComparingTo("2");
        assertThat(prices(buy.timeframes().getFirst().levelsBeforeStop())).containsExactly("1.0950");
        assertThat(check(TradeDirection.LONG, EntryType.LIMIT, "1.1010", "1.0940", "1.1030")
                .limitOrder().priceAlreadyPassed()).isTrue();

        TradeIdeaCheck sale = check(TradeDirection.SHORT, EntryType.LIMIT, "1.1040", "1.1070", "1.0980");
        assertThat(sale.limitOrder().distanceFromCurrentPrice()).isEqualByComparingTo("0.0042");
        assertThat(sale.limitOrder().priceAlreadyPassed()).isFalse();
        assertThat(check(TradeDirection.SHORT, EntryType.LIMIT, "1.0990", "1.1070", "1.0980")
                .limitOrder().priceAlreadyPassed()).isTrue();
    }

    @Test
    void refusesAPriceOnTheWrongSide() {
        refused("STOP_LOSS_ON_WRONG_SIDE", TradeDirection.LONG, null, "1.1010", "1.1060");
        refused("STOP_LOSS_ON_WRONG_SIDE", TradeDirection.LONG, null, "1.1000", "1.1060");
        refused("TAKE_PROFIT_ON_WRONG_SIDE", TradeDirection.LONG, null, "1.0960", "1.1060", "1.0990");
        refused("STOP_LOSS_ON_WRONG_SIDE", TradeDirection.SHORT, "1.1040", "1.1030", "1.0980");
        refused("TAKE_PROFIT_ON_WRONG_SIDE", TradeDirection.SHORT, "1.1040", "1.1070", "1.1050");
    }

    @Test
    void refusesAnIncompleteIdeaBeforeReadingTheMarket() {
        assertThatThrownBy(() -> idea(TradeDirection.LONG, EntryType.LIMIT, null, "1.0960", "1.1060"))
                .isInstanceOfSatisfying(MarketReadingException.class,
                        refusal -> assertThat(refusal.code()).isEqualTo("ENTRY_PRICE_REQUIRED"));
        assertThatThrownBy(() -> idea(TradeDirection.LONG, EntryType.MARKET, "1.1", "1.0960", "1.1060"))
                .isInstanceOfSatisfying(MarketReadingException.class,
                        refusal -> assertThat(refusal.code()).isEqualTo("MARKET_ENTRY_PRICE_FORBIDDEN"));
        assertThatThrownBy(() -> idea(TradeDirection.LONG, EntryType.STOP, "1.1", "1.0960", "1.1060"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> idea(TradeDirection.LONG, EntryType.MARKET, null, "1.0960"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> idea(TradeDirection.LONG, EntryType.MARKET, null, "0", "1.1060"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void saysWhenTheLastCandleReplacesTheCurrentPrice() {
        market(new ReferencePrice(new BigDecimal("1.0999"), MarketReading.PriceSource.LAST_CLOSED_CANDLE,
                null, null, NOW.minusSeconds(300), 300));

        TradeIdeaCheck check = check(TradeDirection.LONG, EntryType.MARKET, null, "1.0960", "1.1060");

        assertThat(check.entryPrice()).isEqualByComparingTo("1.0999");
        assertThat(check.currentPrice().source()).isEqualTo(PriceSource.LAST_CLOSED_CANDLE);
        assertThat(check.currentPrice().ageSeconds()).isEqualTo(300);
        assertThat(check.spread()).isNull();
    }

    @Test
    void keepsTheRestWithoutAnAtrOrWithoutCandles() {
        TradeIdeaCheck check = check(TradeDirection.LONG, EntryType.MARKET, null, "1.0960", "1.1060");

        Timeframe quarter = check.timeframes().get(1);
        assertThat(quarter.status()).isEqualTo(TimeframeStatus.INSUFFICIENT_HISTORY);
        assertThat(quarter.stopDistanceInAtr()).isNull();
        assertThat(quarter.targetDistancesInAtr()).isEmpty();
        assertThat(prices(quarter.levelsBeforeStop())).containsExactly("1.0970");
        assertThat(quarter.levelsBeforeStop().getFirst().distanceInAtr()).isNull();
        assertThat(quarter.nearestLevelBeyondStop()).isNull();

        Timeframe missing = check.timeframes().get(2);
        assertThat(missing.status()).isEqualTo(TimeframeStatus.MISSING);
        assertThat(missing.relationToTrend()).isEqualTo(TrendRelation.UNKNOWN);
        assertThat(missing.levelsBeforeTargets()).isEmpty();
    }

    @Test
    void findsTheDayAndTheWeekOnTheWayAndTheRangeATargetAsksFor() {
        dayAndWeek = new DayAndWeek(TimeframeStatus.AVAILABLE, period("1.1040", "1.0970"),
                period("1.1010", "1.0980"), period("1.1100", "1.0900"), null, new BigDecimal("0.0060"), 14,
                new BigDecimal("50"));
        market(quote("1.0998", "1.1000"));

        TradeIdeaCheck.DayAndWeekCheck buy = check(TradeDirection.LONG, EntryType.MARKET, null,
                "1.0960", "1.1030", "1.1040", "1.1120").dayAndWeek();
        assertThat(buy.usualRangeUsedPercent()).isEqualByComparingTo("50");
        assertThat(buy.beforeStop()).extracting(TradeIdeaCheck.Reference::type)
                .containsExactly(DayAndWeek.ReferenceType.PREVIOUS_DAY_LOW);
        assertThat(buy.beforeStop().getFirst().distance()).isEqualByComparingTo("0.0030");
        assertThat(buy.beforeTargets()).extracting(value -> value.reference().type()).containsExactly(
                DayAndWeek.ReferenceType.PREVIOUS_DAY_HIGH, DayAndWeek.ReferenceType.PREVIOUS_WEEK_HIGH);
        assertThat(buy.beforeTargets()).extracting(TradeIdeaCheck.TargetReference::onTheWayToTargets)
                .containsExactly(List.of(2, 3), List.of(3));
        // From the low of the day, 1.0980, to each target.
        assertThat(buy.dayRangeIfReached()).extracting(value -> value.percentOfUsualRange().toPlainString())
                .containsExactly("83.33", "100.00", "233.33");

        TradeIdeaCheck.DayAndWeekCheck sale = check(TradeDirection.SHORT, EntryType.LIMIT, "1.1020",
                "1.1050", "1.0890").dayAndWeek();
        assertThat(sale.beforeStop()).extracting(TradeIdeaCheck.Reference::type)
                .containsExactly(DayAndWeek.ReferenceType.PREVIOUS_DAY_HIGH);
        assertThat(sale.beforeTargets()).extracting(value -> value.reference().type()).containsExactly(
                DayAndWeek.ReferenceType.PREVIOUS_DAY_LOW, DayAndWeek.ReferenceType.PREVIOUS_WEEK_LOW);
        // The price must first go up to the limit order, 1.1020.
        assertThat(sale.dayRangeIfReached().getFirst().percentOfUsualRange()).isEqualByComparingTo("216.67");
    }

    @Test
    void namesTheMissingDayAndWeek() {
        TradeIdeaCheck.DayAndWeekCheck missing = check(TradeDirection.LONG, EntryType.MARKET, null,
                "1.0960", "1.1060").dayAndWeek();

        assertThat(missing.status()).isEqualTo(TimeframeStatus.MISSING);
        assertThat(missing.beforeStop()).isEmpty();
        assertThat(missing.beforeTargets()).isEmpty();
        assertThat(missing.dayRangeIfReached()).isEmpty();
    }

    @Test
    void warnsWhenTheUsualSpreadAheadIsWideForTheStop() {
        usualSpreads(new UsualSpreadResponse.Hour(10, 6, value("0.00004"), value("0.0001"), value("0.0002")),
                new UsualSpreadResponse.Hour(17, 6, value("0.00121"), value("0.0016"), value("0.0021")));

        SpreadAhead near = check(TradeDirection.SHORT, EntryType.MARKET, null, "1.1013", "1.0918").spreadAhead();
        assertThat(near.warning()).isTrue();
        assertThat(near.status()).isEqualTo(SpreadAheadStatus.AVAILABLE);
        // 17:00 in New York.
        assertThat(near.widestHourStart()).isEqualTo(Instant.parse("2026-12-29T22:00:00Z"));
        assertThat(near.usualSpread()).isEqualByComparingTo("0.00121");
        assertThat(near.usualMaximumPercentOfStopDistance()).isEqualByComparingTo("106.67");
        assertThat(near.openHours()).isEqualTo(24);
        assertThat(near.measuredHours()).isEqualTo(2);

        assertThat(check(TradeDirection.SHORT, EntryType.MARKET, null, "1.1038", "1.0918").spreadAhead().warning())
                .isFalse();
    }

    @Test
    void saysWhenTheSpreadAheadIsLittleKnownOrUnknown() {
        assertThat(ahead(NOW).status()).isEqualTo(SpreadAheadStatus.UNKNOWN);

        usualSpreads(new UsualSpreadResponse.Hour(17, 1, value("0.0012"), value("0.0016"), value("0.0016")));
        assertThat(ahead(NOW).status()).isEqualTo(SpreadAheadStatus.FEW_DAYS_MEASURED);
        // On Friday, the market closes before the pause, and opens again on Sunday at 17:00.
        assertThat(ahead(Instant.parse("2027-01-08T15:00:00Z")))
                .isEqualTo(new SpreadAhead(SpreadAheadStatus.UNKNOWN, 7, 0, null, null, null, null, null, null, false));
        assertThat(ahead(Instant.parse("2027-01-10T15:00:00Z")).widestHourStart())
                .isEqualTo(Instant.parse("2027-01-10T22:00:00Z"));

        doThrow(new IllegalStateException("down")).when(marketData).findUsualSpreads(MARKET);
        TradeIdeaCheck check = check(TradeDirection.LONG, EntryType.MARKET, null, "1.0960", "1.1060");
        assertThat(check.spreadAhead().status()).isEqualTo(SpreadAheadStatus.UNKNOWN);
        assertThat(check.targets()).hasSize(1);
    }

    private SpreadAhead ahead(Instant now) {
        return new SpreadAheadService(marketData, Clock.fixed(now, ZoneOffset.UTC)).read(MARKET, value("0.0040"));
    }

    private void usualSpreads(UsualSpreadResponse.Hour... hours) {
        when(marketData.findUsualSpreads(MARKET))
                .thenReturn(new UsualSpreadResponse(MARKET, "America/New_York", List.of(hours)));
    }

    private static BigDecimal value(String text) {
        return new BigDecimal(text);
    }

    private static DayAndWeek.Period period(String high, String low) {
        return new DayAndWeek.Period(NOW, new BigDecimal(low), new BigDecimal(high), new BigDecimal(low), null,
                null, null);
    }

    private void refused(String code, TradeDirection direction, String entry, String stop, String... targets) {
        assertThatThrownBy(() -> check(direction, entry == null ? EntryType.MARKET : EntryType.LIMIT,
                entry, stop, targets)).isInstanceOfSatisfying(MarketReadingException.class, refusal -> {
                    assertThat(refusal.code()).isEqualTo(code);
                    assertThat(refusal.status()).isEqualTo(422);
                });
    }

    private TradeIdeaCheck check(TradeDirection direction, EntryType type, String entry, String stop,
                                 String... targets) {
        return ideas.check(idea(direction, type, entry, stop, targets));
    }

    private static TradeIdea idea(TradeDirection direction, EntryType type, String entry, String stop,
                                  String... targets) {
        return new TradeIdea(MARKET, direction, type, entry == null ? null : new BigDecimal(entry),
                new BigDecimal(stop), Arrays.stream(targets).map(BigDecimal::new).toList());
    }

    private static List<String> prices(List<Level> levels) {
        return levels.stream().map(level -> level.price().toPlainString()).toList();
    }

    private static ReferencePrice quote(String bid, String ask) {
        return new ReferencePrice(new BigDecimal("1.0999"), MarketReading.PriceSource.MIDDLE_OF_BID_AND_ASK,
                new BigDecimal(bid), new BigDecimal(ask), NOW.minusSeconds(3), 3);
    }

    private void market(ReferencePrice price) {
        when(readings.readAllLevels(MARKET)).thenReturn(new MarketReading(MARKET, "CTRADER", "EUR/USD", NOW, price,
                TrendTimeframeAlignment.CONFLICTING, List.of(), List.of(
                timeframe("ONE_HOUR", TimeframeStatus.AVAILABLE, TrendDirection.UP, "0.0020",
                        "1.0950", "1.0980", "1.1030", "1.1060", "1.1090", "1.1150"),
                timeframe("FIFTEEN_MINUTES", TimeframeStatus.INSUFFICIENT_HISTORY, TrendDirection.NEUTRAL, null,
                        "1.0970"),
                timeframe("FOUR_HOURS", TimeframeStatus.MISSING, null, null)), dayAndWeek));
    }

    private static MarketReading.Timeframe timeframe(String interval, TimeframeStatus status, TrendDirection trend,
                                                     String atr, String... prices) {
        List<MarketReading.Level> above = new ArrayList<>();
        List<MarketReading.Level> below = new ArrayList<>();
        for (String price : prices) {
            BigDecimal value = new BigDecimal(price);
            BigDecimal distance = value.subtract(new BigDecimal("1.0999"));
            (distance.signum() > 0 ? above : below).add(new MarketReading.Level(
                    SwingType.HIGH, value, NOW, false, distance, null));
        }
        return new MarketReading.Timeframe(interval, status, 60, NOW, trend, null, null, null, null, null,
                atr == null ? null : new MarketReading.Atr(14, new BigDecimal(atr), BigDecimal.ONE, false),
                null, above, below, 0);
    }

    @Test
    void givesTheChancesFromTheSideThatClosesTheTrade() {
        // The bid is 1.0998 and the ask 1.1000: a purchase is closed at the bid, a sale at the ask.
        chances(List.of("0.0038", "0.0062", "0.0122"), 46, 30, 12);
        ChancesInFourHours buy = check(TradeDirection.LONG, EntryType.MARKET, null, "1.0960", "1.1060", "1.1120")
                .chancesInFourHours();
        assertThat(buy.stopLoss()).isEqualTo(46);
        assertThat(buy.targets()).containsExactly(new TargetChance(1, 30), new TargetChance(2, 12));
        assertThat(buy.entry()).isNull();
        assertThat(buy.missingReason()).isNull();
        assertThat(buy.startsAt()).isEqualTo(NOW);

        chances(List.of("0.0038", "0.0082"), 45, 20);
        assertThat(check(TradeDirection.SHORT, EntryType.MARKET, null, "1.1038", "1.0918").chancesInFourHours()
                .stopLoss()).isEqualTo(45);
    }

    @Test
    void givesOnlyTheChanceOfTheEntryOfALimitOrder() {
        chances(List.of("0.0030"), 55);
        ChancesInFourHours buy = check(TradeDirection.LONG, EntryType.LIMIT, "1.0970", "1.0940", "1.1030")
                .chancesInFourHours();
        assertThat(buy.entry()).isEqualTo(55);
        assertThat(buy.stopLoss()).isNull();
        assertThat(buy.targets()).isEmpty();

        chances(List.of("0.0042"), 40);
        assertThat(check(TradeDirection.SHORT, EntryType.LIMIT, "1.1040", "1.1070", "1.0980").chancesInFourHours()
                .entry()).isEqualTo(40);
    }

    @Test
    void aMissingForecastNeverStopsTheCheck() {
        when(forecasts.chances(any(), any())).thenThrow(
                new MarketReadingException("FORECAST_MARKET_CLOSES", "Closes", 409));
        TradeIdeaCheck check = check(TradeDirection.LONG, EntryType.MARKET, null, "1.0960", "1.1060");
        assertThat(check.chancesInFourHours().missingReason()).isEqualTo("FORECAST_MARKET_CLOSES");
        assertThat(check.chancesInFourHours().stopLoss()).isNull();
        assertThat(check.stopLoss().distance()).isEqualByComparingTo("0.0040");

        reset(forecasts);
        when(forecasts.chances(any(), any())).thenThrow(new IllegalStateException());
        assertThat(check(TradeDirection.LONG, EntryType.MARKET, null, "1.0960", "1.1060").chancesInFourHours()
                .missingReason()).isEqualTo("MARKET_READING_UNAVAILABLE");
    }

    private void chances(List<String> distances, Integer... values) {
        when(forecasts.chances(eq(MARKET), argThat(asked -> asked != null && asked.stream()
                .map(value -> value.setScale(4).toPlainString()).toList().equals(distances))))
                .thenReturn(new TouchChances(NOW, NOW.plusSeconds(14_400), List.of(values), new TouchChances.Record(
                        TouchChances.Status.NOT_VERIFIED_YET, 0, 100, List.of()), null));
    }
}
