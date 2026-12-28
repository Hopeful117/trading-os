package com.hope.trading.trading_core.market_data.service;

import com.hope.trading.trading_core.market_data.apiClient.MarketDataClient;
import com.hope.trading.trading_core.shared.domain.model.ContractResolutionIssue;
import com.hope.trading.trading_core.shared.domain.model.InstrumentFinancialContract;
import com.hope.trading.trading_core.market_data.dto.MarketResponse;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Resolves canonical financial metadata from the Market Data boundary. */
@Service
public class InstrumentFinancialContractResolver {
    private final MarketDataClient marketData;
    private final InstrumentFinancialContractMapper mapper;

    public InstrumentFinancialContractResolver(MarketDataClient marketData,
                                               InstrumentFinancialContractMapper mapper) {
        this.marketData = Objects.requireNonNull(marketData);
        this.mapper = Objects.requireNonNull(mapper);
    }

    public InstrumentFinancialContract resolve(String instrument) {
        return uniqueMarket(instrument)
                .map(mapper::fromMarket)
                .orElseThrow(() -> new IllegalStateException("financial contract market is unavailable"));
    }

    /**
     * Resolves the contract of the exact market a plan was created for. Several providers and
     * product types can share a symbol. Without a product identity, the symbol must be unique.
     */
    public InstrumentFinancialContract resolve(String instrument, String provider,
                                               InstrumentProductType productType) {
        if (provider == null || provider.isBlank() || productType == null) {
            return resolve(instrument);
        }
        if (instrument == null || instrument.isBlank()) {
            throw new IllegalArgumentException("instrument is required");
        }
        var matches = marketData.findAll().stream()
                .filter(market -> market != null && instrument.equalsIgnoreCase(market.getSymbol())
                        && market.getProvider() != null
                        && provider.equalsIgnoreCase(market.getProvider().name())
                        && market.getProductType() == productType)
                .toList();
        if (matches.size() != 1) {
            throw new IllegalStateException(matches.isEmpty()
                    ? "financial contract market is unavailable"
                    : "financial contract market identity is ambiguous");
        }
        return mapper.fromMarket(matches.getFirst());
    }

    public InstrumentFinancialContract resolveIfCfd(String instrument) {
        return resolveForInstrument(instrument).orElse(null);
    }

    public Optional<InstrumentFinancialContract> resolveForInstrument(String instrument) {
        return uniqueCfdMarket(instrument).map(market -> {
            try {
                return mapper.fromMarket(market);
            } catch (IllegalStateException | IllegalArgumentException incomplete) {
                throw new FinancialContractUnresolvedException(ContractResolutionIssue.CONTRACT_INCOMPLETE,
                        incomplete.getMessage(), incomplete);
            }
        });
    }

    private java.util.Optional<MarketResponse> uniqueMarket(String instrument) {
        if (instrument == null || instrument.isBlank()) {
            throw new IllegalArgumentException("instrument is required");
        }
        return marketData.findAll().stream()
                .filter(market -> market != null && instrument.equalsIgnoreCase(market.getSymbol()))
                .reduce((left, right) -> {
                    throw new IllegalStateException("financial contract market identity is ambiguous");
                })
                .or(() -> { throw new IllegalStateException("financial contract market is unavailable"); });
    }

    private Optional<MarketResponse> uniqueCfdMarket(String instrument) {
        if (instrument == null || instrument.isBlank()) {
            throw new IllegalArgumentException("instrument is required");
        }
        List<MarketResponse> markets;
        try {
            markets = marketData.findAll();
        } catch (RuntimeException unavailable) {
            throw new FinancialContractUnresolvedException(ContractResolutionIssue.MARKET_DATA_UNAVAILABLE,
                    "market catalogue is unavailable", unavailable);
        }
        var matches = markets.stream()
                .filter(market -> market != null && instrument.equalsIgnoreCase(market.getSymbol()))
                .toList();
        var cfdMatches = matches.stream()
                .filter(market -> market.getProductType() == InstrumentProductType.CFD)
                .toList();
        if (cfdMatches.size() > 1) {
            throw new FinancialContractUnresolvedException(ContractResolutionIssue.MARKET_AMBIGUOUS,
                    "financial contract market identity is ambiguous");
        }
        if (cfdMatches.size() == 1) {
            return Optional.of(cfdMatches.getFirst());
        }
        if (matches.size() == 1) {
            return Optional.empty();
        }
        if (matches.isEmpty()) {
            throw new FinancialContractUnresolvedException(ContractResolutionIssue.MARKET_UNKNOWN,
                    "financial contract market is unavailable");
        }
        throw new FinancialContractUnresolvedException(ContractResolutionIssue.MARKET_AMBIGUOUS,
                    "financial contract market identity is ambiguous");
    }
}
