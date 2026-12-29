package com.hope.trading.market_data.ctrader.authentication;

import com.hope.trading.market_data.ctrader.authentication.CTraderMarketDataProperties.ContractReference;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Reads the settings that hold one market or one contract in a single text (Story 0279). A wrong text stops the
 * start with its reason: a contract that is silently ignored or half read would be worse.
 */
final class CTraderMarketSettings {
    private static final String MARKET_FORMAT = "name on the account|MARKET/CURRENCY|product type";
    private static final String CONTRACT_FORMAT = "account|DEMO or LIVE|name on the account|MARKET/CURRENCY|"
            + "product type|multiplier|version|date of acceptance|ACCEPTED";

    private CTraderMarketSettings() {
    }

    /** Adds the markets to both maps. A market replaces an older setting of the same Trading OS name. */
    static void addMarkets(List<String> settings, Map<String, String> mappings, Map<String, String> productTypes) {
        Map<String, String> added = new HashMap<>();
        for (String setting : settings) {
            if (setting == null || setting.isBlank()) continue;
            String[] parts = parts(setting);
            require(parts.length == 2 || parts.length == 3, setting, MARKET_FORMAT);
            String name = parts[0];
            String market = parts[1];
            require(!name.isEmpty() && isMarket(market), setting, MARKET_FORMAT);
            if (added.containsKey(name) || added.containsValue(market)) {
                throw new IllegalArgumentException("Duplicate cTrader market setting: " + setting);
            }
            mappings.entrySet().removeIf(entry -> market.equals(entry.getValue()));
            added.put(name, market);
            mappings.put(name, market);
            // Without a product type, the market is known but stays off (ADR-081).
            productTypes.put(name, parts.length == 3 ? parts[2] : "");
        }
    }

    static List<ContractReference> contracts(List<String> settings) {
        return settings.stream().filter(setting -> setting != null && !setting.isBlank())
                .map(CTraderMarketSettings::contract).toList();
    }

    private static ContractReference contract(String setting) {
        String[] parts = parts(setting);
        require(parts.length == 9 && Arrays.stream(parts).noneMatch(String::isEmpty) && isMarket(parts[3])
                && "ACCEPTED".equals(parts[8]), setting, CONTRACT_FORMAT);
        ContractReference reference = read(setting, () -> new ContractReference("CTRADER", Long.parseLong(parts[0]),
                CTraderEnvironment.valueOf(parts[1]), parts[2], parts[3], parts[4], "UNDERLYING_UNITS",
                new BigDecimal(parts[5]), "market-data-contract:" + parts[3], Long.parseLong(parts[6]),
                LocalDate.parse(parts[7]).atStartOfDay(ZoneOffset.UTC).toInstant(), null, parts[8]));
        require(reference.accountExternalId() > 0 && reference.contractMultiplier().signum() > 0
                && reference.sourceVersion() > 0, setting, CONTRACT_FORMAT);
        return reference;
    }

    private static ContractReference read(String setting, Supplier<ContractReference> reader) {
        try {
            return reader.get();
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(message(setting, CONTRACT_FORMAT), exception);
        }
    }

    private static String[] parts(String setting) {
        return Arrays.stream(setting.split("\\|", -1)).map(String::trim).toArray(String[]::new);
    }

    private static boolean isMarket(String value) {
        return value.matches("[A-Z0-9]+/[A-Z]{3}");
    }

    private static void require(boolean valid, String setting, String format) {
        if (!valid) throw new IllegalArgumentException(message(setting, format));
    }

    private static String message(String setting, String format) {
        return "Invalid cTrader setting \"" + setting + "\", expected: " + format;
    }
}
