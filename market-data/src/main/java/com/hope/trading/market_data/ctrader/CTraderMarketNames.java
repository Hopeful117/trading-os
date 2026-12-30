package com.hope.trading.market_data.ctrader;

import com.hope.trading.market_data.ctrader.CTraderAddedMarkets.AddedMarket;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The cTrader markets that Trading OS reads: those of the settings, then those added by the trader. The settings win,
 * except for a market that they only name without a product type: it is off, so the choice of the trader replaces it.
 *
 * @param symbols      Trading OS name, by name on the account
 * @param productTypes product type, by name on the account
 */
record CTraderMarketNames(Map<String, String> symbols, Map<String, String> productTypes,
                          Predicate<String> hasContract) {
    static CTraderMarketNames of(Map<String, String> settingSymbols, Map<String, String> settingTypes,
                                 Predicate<String> hasContract, List<AddedMarket> added) {
        CTraderMarketNames settings = new CTraderMarketNames(settingSymbols, settingTypes, hasContract);
        Map<String, String> symbols = new HashMap<>(settingSymbols);
        Map<String, String> types = new HashMap<>(settingTypes);
        for (AddedMarket market : added) {
            if (settings.isOn(market.providerName(), market.symbol())) continue;
            symbols.values().removeIf(market.symbol()::equals);
            symbols.put(market.providerName(), market.symbol());
            types.put(market.providerName(), market.productType().name());
        }
        return new CTraderMarketNames(symbols, types, hasContract);
    }

    /** True when a market that is on already has one of these two names. */
    boolean isOn(String providerName, String symbol) {
        return symbols.entrySet().stream()
                .filter(entry -> !entry.getValue().isBlank())
                .filter(entry -> entry.getKey().equals(providerName) || entry.getValue().equals(symbol))
                .anyMatch(entry -> !productTypes.getOrDefault(entry.getKey(), "").isBlank()
                        || hasContract.test(entry.getKey()));
    }
}
