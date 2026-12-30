package com.hope.trading.trading_core.shared.domain.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The last price the trader accepts for an entry at market (ADR-116): the lowest one for a sale, the
 * highest one for a purchase. It is an additional condition and never replaces a risk rule.
 */
public final class EntryPriceLimit {
    /** Reason of an order refused because the price passed the limit. */
    public static final String EXCEEDED = "ENTRY_PRICE_LIMIT_EXCEEDED";

    private EntryPriceLimit() {
    }

    /** The code of the first problem of a new plan's limit, or empty. */
    public static Optional<String> problem(BigDecimal limit, boolean market, boolean buying,
                                           BigDecimal referencePrice, List<BigDecimal> targets) {
        if (limit == null) return Optional.empty();
        if (!market) return Optional.of("ENTRY_PRICE_LIMIT_ONLY_AT_MARKET");
        if (limit.signum() <= 0 || exceeded(limit, buying, referencePrice)) {
            return Optional.of("ENTRY_PRICE_LIMIT_ALREADY_PASSED");
        }
        // At the target, nothing is left to gain.
        boolean beforeTargets = targets.stream()
                .allMatch(target -> buying ? limit.compareTo(target) < 0 : limit.compareTo(target) > 0);
        return beforeTargets ? Optional.empty() : Optional.of("ENTRY_PRICE_LIMIT_BEYOND_TARGET");
    }

    /** A price equal to the limit is accepted. */
    public static boolean exceeded(BigDecimal limit, boolean buying, BigDecimal price) {
        return buying ? price.compareTo(limit) > 0 : price.compareTo(limit) < 0;
    }

    public static Map<String, BigDecimal> values(BigDecimal limit, BigDecimal price) {
        return Map.of("price", price, "limit", limit);
    }

    /** One French sentence with both prices. Empty for another reason or without its values. */
    public static Optional<String> sentence(String code, Map<String, BigDecimal> values) {
        BigDecimal price = values.get("price");
        BigDecimal limit = values.get("limit");
        if (!EXCEEDED.equals(code) || price == null || limit == null) return Optional.empty();
        return Optional.of(price.compareTo(limit) > 0
                ? "Le prix d’achat (" + text(price) + ") est au-dessus de votre limite (" + text(limit) + ")."
                : "Le prix de vente (" + text(price) + ") est au-dessous de votre limite (" + text(limit) + ").");
    }

    private static String text(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
