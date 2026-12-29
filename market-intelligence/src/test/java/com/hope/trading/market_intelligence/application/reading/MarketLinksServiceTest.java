package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.*;
import com.hope.trading.market_intelligence.application.reading.MarketLinks.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.*;
import com.hope.trading.market_intelligence.application.reading.MarketLinks.Period;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.function.IntToDoubleFunction;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class MarketLinksServiceTest {
    /** A Wednesday. The daily candles open at 22:00 UTC the evening before. */
    private static final Instant NOW = Instant.parse("2027-01-13T10:00:00Z");
    private static final Instant LAST_OPEN = Instant.parse("2027-01-11T22:00:00Z");

    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final MarketReadingService readings = mock(MarketReadingService.class);
    private final DailyCandles daily = mock(DailyCandles.class);
    private final Map<UUID, MarketPriceSnapshotResponse> prices = new HashMap<>();
    private final List<MarketResponse> catalogue = new ArrayList<>();
    private final MarketLinksService service = service(Duration.ofSeconds(20));

    @BeforeEach
    void setUp() {
        when(marketData.findMarketsByIds(anyList())).thenAnswer(call -> catalogue.stream()
                .filter(market -> call.<List<UUID>>getArgument(0).contains(market.marketId())).toList());
        when(readings.prices(any(), any())).thenReturn(prices);
    }

    @Test
    void ranksTheCurrenciesAsCalculatedByHand() {
        // The euro gains 2 % against the dollar, and the yen loses 1 %. On this scale: euro 2, dollar 0, yen -1.
        UUID euro = market("EUR", "USD", 70, day -> 1.10, 1.10 * 1.02);
        UUID yen = market("USD", "JPY", 70, day -> 150, 150 / 0.99);

        Ranking ranking = service.read(List.of(euro, yen)).currencies();

        assertThat(ranking.problem()).isNull();
        assertThat(ranking.until()).isEqualTo(PeriodEnd.NOW);
        assertThat(ranking.pricesFrom()).isEqualTo(NOW);
        assertThat(ranking.periods()).extracting(Period::days).containsExactly(1, 5, 20);
        // Euro: 1.02 / sqrt(1 x 0.99). Dollar: 1 / sqrt(1.02 x 0.99). Yen: 0.99 / sqrt(1.02 x 1).
        assertThat(ranking.periods()).allSatisfy(period -> assertThat(period.currencies())
                .extracting(CurrencyChange::currency, value -> value.changePercent().toPlainString())
                .containsExactly(tuple("EUR", "2.51"), tuple("USD", "-0.49"), tuple("JPY", "-1.98")));
    }

    @Test
    void putsAFallingDollarLastAndTheOthersEqual() {
        UUID euro = market("EUR", "USD", 70, day -> 1.10, 1.10 * 1.01);
        UUID pound = market("GBP", "USD", 70, day -> 1.30, 1.30 * 1.01);
        UUID yen = market("USD", "JPY", 70, day -> 150, 150 / 1.01);

        List<CurrencyChange> day = service.read(List.of(euro, pound, yen)).currencies().periods().getFirst().currencies();

        assertThat(day).extracting(CurrencyChange::currency).containsExactly("EUR", "GBP", "JPY", "USD");
        assertThat(day.subList(0, 3)).extracting(CurrencyChange::changePercent).containsOnly(new BigDecimal("0.33"));
        assertThat(day.getLast().changePercent()).isEqualByComparingTo("-0.99");
    }

    @Test
    void measuresEachPeriodFromItsOwnClose() {
        // One percent more each day: the current day, five days and twenty days ending with the price of now.
        UUID euro = market("EUR", "USD", 70, day -> Math.pow(1.01, day), Math.pow(1.01, 70));
        UUID pound = market("GBP", "USD", 70, day -> 1.30, 1.30);

        List<Period> periods = service.read(List.of(euro, pound)).currencies().periods();

        // Two flat currencies are the others: the change is the one of the pair.
        assertThat(periods).extracting(period -> period.currencies().getFirst().changePercent().toPlainString())
                .containsExactly("1.00", "5.10", "22.02");
        assertThat(periods).extracting(Period::sinceCloseOf).startsWith(LocalDate.parse("2027-01-12"),
                LocalDate.parse("2027-01-08"));
    }

    @Test
    void stopsAtTheLastFinishedDayWhenOneMarketHasNoRecentPrice() {
        UUID euro = market("EUR", "USD", 70, day -> Math.pow(1.01, day), 99);
        UUID pound = market("GBP", "USD", 70, day -> 1.30, 1.30);
        prices.put(pound, price(pound, 1.30, LAST_OPEN));

        Ranking ranking = service.read(List.of(euro, pound)).currencies();

        assertThat(ranking.until()).isEqualTo(PeriodEnd.LAST_FINISHED_DAY);
        assertThat(ranking.pricesFrom()).isNull();
        assertThat(ranking.periods()).extracting(period -> period.currencies().getFirst().changePercent().toPlainString())
                .containsExactly("1.00", "5.10", "22.02");
        assertThat(ranking.periods().getFirst().sinceCloseOf()).isEqualTo(LocalDate.parse("2027-01-11"));
    }

    @Test
    void leavesOutWhatIsNotACurrencyAgainstTheDollar() {
        UUID euro = market("EUR", "USD", 70, day -> 1.10, 1.10);
        UUID cross = market("EUR", "GBP", 70, day -> 0.85, 0.85);
        UUID gold = market("XAU", "USD", 70, day -> 2600, 2600);
        UUID index = market("US30", "USD", 70, day -> 44000, 44000);
        UUID again = market("EUR", "USD", "KRAKEN", 70, day -> 1.10, 1.10);

        MarketLinks links = service.read(List.of(euro, cross, gold, index, again));

        assertThat(links.currencies().problem()).isEqualTo(RankingProblem.NOT_ENOUGH_CURRENCIES);
        assertThat(links.currencies().periods()).isEmpty();
        assertThat(links.currencies().marketsUsed()).containsExactly("EUR/USD (CTRADER)");
        assertThat(links.currencies().marketsLeftOut()).extracting(LeftOut::market, LeftOut::reason).containsExactly(
                tuple("EUR/GBP", LeftOutReason.NO_DOLLAR_IN_THE_PAIR), tuple("XAU/USD", LeftOutReason.NOT_A_CURRENCY_PAIR),
                tuple("US30/USD", LeftOutReason.NOT_A_CURRENCY_PAIR),
                tuple("EUR/USD (KRAKEN)", LeftOutReason.CURRENCY_ALREADY_READ));
        // Flat prices have no link, and the answer says so.
        assertThat(links.notCalculated()).hasSize(10)
                .allSatisfy(value -> assertThat(value.reason()).isEqualTo(NotLinkedReason.NO_MOVE));
    }

    @Test
    void findsMarketsThatMoveTogetherOrOpposite() {
        UUID euro = market("EUR", "USD", 70, MarketLinksServiceTest::zigzag, 1);
        UUID same = market("GBP", "USD", 70, day -> 2 * zigzag(day), 1);
        UUID opposite = market("USD", "CHF", 70, day -> 1 / zigzag(day), 1);
        // Changes every second day: half of its moves follow the first market, half go against it.
        UUID unrelated = market("US30", "USD", 70, day -> day / 2 % 2 == 0 ? 100 : 101, 100);

        List<Link> links = service.read(List.of(unrelated, euro, same, opposite)).links();

        assertThat(links).extracting(Link::first, Link::second, value -> value.value().toPlainString(), Link::linked)
                .startsWith(tuple("EUR/USD", "GBP/USD", "1.00", true), tuple("EUR/USD", "USD/CHF", "-1.00", true),
                        tuple("GBP/USD", "USD/CHF", "-1.00", true));
        assertThat(links).hasSize(6).allSatisfy(link -> assertThat(link.days()).isEqualTo(60));
        assertThat(links.subList(3, 6)).allSatisfy(link -> {
            assertThat(link.linked()).isFalse();
            assertThat(link.value().abs()).isLessThan(new BigDecimal("0.1"));
        });
    }

    @Test
    void comparesOnlyTheCommonDays() {
        UUID euro = market("EUR", "USD", 70, MarketLinksServiceTest::zigzag, 1);
        UUID index = market("GER40", "EUR", 70, MarketLinksServiceTest::zigzag, 1);
        List<OhlcResponse> withHolidays = new ArrayList<>(daily.finished(index));
        withHolidays.subList(20, 40).clear();
        when(daily.finished(index)).thenReturn(withHolidays);
        assertThat(service.read(List.of(euro, index)).links()).singleElement()
                .satisfies(link -> assertThat(link.days()).isEqualTo(49));

        withHolidays.subList(0, 10).clear();
        MarketLinks links = service.read(List.of(euro, index));
        assertThat(links.links()).isEmpty();
        assertThat(links.notCalculated()).containsExactly(
                new NotLinked("EUR/USD", "GER40/EUR", 39, NotLinkedReason.NOT_ENOUGH_COMMON_DAYS));
    }

    @Test
    void saysThatTheRankingHasNotEnoughDays() {
        UUID euro = market("EUR", "USD", 19, day -> 1.10, 1.10);
        UUID pound = market("GBP", "USD", 70, day -> 1.30, 1.30);
        assertThat(service.read(List.of(euro, pound)).currencies().problem()).isEqualTo(RankingProblem.NOT_ENOUGH_DAYS);
    }

    @Test
    void returnsTheOtherMarketsWhenSomeCannotBeRead() {
        UUID euro = market("EUR", "USD", 70, MarketLinksServiceTest::zigzag, 1);
        UUID pound = market("GBP", "USD", 70, MarketLinksServiceTest::zigzag, 1);
        UUID failing = market("AUD", "USD", 70, day -> 1, 1);
        UUID empty = market("NZD", "USD", 0, day -> 1, 1);
        UUID old = market("USD", "CAD", 70, day -> 1, 1);
        UUID unknown = UUID.randomUUID();
        when(daily.finished(failing)).thenThrow(new IllegalStateException("down"));
        List<OhlcResponse> values = daily.finished(old);
        when(daily.finished(old)).thenReturn(values.subList(0, 60));

        MarketLinks links = service.read(List.of(euro, failing, empty, old, unknown, pound));

        assertThat(links.markets()).extracting(MarketLinks.Market::name).containsExactly("EUR/USD", "GBP/USD");
        assertThat(links.links()).hasSize(1);
        assertThat(links.currencies().problem()).isNull();
        assertThat(links.notRead()).containsExactly(
                new NotRead(failing, "AUD/USD", NotReadReason.CANDLES_UNAVAILABLE),
                new NotRead(empty, "NZD/USD", NotReadReason.CANDLES_UNAVAILABLE),
                new NotRead(old, "USD/CAD", NotReadReason.OLD_DATA),
                new NotRead(unknown, null, NotReadReason.UNKNOWN_MARKET));
    }

    @Test
    void answersInTimeWithTheMarketsAlreadyRead() {
        UUID euro = market("EUR", "USD", 70, day -> 1, 1);
        UUID slow = market("GBP", "USD", 70, day -> 1, 1);
        CountDownLatch release = new CountDownLatch(1);
        when(daily.finished(slow)).thenAnswer(call -> {
            release.await();
            return List.of();
        });
        MarketLinks links = service(Duration.ofMillis(500)).read(List.of(euro, slow));
        release.countDown();
        assertThat(links.markets()).hasSize(1);
        assertThat(links.notRead()).containsExactly(new NotRead(slow, "GBP/USD", NotReadReason.TIME_LIMIT));
    }

    @Test
    void refusesAWrongNumberOfMarketsAndExplainsAnUnavailableCatalogue() {
        UUID one = UUID.randomUUID();
        for (List<UUID> wrong : List.of(List.of(one, one), java.util.stream.Stream.generate(UUID::randomUUID).limit(11).toList())) {
            assertThatThrownBy(() -> service.read(wrong)).isInstanceOf(IllegalArgumentException.class);
        }
        when(marketData.findMarketsByIds(anyList())).thenThrow(new IllegalStateException("down"));
        assertThatThrownBy(() -> service.read(List.of(one, UUID.randomUUID())))
                .isInstanceOfSatisfying(MarketReadingException.class, refusal -> assertThat(refusal.status()).isEqualTo(503));
    }

    @Test
    void linksOneMarketWithTheOthersByIdentifier() {
        UUID euro = market("EUR", "USD", 70, MarketLinksServiceTest::zigzag, 1);
        UUID sameName = market("EUR", "USD", 70, MarketLinksServiceTest::zigzag, 1);
        UUID opposite = market("USD", "CHF", 70, day -> 1 / zigzag(day), 1);
        UUID flat = market("AUD", "USD", 70, day -> 1, 1);
        UUID empty = market("NZD", "USD", 0, day -> 1, 1);
        UUID unknown = UUID.randomUUID();

        LinksToMarket links = service.readLinksTo(euro, List.of(sameName, euro, opposite, flat, empty, unknown));

        assertThat(links.linkedFrom()).isEqualByComparingTo("0.7");
        assertThat(links.links()).containsExactly(
                new LinksToMarket.LinkTo(sameName, new BigDecimal("1.00"), 60, true, null, null),
                new LinksToMarket.LinkTo(opposite, new BigDecimal("-1.00"), 60, true, null, null),
                LinksToMarket.LinkTo.missing(flat, "NO_MOVE", null),
                LinksToMarket.LinkTo.missing(empty, "CANDLES_UNAVAILABLE", empty),
                LinksToMarket.LinkTo.missing(unknown, "UNKNOWN_MARKET", unknown));
        verifyNoInteractions(readings);
    }

    @Test
    void namesTheMarketOfTheIdeaWhenItCannotBeRead() {
        UUID empty = market("NZD", "USD", 0, day -> 1, 1);
        UUID euro = market("EUR", "USD", 70, MarketLinksServiceTest::zigzag, 1);

        assertThat(service.readLinksTo(empty, List.of(euro)).links())
                .containsExactly(LinksToMarket.LinkTo.missing(euro, "CANDLES_UNAVAILABLE", empty));
        for (List<UUID> wrong : List.of(List.of(empty),
                java.util.stream.Stream.generate(UUID::randomUUID).limit(10).toList())) {
            assertThatThrownBy(() -> service.readLinksTo(empty, wrong)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void separatesTwoProductsOfTheSameProvider() {
        UUID cfd = market("EUR", "USD", 70, day -> zigzag(day), 1.01);
        UUID spot = market("EUR", "USD", 70, day -> zigzag(day), 1.01);
        catalogue.replaceAll(value -> value.marketId().equals(spot) ? new MarketResponse(spot, value.provider(),
                value.symbol(), value.baseAsset(), value.quoteAsset(), "SPOT", null) : value);

        assertThat(service.read(List.of(cfd, spot)).markets()).extracting(MarketLinks.Market::name)
                .containsExactly("EUR/USD (CTRADER, CFD)", "EUR/USD (CTRADER, SPOT)");
    }

    private MarketLinksService service(Duration limit) {
        return new MarketLinksService(marketData, readings, daily, Clock.fixed(NOW, ZoneOffset.UTC), limit);
    }

    private static double zigzag(int day) {
        return day % 2 == 0 ? 1.00 : 1.01;
    }

    private UUID market(String base, String quote, int days, IntToDoubleFunction close, double now) {
        return market(base, quote, "CTRADER", days, close, now);
    }

    private UUID market(String base, String quote, String provider, int days, IntToDoubleFunction close, double now) {
        UUID marketId = UUID.randomUUID();
        catalogue.add(new MarketResponse(marketId, provider, base + "/" + quote, base, quote, "CFD", null));
        List<OhlcResponse> candles = new ArrayList<>();
        for (int day = 0; day < days; day++) {
            Instant open = LAST_OPEN.minus(Duration.ofDays(days - 1L - day));
            BigDecimal value = new BigDecimal(close.applyAsDouble(day), MathContext.DECIMAL64);
            candles.add(new OhlcResponse(marketId, provider, base + "/" + quote, "ONE_DAY", open,
                    open.plus(Duration.ofDays(1)), value, value, value, value, null, null, null, true, open));
        }
        when(daily.finished(marketId)).thenReturn(candles);
        prices.put(marketId, price(marketId, now, NOW));
        return marketId;
    }

    private static MarketPriceSnapshotResponse price(UUID marketId, double value, Instant at) {
        BigDecimal price = new BigDecimal(value, MathContext.DECIMAL64);
        BigDecimal half = new BigDecimal("0.0001");
        return new MarketPriceSnapshotResponse(marketId, null, null, price.subtract(half), price.add(half), true, at,
                "AVAILABLE", null, null, at);
    }
}
