package com.hope.trading.market_intelligence.application.reading;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hope.trading.market_intelligence.adapter.marketdata.*;
import com.hope.trading.market_intelligence.application.capability.MarketStructureExtractor;
import com.hope.trading.market_intelligence.application.reading.MarketReading.*;
import com.hope.trading.market_intelligence.domain.AnalysisExecutionMode;
import com.hope.trading.market_intelligence.domain.IntelligenceAnalysisRequest;
import com.hope.trading.market_intelligence.domain.marketstructure.MarketStructureResult;
import com.hope.trading.market_intelligence.domain.trendcontext.*;
import com.hope.trading.market_intelligence.domain.tradeplan.EntryType;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MarketReadingServiceTest {
    private static final UUID MARKET = UUID.fromString("11111111-1111-4111-8111-111111111111");
    /** A Tuesday: the candles before it cross a weekend. */
    private static final Instant NOW = Instant.parse("2026-12-29T14:05:00Z");

    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final MutableClock clock = new MutableClock(NOW);
    private final TrendContextProfile profile = profile();
    private MarketReadingService readings;

    @BeforeEach
    void setUp() {
        when(marketData.findOhlc(any(), any(), anyInt())).thenAnswer(call -> candles(
                call.getArgument(1), call.getArgument(2), clock.instant()));
        price("1.07010", "1.07014", NOW.minusSeconds(2));
        readings = new MarketReadingService(
                new MarketReadingCandles(new LiveOhlcEvidenceSource(marketData), profile, clock),
                marketData, new TrendContextInputMapper(), new TrendContextEngine(), profile, clock);
    }

    @Test
    void readsThreeTimeframesAcrossAWeekend() {
        MarketReading reading = readings.read(MARKET);

        assertThat(reading.symbol()).isEqualTo("EUR/USD");
        assertThat(reading.timeframes()).extracting(Timeframe::interval)
                .containsExactly("FOUR_HOURS", "ONE_HOUR", "FIFTEEN_MINUTES");
        assertThat(reading.timeframes()).allSatisfy(value -> {
            assertThat(value.status()).isEqualTo(TimeframeStatus.AVAILABLE);
            assertThat(value.average()).isNotNull();
            assertThat(value.atr()).isNotNull();
            assertThat(value.lastHighs()).isNotNull();
            assertThat(value.levelsAbove().size() + value.levelsBelow().size()).isPositive();
        });
        assertThat(candles("ONE_HOUR", 60, NOW)).extracting(value -> value.openTime().atZone(ZoneOffset.UTC).getDayOfWeek())
                .doesNotContain(DayOfWeek.SATURDAY).contains(DayOfWeek.FRIDAY, DayOfWeek.MONDAY);
    }

    @Test
    void givesTheSameTrendLevelsAndAtrAsAScan() {
        var section = new TrendContextRoleHistoryContextContributor(
                marketData, new TrendContextInputMapper(), profile, clock)
                .contribute(new IntelligenceAnalysisRequest(
                        UUID.randomUUID(), MARKET, AnalysisExecutionMode.ACTIVE, "scan"));
        var history = (TrendContextRoleHistory) section.payload();
        var input = new TrendContextInputMapper().map(history.responsesByRole(), profile,
                history.assessmentAt(), history.cutOffAt(), history.ruleVersion());
        Map<TrendContextRole, MarketStructureResult> structures = new EnumMap<>(TrendContextRole.class);
        input.roleSeries().forEach((role, series) ->
                structures.put(role, MarketStructureExtractor.extract(input, series)));
        TrendContextAssessment scan = new TrendContextEngine().assess(input, structures);

        MarketReading reading = readings.read(MARKET);

        assertThat(reading.alignment()).isEqualTo(scan.alignment());
        for (int index = 0; index < 3; index++) {
            Timeframe actual = reading.timeframes().get(index);
            TrendContextTimeframeAssessment expected = scan.timeframes().get(TrendContextRole.values()[index]);
            assertThat(actual.direction()).isEqualTo(expected.direction());
            assertThat(actual.regime()).isEqualTo(expected.regime());
            assertThat(actual.phase()).isEqualTo(expected.phase());
            assertThat(actual.atr().value())
                    .isEqualByComparingTo(expected.atr().current().setScale(6, RoundingMode.HALF_UP));
            assertThat(actual.average().value())
                    .isEqualByComparingTo(expected.ema().current().setScale(6, RoundingMode.HALF_UP));
            assertThat(expected.levels()).extracting(StructuralLevel::price)
                    .containsAll(levels(actual).stream().map(Level::price).toList());
            assertThat(levels(actual).size() + actual.fartherLevelsNotShown()).isEqualTo(expected.levels().size());
        }
    }

    @Test
    void givesTheDistanceOfEachLevelInPriceAndInAtr() {
        MarketReading reading = readings.read(MARKET);

        BigDecimal reference = reading.referencePrice().price();
        assertThat(reference).isEqualByComparingTo("1.07012");
        assertThat(reading.referencePrice().source()).isEqualTo(PriceSource.MIDDLE_OF_BID_AND_ASK);
        assertThat(reading.referencePrice().ageSeconds()).isEqualTo(2);
        assertThat(reading.timeframes()).anySatisfy(value -> assertThat(value.levelsAbove()).isNotEmpty());
        assertThat(reading.timeframes()).anySatisfy(value -> assertThat(value.levelsBelow()).isNotEmpty());
        for (Timeframe timeframe : reading.timeframes()) {
            assertThat(timeframe.levelsAbove()).allSatisfy(level ->
                    assertThat(level.price()).isGreaterThanOrEqualTo(reference));
            assertThat(timeframe.levelsBelow()).allSatisfy(level -> {
                assertThat(level.price()).isLessThan(reference);
                assertThat(level.distance()).isNegative();
            });
            assertThat(levels(timeframe)).allSatisfy(level -> {
                assertThat(reference.add(level.distance())).isEqualByComparingTo(level.price());
                assertThat(level.distanceInAtr().doubleValue()).isCloseTo(
                        level.distance().doubleValue() / timeframe.atr().value().doubleValue(),
                        org.assertj.core.data.Offset.offset(0.03));
            });
        }
    }

    @Test
    void usesTheLastFinishedCandleWithoutARecentPrice() {
        price("1.05000", "1.05002", NOW.minus(Duration.ofHours(3)));
        assertCandlePrice(readings.read(MARKET).referencePrice());

        doThrow(new IllegalStateException("down")).when(marketData).findPriceSnapshots(any());
        assertCandlePrice(readings.read(MARKET).referencePrice());
    }

    @Test
    void marksAMissingOrFailedTimeframeAndKeepsTheOthers() {
        doReturn(List.of()).when(marketData).findOhlc(eq(MARKET), eq("FOUR_HOURS"), anyInt());
        doThrow(new IllegalStateException("down")).when(marketData).findOhlc(eq(MARKET), eq("FIFTEEN_MINUTES"), anyInt());

        MarketReading reading = readings.read(MARKET);

        assertThat(reading.timeframes()).extracting(Timeframe::status).containsExactly(
                TimeframeStatus.MISSING, TimeframeStatus.AVAILABLE, TimeframeStatus.UNAVAILABLE);
        assertThat(reading.timeframes().getFirst().direction()).isNull();
        assertThat(reading.timeframes().getFirst().atr()).isNull();
        assertThat(reading.timeframes().get(1).atr()).isNotNull();
    }

    @Test
    void marksOldAndTooFewCandles() {
        doReturn(candles("ONE_HOUR", 60, NOW.minus(Duration.ofHours(5))))
                .when(marketData).findOhlc(eq(MARKET), eq("ONE_HOUR"), anyInt());
        doReturn(candles("FIFTEEN_MINUTES", 20, NOW))
                .when(marketData).findOhlc(eq(MARKET), eq("FIFTEEN_MINUTES"), anyInt());

        MarketReading reading = readings.read(MARKET);

        assertThat(reading.timeframes()).extracting(Timeframe::status).containsExactly(
                TimeframeStatus.AVAILABLE, TimeframeStatus.STALE, TimeframeStatus.INSUFFICIENT_HISTORY);
        assertThat(reading.timeframes().get(2).average()).isNull();
        assertThat(reading.timeframes().get(2).atr()).isNull();
    }

    @Test
    void refusesInsteadOfReturningAnEmptyReading() {
        doThrow(new IllegalStateException("down")).when(marketData).findOhlc(any(), any(), anyInt());

        assertThatThrownBy(() -> readings.read(MARKET)).isInstanceOfSatisfying(MarketReadingException.class,
                refusal -> assertThat(refusal.code()).isEqualTo("MARKET_READING_UNAVAILABLE"));
    }

    @Test
    void refusesAnUnknownMarketWithoutAskingForCandles() {
        when(marketData.findPriceSnapshots(any())).thenReturn(List.of(new MarketPriceSnapshotResponse(
                MARKET, null, null, null, null, false, null, "UNKNOWN_MARKET", null, null, NOW)));

        assertThatThrownBy(() -> readings.read(MARKET)).isInstanceOfSatisfying(MarketReadingException.class,
                refusal -> assertThat(refusal.status()).isEqualTo(404));
        verify(marketData, never()).findOhlc(any(), any(), anyInt());
    }

    @Test
    void asksForTheCandlesAgainOnlyAfterTheNextFifteenMinuteClose() {
        readings.read(MARKET);
        clock.now = Instant.parse("2026-12-29T14:14:59Z");
        readings.read(MARKET);
        verify(marketData, times(4)).findOhlc(any(), any(), anyInt());

        clock.now = Instant.parse("2026-12-29T14:15:00Z");
        readings.read(MARKET);
        verify(marketData, times(8)).findOhlc(any(), any(), anyInt());
    }

    @Test
    void asksAgainAfterAMinuteWhenTheLastCandleIsNotPublishedYet() {
        clock.now = Instant.parse("2026-12-29T14:15:02Z");
        doReturn(candles("FIFTEEN_MINUTES", 60, NOW))
                .when(marketData).findOhlc(eq(MARKET), eq("FIFTEEN_MINUTES"), anyInt());
        readings.read(MARKET);
        clock.now = Instant.parse("2026-12-29T14:16:00Z");
        readings.read(MARKET);

        verify(marketData, times(8)).findOhlc(any(), any(), anyInt());
    }

    @Test
    void addsTheDayAndTheWeekToTheThreeAnswers() {
        MarketReading reading = readings.read(MARKET);
        DayAndWeek day = reading.dayAndWeek();
        assertThat(day.previousDay().start()).isEqualTo(Instant.parse("2026-12-28T00:00:00Z"));
        assertThat(day.usualDailyRange()).isPositive();
        verify(marketData, times(1)).findOhlc(MARKET, "ONE_DAY", 20);

        TradeIdeaCheck idea = new TradeIdeaService(readings, new SpreadAheadService(marketData, clock),
                mock(com.hope.trading.market_intelligence.application.forecast.RangeForecastService.class)).check(new TradeIdea(MARKET, TradeDirection.LONG,
                EntryType.MARKET, null, new BigDecimal("1.0"), List.of(new BigDecimal("1.2"))));
        assertThat(idea.dayAndWeek().usualDailyRange()).isEqualTo(day.usualDailyRange());
        assertThat(idea.dayAndWeek().beforeStop().size() + idea.dayAndWeek().beforeTargets().size()).isEqualTo(4);
    }

    @Test
    void keepsTheRestOfTheReadingWithoutDailyCandles() {
        MarketReading complete = readings.read(MARKET);
        doThrow(new IllegalStateException("down")).when(marketData).findOhlc(eq(MARKET), eq("ONE_DAY"), anyInt());
        clock.now = NOW.plus(Duration.ofMinutes(9));
        assertThat(readings.read(MARKET).dayAndWeek().previousDay()).as("still kept").isNotNull();

        MarketReading without = new MarketReadingService(
                new MarketReadingCandles(new LiveOhlcEvidenceSource(marketData), profile, clock), marketData,
                new TrendContextInputMapper(), new TrendContextEngine(), profile, clock).read(MARKET);

        assertThat(without.dayAndWeek()).isEqualTo(DayAndWeek.without(TimeframeStatus.UNAVAILABLE));
        assertThat(without.timeframes()).isEqualTo(complete.timeframes());
        assertThat(without.alignment()).isEqualTo(complete.alignment());
    }

    @Test
    void doesNotKeepAFailedRead() {
        doThrow(new IllegalStateException("down")).doReturn(candles("FIFTEEN_MINUTES", 60, NOW))
                .when(marketData).findOhlc(eq(MARKET), eq("FIFTEEN_MINUTES"), anyInt());

        assertThat(readings.read(MARKET).timeframes().getLast().status()).isEqualTo(TimeframeStatus.UNAVAILABLE);
        assertThat(readings.read(MARKET).timeframes().getLast().status()).isEqualTo(TimeframeStatus.AVAILABLE);
    }

    @Test
    void anIdeaIsCheckedAgainstEveryLevelWithTheSameCandles() {
        MarketReading reading = readings.read(MARKET);
        // Prices beyond every level, so that each one is on a side of the idea.
        TradeIdeaCheck check = new TradeIdeaService(readings, new SpreadAheadService(marketData, clock),
                mock(com.hope.trading.market_intelligence.application.forecast.RangeForecastService.class)).check(new TradeIdea(MARKET, TradeDirection.LONG,
                EntryType.LIMIT, new BigDecimal("1.07014"), new BigDecimal("1.0"), List.of(new BigDecimal("1.2"))));

        int hidden = 0;
        for (int index = 0; index < 3; index++) {
            Timeframe shown = reading.timeframes().get(index);
            TradeIdeaCheck.Timeframe checked = check.timeframes().get(index);
            List<BigDecimal> prices = new ArrayList<>(checked.levelsBeforeStop().stream()
                    .map(TradeIdeaCheck.Level::price).toList());
            prices.addAll(checked.levelsBeforeTargets().stream().map(value -> value.level().price()).toList());
            assertThat(prices).containsAll(levels(shown).stream().map(Level::price).toList())
                    .hasSize(levels(shown).size() + shown.fartherLevelsNotShown());
            assertThat(checked.atr()).isEqualTo(shown.atr());
            hidden += shown.fartherLevelsNotShown();
        }
        assertThat(hidden).as("the reading hides some levels").isPositive();
        verify(marketData, times(4)).findOhlc(any(), any(), anyInt());
    }

    @Test
    void aComparisonUsesTheSameFactsAndCandlesAndStaysShort() throws Exception {
        List<UUID> markets = java.util.stream.Stream.generate(UUID::randomUUID).limit(10).toList();
        when(marketData.findPriceSnapshots(any())).thenAnswer(call -> ((MarketPriceSnapshotRequest) call.getArgument(0))
                .marketIds().stream().map(id -> new MarketPriceSnapshotResponse(id, "EUR/USD", null,
                        new BigDecimal("1.07010"), new BigDecimal("1.07014"), true, NOW, "FRESH", null, null, NOW))
                .toList());
        MarketComparisonService comparisons = new MarketComparisonService(readings, profile, clock);

        MarketComparison comparison = comparisons.compare(markets);

        assertThat(comparison.notRead()).isEmpty();
        verify(marketData, times(1)).findPriceSnapshots(any());
        verify(marketData, times(40)).findOhlc(any(), any(), anyInt());
        List<MarketComparison.Market> compared = new ArrayList<>(comparison.withSituation());
        compared.addAll(comparison.withoutSituation());
        MarketReading reading = readings.read(markets.getFirst());
        assertThat(compared.getFirst().price().value()).isEqualByComparingTo(reading.referencePrice().price());
        assertThat(compared.getFirst().trends()).extracting(MarketComparison.Trend::direction)
                .containsExactlyElementsOf(reading.timeframes().stream().map(Timeframe::direction).toList());
        comparisons.compare(markets);
        verify(marketData, times(40)).findOhlc(any(), any(), anyInt());
        String json = new ObjectMapper().registerModule(new JavaTimeModule()).writeValueAsString(comparison);
        assertThat(json.length()).isLessThan(18_000);
    }

    /** The first real trial showed a break of six days before, with a price far on the other side (PR 365). */
    @ParameterizedTest
    @CsvSource({"CONFIRMED_BULLISH_BREAK,1.1001,1.0999", "CONFIRMED_BEARISH_BREAK,1.0999,1.1001"})
    void aBreakIsTakenBackByAnyLaterCloseOnTheOtherSide(BreakStatus status, String beyond, String back) {
        assertThat(takenBack(status, back, beyond, beyond, beyond, beyond)).as("before the break").isFalse();
        assertThat(takenBack(status, back, beyond, beyond, beyond, beyond, back)).as("long after").isTrue();
        assertThat(takenBack(status, back, beyond, beyond, beyond, beyond, back, beyond)).isTrue();
        assertThat(takenBack(status, back, beyond, "1.1000")).as("on the level").isTrue();
    }

    @Test
    void anUnconfirmedBreakIsNotTakenBack() {
        assertThat(takenBack(BreakStatus.UNCONFIRMED_BULLISH_BREAK, "1.0999", "1.0999", "1.0999")).isFalse();
        assertThat(MarketReadingService.structureBreak(StructuralBreak.none(), List.of())).isNull();
    }

    /** The second close is the one of the break. */
    private static boolean takenBack(BreakStatus status, String... closes) {
        List<TrendContextCandle> candles = new ArrayList<>();
        for (String close : closes) {
            Instant open = NOW.plus(Duration.ofHours(4L * candles.size()));
            BigDecimal price = new BigDecimal(close);
            candles.add(new TrendContextCandle("CTRADER", "XAU/USD", "FOUR_HOURS", open, open.plus(Duration.ofHours(4)),
                    price, price, price, price, null, true, false, "candle" + candles.size(), open, open));
        }
        return MarketReadingService.structureBreak(new StructuralBreak(status, new BigDecimal("1.1000"),
                candles.get(1), null, 2, null, null), candles).reclaimed();
    }

    @Test
    void staysShortAndWithoutInternalReferences() throws Exception {
        String json = new ObjectMapper().registerModule(new JavaTimeModule())
                .writeValueAsString(readings.read(MARKET));

        assertThat(json).doesNotContainIgnoringCase("fingerprint").doesNotContain("sourceId");
        assertThat(json.length()).isLessThan(9_500);
    }

    private static void assertCandlePrice(ReferencePrice price) {
        assertThat(price.source()).isEqualTo(PriceSource.LAST_CLOSED_CANDLE);
        assertThat(price.observedAt()).isEqualTo(Instant.parse("2026-12-29T14:00:00Z"));
        assertThat(price.ageSeconds()).isEqualTo(300);
        assertThat(price.bid()).isNull();
    }

    private static List<Level> levels(Timeframe timeframe) {
        List<Level> levels = new ArrayList<>(timeframe.levelsAbove());
        levels.addAll(timeframe.levelsBelow());
        return levels;
    }

    private void price(String bid, String ask, Instant at) {
        when(marketData.findPriceSnapshots(any())).thenReturn(List.of(new MarketPriceSnapshotResponse(
                MARKET, "EUR/USD", null, new BigDecimal(bid), new BigDecimal(ask), true, at, "FRESH", null, null, at)));
    }

    /** The last finished candles before a time, on the forex week, in waves around 1.07. */
    private static List<OhlcResponse> candles(String interval, int count, Instant before) {
        Duration step = switch (interval) {
            case "FOUR_HOURS" -> Duration.ofHours(4);
            case "ONE_HOUR" -> Duration.ofHours(1);
            case "ONE_DAY" -> Duration.ofDays(1);
            default -> Duration.ofMinutes(15);
        };
        long seconds = step.toSeconds();
        Instant close = Instant.ofEpochSecond(before.getEpochSecond() / seconds * seconds);
        LinkedList<OhlcResponse> values = new LinkedList<>();
        while (values.size() < count) {
            Instant open = close.minus(step);
            DayOfWeek day = open.atZone(ZoneOffset.UTC).getDayOfWeek();
            if (day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY) {
                long slot = open.getEpochSecond() / seconds;
                BigDecimal from = wave(slot);
                BigDecimal to = wave(slot + 1);
                // Two candles share the top of a wave: their wicks differ, as on a real chart.
                BigDecimal wick = BigDecimal.valueOf(10 + Math.floorMod(slot, 3) * 3, 5);
                values.addFirst(new OhlcResponse(MARKET, "CTRADER", "EUR/USD", interval, open, close,
                        from, from.max(to).add(wick),
                        from.min(to).subtract(wick), to, BigDecimal.TEN, null, null,
                        true, close, false, interval + open, close));
            }
            close = open;
        }
        return values;
    }

    private static BigDecimal wave(long slot) {
        double value = 1.07 + 0.004 * Math.sin(slot * 2 * Math.PI / 11) + 0.002 * Math.sin(slot * 2 * Math.PI / 47);
        return BigDecimal.valueOf(value).setScale(5, RoundingMode.HALF_UP);
    }

    static TrendContextProfile profile() {
        Map<TrendContextRole, TrendContextRoleDefinition> roles = new EnumMap<>(TrendContextRole.class);
        roles.put(TrendContextRole.BIAS, new TrendContextRoleDefinition(
                TrendContextRole.BIAS, "FOUR_HOURS", Duration.ofHours(4), true, 60, 60));
        roles.put(TrendContextRole.SETUP, new TrendContextRoleDefinition(
                TrendContextRole.SETUP, "ONE_HOUR", Duration.ofHours(1), true, 60, 60));
        roles.put(TrendContextRole.TRIGGER, new TrendContextRoleDefinition(
                TrendContextRole.TRIGGER, "FIFTEEN_MINUTES", Duration.ofMinutes(15), false, 60, 60));
        return TrendContextProfile.conservativeSwingV1(roles);
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) { this.now = now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
