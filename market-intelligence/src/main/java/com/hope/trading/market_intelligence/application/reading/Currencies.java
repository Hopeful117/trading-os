package com.hope.trading.market_intelligence.application.reading;

import java.util.Currency;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** Tells a currency from a metal, an index or a crypto asset. */
public final class Currencies {
    /** The codes that start with X are metals, funds or tests, apart from a few regional currencies. */
    private static final Set<String> CODES = Currency.getAvailableCurrencies().stream()
            .map(Currency::getCurrencyCode)
            .filter(code -> !code.startsWith("X") || Set.of("XAF", "XCD", "XOF", "XPF").contains(code))
            .collect(Collectors.toUnmodifiableSet());

    private Currencies() { }

    public static boolean isCurrency(String code) {
        return CODES.contains(code);
    }

    public static String normalized(String asset) {
        return asset == null ? "" : asset.trim().toUpperCase(Locale.ROOT);
    }
}
