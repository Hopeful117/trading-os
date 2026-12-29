package com.hope.trading.market_intelligence.domain.tradeability;

import com.hope.trading.market_intelligence.domain.ContextSection;
import com.hope.trading.market_intelligence.domain.MarketIdentityContext;

import java.util.Locale;
import java.util.Set;

/** ADR-100: a Forex CFD is recognised by its product type and its two assets, never by its name. */
public final class ForexCfdMarket {
    private static final Set<String> FIAT_CURRENCIES = Set.of(
            "AUD", "CAD", "CHF", "CNH", "CZK", "DKK", "EUR", "GBP", "HKD", "HUF",
            "ILS", "JPY", "MXN", "NOK", "NZD", "PLN", "SEK", "SGD", "TRY", "USD", "ZAR");

    private ForexCfdMarket() {
    }

    public static boolean matches(ContextSection identity) {
        return identity != null && identity.payload() instanceof MarketIdentityContext market && matches(market);
    }

    public static boolean matches(MarketIdentityContext identity) {
        return identity != null
                && "CFD".equalsIgnoreCase(identity.productType())
                && FIAT_CURRENCIES.contains(normalize(identity.baseAsset()))
                && FIAT_CURRENCIES.contains(normalize(identity.quoteAsset()));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
