package com.hope.trading.market_intelligence.application.pipeline;

import com.hope.trading.market_intelligence.adapter.marketdata.MarketDataClient;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketPriceSnapshotRequest;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketPriceSnapshotResponse;
import com.hope.trading.market_intelligence.adapter.marketdata.MarketResponse;
import com.hope.trading.market_intelligence.application.tradeplan.TradePlanTestFixtures;
import com.hope.trading.market_intelligence.domain.tradeplan.TradePlanId;
import com.hope.trading.market_intelligence.domain.tradeplan.TradePlanStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpportunityTradePlanGenerationServiceTest {
    private MarketDataClient marketData;
    private OpportunityTradePlanGenerationService service;
    private TradePlanTestFixtures.Environment environment;

    @BeforeEach
    void setUp() {
        marketData = mock(MarketDataClient.class);
        environment = TradePlanTestFixtures.environment();
        service = new OpportunityTradePlanGenerationService(
                environment.opportunities(), environment.contexts(), marketData,
                environment.service(), environment.plans(),
                Clock.fixed(TradePlanTestFixtures.NOW, ZoneOffset.UTC),
                Duration.ofSeconds(30));
        when(marketData.findAllMarkets())
                .thenReturn(List.of(market(environment.opportunity().marketId().orElseThrow(), "BTC/EUR")));
        when(marketData.findPriceSnapshots(any(MarketPriceSnapshotRequest.class)))
                .thenReturn(List.of(freshPrice()));
    }

    private MarketResponse market(UUID marketId, String symbol) {
        return new MarketResponse(marketId, "KRAKEN", symbol, "BTC", "EUR", "SPOT",
                new MarketResponse.MarketStateResponse("OPEN", true, "",
                        TradePlanTestFixtures.NOW));
    }

    private MarketPriceSnapshotResponse freshPrice() {
        return new MarketPriceSnapshotResponse(
                UUID.randomUUID(), "BTC/EUR", null,
                BigDecimal.valueOf(99), BigDecimal.valueOf(101), true,
                TradePlanTestFixtures.NOW, "FRESH",
                UUID.randomUUID().toString(), 7L, TradePlanTestFixtures.NOW);
    }

    private OpportunityTradePlanGenerationService.GenerationResponse generate() {
        var context = TradePlanTestFixtures.context(
                UUID.randomUUID(), 1, environment.owner(),
                environment.context().tradingAccountId());
        var latest = environment.opportunities().findLatest(environment.opportunity().id()).orElseThrow();
        return service.generate(
                latest.id().value(),
                environment.owner(),
                latest.version().value(),
                context.tradingAccountId(),
                context);
    }

    @Test
    void generatesProposedPlanForActiveOpportunity() {
        var response = generate();

        var plan = environment.plans()
                .findLatest(new TradePlanId(response.tradePlanId()))
                .orElseThrow();
        assertThat(plan.status()).isEqualTo(TradePlanStatus.PROPOSED);
        assertThat(response.tradePlanVersion()).isEqualTo(plan.version().value());
    }

    @Test
    void selectsAskPriceForLongOpportunity() {
        var response = generate();

        var plan = environment.plans()
                .findLatest(new TradePlanId(response.tradePlanId()))
                .orElseThrow();
        assertThat(plan.execution().entry().price()).isEqualByComparingTo(BigDecimal.valueOf(101));
    }

    @Test
    void reusesLatestPlanForOpportunityRegardlessOfStatus() {
        var first = generate();
        var plan = environment.plans().findLatest(new TradePlanId(first.tradePlanId())).orElseThrow();
        environment.service().transition(plan.id(), TradePlanStatus.ACCEPTED, environment.owner());

        var second = generate();

        assertThat(second.tradePlanId()).isEqualTo(first.tradePlanId());
        assertThat(second.tradePlanVersion()).isEqualTo(2);
    }

    @Test
    void rejectsUnknownOrNonActiveOpportunity() {
        var unknownOpportunity = catchThrowable(() -> service.generate(
                UUID.randomUUID(), environment.owner(), 1,
                environment.context().tradingAccountId(), environment.context()));
        assertThat(unknownOpportunity)
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(x -> org.assertj.core.api.Assertions.assertThat(String.valueOf(((ResponseStatusException) x).getReason()))
                        .contains("OPPORTUNITY_NOT_ELIGIBLE"));
    }

    @Test
    void rejectsInstrumentWithoutMarketCatalogueEntry() {
        when(marketData.findAllMarkets())
                .thenReturn(List.of(market(UUID.randomUUID(), "ETH/EUR")));

        var missingMarket = catchThrowable(this::generate);
        assertThat(missingMarket)
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(x -> org.assertj.core.api.Assertions.assertThat(String.valueOf(((ResponseStatusException) x).getReason()))
                        .contains("MARKET_NOT_FOUND"));
    }

    @Test
    void rejectsStaleMarketPrice() {
        when(marketData.findPriceSnapshots(any(MarketPriceSnapshotRequest.class)))
                .thenReturn(List.of(new MarketPriceSnapshotResponse(
                        UUID.randomUUID(), "BTC/EUR", null,
                        BigDecimal.valueOf(99), BigDecimal.valueOf(101), true,
                        TradePlanTestFixtures.NOW.minusSeconds(60), "FRESH",
                        UUID.randomUUID().toString(), 7L, TradePlanTestFixtures.NOW)));

        assertThatThrownBy(this::generate)
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(x -> org.assertj.core.api.Assertions.assertThat(String.valueOf(((ResponseStatusException) x).getReason()))
                        .contains("MARKET_PRICE_STALE"));
    }

    @Test
    void rejectsForeignPlanningContext() {
        var context = TradePlanTestFixtures.context(UUID.randomUUID(), 1, environment.owner());
        var foreignContext = catchThrowable(() -> service.generate(
                environment.opportunity().id().value(), UUID.randomUUID(),
                environment.opportunity().version().value(), context.tradingAccountId(), context));
        assertThat(foreignContext)
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(x -> org.assertj.core.api.Assertions.assertThat(String.valueOf(((ResponseStatusException) x).getReason()))
                .contains("PLANNING_CONTEXT_FORBIDDEN"));
    }

    @Test
    void rejectsOpportunityOwnedByAnotherAccount() {
        var context = TradePlanTestFixtures.context(UUID.randomUUID(), 1, environment.owner());

        var opportunityId = environment.opportunity().id().value();
        var ownerId = environment.owner();
        var version = environment.opportunity().version().value();
        var accountId = context.tradingAccountId();
        var thrown = catchThrowable(() -> service.generate(opportunityId, ownerId, version, accountId, context));
        assertThat(thrown)
                .isInstanceOf(ResponseStatusException.class)
                .extracting(x -> String.valueOf(((ResponseStatusException) x).getReason()))
                .asString()
                .contains("OPPORTUNITY_ACCOUNT_MISMATCH");
    }

    @Test
    void rejectsAccountlessOpportunity() {
        environment.opportunities().append(
                TradePlanTestFixtures.accountlessNextVersion(environment.opportunity()));

        assertThatThrownBy(this::generate)
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(x -> assertThat(String.valueOf(((ResponseStatusException) x).getReason()))
                        .contains("OPPORTUNITY_ACCOUNT_MISMATCH"));
    }
}
