package com.hope.trading.market_data.service;

import com.hope.trading.market_data.dto.UsualSpreadResponse;
import com.hope.trading.market_data.helper.InstrumentProductType;
import com.hope.trading.market_data.helper.MarketProvider;
import com.hope.trading.market_data.helper.TradingStatus;
import com.hope.trading.market_data.model.HourlySpread;
import com.hope.trading.market_data.model.HourlySpread.Quote;
import com.hope.trading.market_data.model.Market;
import com.hope.trading.market_data.model.MarketConstraints;
import com.hope.trading.market_data.model.MarketState;
import com.hope.trading.market_data.model.PriceObservation;
import com.hope.trading.market_data.repository.HourlySpreadRepository;
import com.hope.trading.market_data.repository.MarketRepository;
import com.hope.trading.market_data.repository.PriceObservationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class HourlySpreadServiceTest {
    /** Tuesday at 17:00 in New York, the daily pause, in winter. */
    private static final Instant PAUSE = Instant.parse("2026-12-29T22:00:00Z");
    private static final BigDecimal BID = new BigDecimal("1.34000");

    @Autowired
    private HourlySpreadRepository spreads;
    @Autowired
    private PriceObservationRepository prices;
    @Autowired
    private MarketRepository markets;

    @Test
    void countsEachSpreadForTheTimeItStayedValid() {
        HourlySpread spread = HourlySpread.measure(PAUSE, List.of(
                quote(PAUSE.minusSeconds(30), "0.00010"),
                quote(PAUSE.plusSeconds(10), "0.00040"),
                // No price for a long time: the wide spread counts for one minute only.
                quote(PAUSE.plusSeconds(20), "0.00200"),
                quote(PAUSE.plusSeconds(3590), "0.00010"))).orElseThrow();

        // 10 s at 1, 10 s at 4, 60 s at 20 and 10 s at 1 pip.
        assertThat(spread.average()).isEqualByComparingTo("0.001400000000000000");
        assertThat(spread.maximum()).isEqualByComparingTo("0.00200");
        assertThat(spread.measuredMinutes()).isEqualTo(2);
    }

    @Test
    void leavesOutAPriceWithoutItsTwoSides() {
        assertThat(HourlySpread.measure(PAUSE, List.of(new Quote(PAUSE, BID, null), new Quote(PAUSE, null, BID),
                quote(PAUSE.plusSeconds(5), "-0.00010")))).isEmpty();
        assertThat(HourlySpread.measure(PAUSE, List.of())).isEmpty();
    }

    @Test
    void givesTheUsualSpreadOfEachHourOfTheDay() {
        UUID market = market(MarketProvider.CTRADER);
        hour(market, PAUSE.minus(Duration.ofDays(2)).minus(Duration.ofDays(5)), "0.00300");
        hour(market, PAUSE.minus(Duration.ofDays(1)), "0.00100");
        hour(market, PAUSE, "0.00160");
        hour(market, PAUSE.plus(Duration.ofHours(1)), "0.00020");
        // Friday evening, and an hour with too few prices.
        hour(market, Instant.parse("2026-12-25T22:00:00Z"), "0.09000");
        price(market, PAUSE.plus(Duration.ofHours(2)), "0.09000");
        HourlySpreadService service = service(PAUSE.plus(Duration.ofHours(4)));

        assertThat(service.measureFinishedHours()).isEqualTo(6);
        assertThat(service.measureFinishedHours()).as("each hour is read once").isZero();

        UsualSpreadResponse usual = service.usual(market);
        assertThat(usual.timeZone()).isEqualTo("America/New_York");
        assertThat(usual.hours()).extracting(UsualSpreadResponse.Hour::hour).containsExactly(17, 18);
        UsualSpreadResponse.Hour pause = usual.hours().getFirst();
        assertThat(pause.days()).isEqualTo(3);
        assertThat(pause.averageSpread()).isEqualByComparingTo("0.00160");
        assertThat(pause.usualMaximumSpread()).isEqualByComparingTo("0.00160");
        assertThat(pause.largestSpread()).isEqualByComparingTo("0.00300");
    }

    @Test
    void waitsForTheEndOfTheHourAndLeavesOutTheOtherProviders() {
        UUID market = market(MarketProvider.CTRADER);
        hour(market, PAUSE, "0.00160");
        hour(market(MarketProvider.KRAKEN), PAUSE, "0.00160");

        assertThat(service(PAUSE.plus(Duration.ofMinutes(62))).measureFinishedHours()).isZero();
        assertThat(service(PAUSE.plus(Duration.ofMinutes(65))).measureFinishedHours()).isEqualTo(1);
        assertThat(service(PAUSE).usual(UUID.randomUUID()).hours()).isEmpty();
    }

    @Test
    void continuesTheNextTimeWhenThereAreManyHours() {
        UUID market = market(MarketProvider.CTRADER);
        for (int hour = 0; hour < HourlySpreadService.HOURS_PER_RUN + 7; hour++) {
            price(market, PAUSE.minus(Duration.ofHours(hour)), "0.00010");
        }
        HourlySpreadService service = service(PAUSE.plus(Duration.ofHours(2)));

        assertThat(service.measureFinishedHours()).isEqualTo(HourlySpreadService.HOURS_PER_RUN);
        assertThat(service.measureFinishedHours()).isEqualTo(7);
    }

    private HourlySpreadService service(Instant now) {
        prices.flush();
        return new HourlySpreadService(spreads, Clock.fixed(now, ZoneOffset.UTC));
    }

    private void hour(UUID market, Instant start, String spread) {
        List<PriceObservation> hour = new ArrayList<>();
        for (int minute = 0; minute < 60; minute++) hour.add(observation(market, start.plusSeconds(60L * minute), spread));
        prices.saveAll(hour);
    }

    private void price(UUID market, Instant at, String spread) {
        prices.save(observation(market, at, spread));
    }

    private static PriceObservation observation(UUID market, Instant at, String spread) {
        return new PriceObservation(UUID.randomUUID(), market, MarketProvider.CTRADER, "GBP/USD", "GBP", "USD",
                BID, BID.add(new BigDecimal(spread)), null, at, at);
    }

    private static Quote quote(Instant at, String spread) {
        return new Quote(at, BID, BID.add(new BigDecimal(spread)));
    }

    private UUID market(MarketProvider provider) {
        return markets.saveAndFlush(Market.builder().provider(provider).symbol("GBP/USD " + UUID.randomUUID())
                .providerSymbol("GBPUSD " + UUID.randomUUID()).baseAsset("GBP").quoteAsset("USD")
                .productType(InstrumentProductType.CFD).marketConstraints(MarketConstraints.builder().build())
                .marketState(MarketState.builder().tradingStatus(TradingStatus.OPEN).tradable(true)
                        .lastUpdated(PAUSE).build()).build()).getMarketId();
    }
}
