package com.hope.trading.trading_core.market_data.service;

import com.hope.trading.trading_core.shared.domain.model.ContractResolutionIssue;
import com.hope.trading.trading_core.market_data.apiClient.MarketDataClient;
import com.hope.trading.trading_core.market_data.dto.MarketConstraints;
import com.hope.trading.trading_core.market_data.dto.MarketResponse;
import com.hope.trading.trading_core.market_data.helper.MarketProvider;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InstrumentFinancialContractResolverTest {
    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final InstrumentFinancialContractResolver resolver =
            new InstrumentFinancialContractResolver(marketData, new InstrumentFinancialContractMapper());

    @Test
    void resolvesCompleteCfdMetadataFromMarketData() {
        when(marketData.findAll()).thenReturn(List.of(MarketResponse.builder()
                .marketId(UUID.randomUUID()).symbol("EUR/USD").productType(InstrumentProductType.CFD)
                .baseAsset("EUR").quoteAsset("USD").quantityUnit("UNDERLYING_UNITS")
                .contractMultiplier(new BigDecimal("1"))
                .contractSourceId("market-data:eurusd").contractSourceVersion(3L)
                .contractObservedAt(Instant.parse("2026-10-31T12:00:00Z"))
                .marketConstraints(com.hope.trading.trading_core.market_data.dto.MarketConstraints.builder()
                        .minimumOrderSize(new BigDecimal("0.01"))
                        .orderStepSize(new BigDecimal("0.01"))
                        .quantityPrecision(2).pricePrecision(5).build())
                .build()));

        var contract = resolver.resolve("EUR/USD");

        assertThat(contract.productType()).isEqualTo(InstrumentProductType.CFD);
        assertThat(contract.contractMultiplier()).isEqualByComparingTo("1");
        assertThat(contract.provenance().sourceVersion()).isEqualTo(3L);
    }

    @Test
    void resolvesCfdWhenASeparateSpotMarketUsesTheSameCanonicalSymbol() {
        MarketResponse cfd = MarketResponse.builder()
                .marketId(UUID.randomUUID()).symbol("EUR/USD").productType(InstrumentProductType.CFD)
                .baseAsset("EUR").quoteAsset("USD").quantityUnit("UNDERLYING_UNITS")
                .contractMultiplier(BigDecimal.ONE).contractSourceId("market-data-contract:EUR/USD")
                .contractSourceVersion(1L).contractObservedAt(Instant.parse("2026-10-31T12:00:00Z"))
                .marketConstraints(MarketConstraints.builder().minimumOrderSize(new BigDecimal("0.01"))
                        .orderStepSize(new BigDecimal("0.01")).quantityPrecision(2).pricePrecision(5).build())
                .build();
        MarketResponse spot = MarketResponse.builder()
                .marketId(UUID.randomUUID()).symbol("EUR/USD").productType(InstrumentProductType.SPOT)
                .baseAsset("EUR").quoteAsset("USD").build();
        when(marketData.findAll()).thenReturn(List.of(cfd, spot));

        var contract = resolver.resolveIfCfd("EUR/USD");

        assertThat(contract).isNotNull();
        assertThat(contract.productType()).isEqualTo(InstrumentProductType.CFD);
        assertThat(contract.contractMultiplier()).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    void rejectsMultipleCfdMarketsEvenWhenSpotMarketAlsoExists() {
        MarketResponse first = MarketResponse.builder().symbol("EUR/USD").productType(InstrumentProductType.CFD).build();
        MarketResponse second = MarketResponse.builder().symbol("EUR/USD").productType(InstrumentProductType.CFD).build();
        MarketResponse spot = MarketResponse.builder().symbol("EUR/USD").productType(InstrumentProductType.SPOT).build();
        when(marketData.findAll()).thenReturn(List.of(first, second, spot));

        assertThatThrownBy(() -> resolver.resolveIfCfd("EUR/USD"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("financial contract market identity is ambiguous");
    }

    @Test
    void failsClosedWhenCfdMetadataIsIncomplete() {
        when(marketData.findAll()).thenReturn(List.of(MarketResponse.builder()
                .symbol("EUR/USD").productType(InstrumentProductType.CFD)
                .baseAsset("EUR").quoteAsset("USD").quantityUnit("UNDERLYING_UNITS")
                .marketConstraints(com.hope.trading.trading_core.market_data.dto.MarketConstraints.builder()
                        .minimumOrderSize(new BigDecimal("0.01"))
                        .orderStepSize(new BigDecimal("0.01"))
                        .quantityPrecision(2).pricePrecision(5).build())
                .build()));

        assertThatThrownBy(() -> resolver.resolve("EUR/USD"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("complete financial contract metadata");
    }

    @Test
    void failsClosedWhenMarketIdentityIsUnavailable() {
        when(marketData.findAll()).thenReturn(List.of());

        assertThatThrownBy(() -> resolver.resolveIfCfd("EUR/USD"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("financial contract market is unavailable");
    }

    @Test
    void returnsNoContractForAConfirmedNonCfdMarket() {
        when(marketData.findAll()).thenReturn(List.of(MarketResponse.builder()
                .symbol("XBT/USD").productType(InstrumentProductType.LINEAR_PERPETUAL)
                .baseAsset("XBT").quoteAsset("USD")
                .marketConstraints(com.hope.trading.trading_core.market_data.dto.MarketConstraints.builder()
                        .minimumOrderSize(new BigDecimal("1"))
                        .orderStepSize(new BigDecimal("1"))
                        .quantityPrecision(0).pricePrecision(2).build())
                .build()));

        assertThat(resolver.resolveIfCfd("XBT/USD")).isNull();
    }

    @Test
    void resolvesTheCTraderCfdAmongAllMarketsThatShareTheSymbol() {
        when(marketData.findAll()).thenReturn(List.of(
                market(MarketProvider.CTRADER, InstrumentProductType.SPOT, "obsolete"),
                market(MarketProvider.KRAKEN, InstrumentProductType.SPOT, "kraken-spot"),
                market(MarketProvider.KRAKEN, InstrumentProductType.LINEAR_PERPETUAL, "kraken-perpetual"),
                market(MarketProvider.CTRADER, InstrumentProductType.CFD, "ctrader-cfd")));

        var contract = resolver.resolve("EUR/USD", "CTRADER", InstrumentProductType.CFD);

        assertThat(contract.productType()).isEqualTo(InstrumentProductType.CFD);
        assertThat(contract.provenance().sourceId()).isEqualTo("ctrader-cfd");
        assertThatThrownBy(() -> resolver.resolve("EUR/USD", null, InstrumentProductType.CFD))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ambiguous");
    }

    @Test
    void failsClosedWhenTheExactMarketIsMissingOrDuplicated() {
        when(marketData.findAll()).thenReturn(List.of(
                market(MarketProvider.CTRADER, InstrumentProductType.SPOT, "obsolete")));
        assertThatThrownBy(() -> resolver.resolve("EUR/USD", "CTRADER", InstrumentProductType.CFD))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("unavailable");

        when(marketData.findAll()).thenReturn(List.of(
                market(MarketProvider.CTRADER, InstrumentProductType.CFD, "first"),
                market(MarketProvider.CTRADER, InstrumentProductType.CFD, "second")));
        assertThatThrownBy(() -> resolver.resolve("EUR/USD", "CTRADER", InstrumentProductType.CFD))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ambiguous");
    }

    private static MarketResponse market(MarketProvider provider, InstrumentProductType type, String sourceId) {
        return MarketResponse.builder().marketId(UUID.randomUUID()).provider(provider).symbol("EUR/USD")
                .productType(type).baseAsset("EUR").quoteAsset("USD").quantityUnit("UNDERLYING_UNITS")
                .contractMultiplier(BigDecimal.ONE).contractSourceId(sourceId).contractSourceVersion(1L)
                .contractObservedAt(Instant.parse("2026-12-27T12:00:00Z"))
                .marketConstraints(MarketConstraints.builder().minimumOrderSize(new BigDecimal("0.01"))
                        .orderStepSize(new BigDecimal("0.01")).quantityPrecision(2).pricePrecision(5).build())
                .build();
    }

    @Test
    void distinguishesWhyAPositionContractIsUnresolved() {
        MarketResponse cfd = MarketResponse.builder().symbol("EUR/USD")
                .productType(InstrumentProductType.CFD).build();

        when(marketData.findAll()).thenReturn(List.of());
        assertIssue(ContractResolutionIssue.MARKET_UNKNOWN);
        when(marketData.findAll()).thenReturn(List.of(cfd, cfd));
        assertIssue(ContractResolutionIssue.MARKET_AMBIGUOUS);
        when(marketData.findAll()).thenReturn(List.of(cfd));
        assertIssue(ContractResolutionIssue.CONTRACT_INCOMPLETE);
        when(marketData.findAll()).thenThrow(new RuntimeException("connection refused"));
        assertIssue(ContractResolutionIssue.MARKET_DATA_UNAVAILABLE);
    }

    private void assertIssue(ContractResolutionIssue expected) {
        assertThatThrownBy(() -> resolver.resolveIfCfd("EUR/USD"))
                .isInstanceOfSatisfying(FinancialContractUnresolvedException.class,
                        exception -> assertThat(exception.issue()).isEqualTo(expected));
    }
}
