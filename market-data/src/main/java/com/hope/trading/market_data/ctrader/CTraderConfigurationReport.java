package com.hope.trading.market_data.ctrader;

import com.hope.trading.market_data.ctrader.CTraderOpenApiClient.CTraderSymbol;
import com.hope.trading.market_data.model.Market;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** One line for each configured cTrader market, so that a wrong name is never silent (Story 0279). */
final class CTraderConfigurationReport {
    private static final int MAX_SIMILAR = 10;

    private CTraderConfigurationReport() {
    }

    static List<String> of(Map<String, String> mappings, List<CTraderSymbol> symbols, List<Market> markets) {
        return mappings.entrySet().stream().filter(entry -> !entry.getValue().isBlank())
                .sorted(Map.Entry.comparingByValue())
                .map(entry -> "market=" + entry.getValue() + " providerSymbol=" + entry.getKey() + " state="
                        + state(entry.getKey(), entry.getValue(), symbols, markets))
                .toList();
    }

    private static String state(String name, String canonical, List<CTraderSymbol> symbols, List<Market> markets) {
        Optional<CTraderSymbol> symbol = symbols.stream().filter(value -> name.equals(value.name())).findFirst();
        if (symbol.isEmpty()) {
            return "NAME_NOT_FOUND similarNames=" + similar(canonical, symbols);
        }
        String id = Long.toString(symbol.get().id());
        return markets.stream().filter(market -> id.equals(market.getProviderSymbol())).findFirst()
                .map(market -> market.getContractMultiplier() == null ? "READ_ONLY_WITHOUT_CONTRACT" : "READY")
                .orElse("OFF_NOT_CLASSIFIED_OR_REJECTED");
    }

    /** Names with the same letters, or, for an index, with the same number: US100 also finds NAS100. */
    private static List<String> similar(String canonical, List<CTraderSymbol> symbols) {
        String[] assets = canonical.split("/", 2);
        String number = assets[0].replaceAll("[^0-9]", "");
        String wanted = number.isEmpty() ? canonical.replace("/", "") : number;
        return symbols.stream().map(CTraderSymbol::name)
                .filter(value -> value.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT).contains(wanted))
                .sorted().limit(MAX_SIMILAR).toList();
    }
}
