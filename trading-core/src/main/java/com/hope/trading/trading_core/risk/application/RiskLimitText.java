package com.hope.trading.trading_core.risk.application;

import com.hope.trading.risk.domain.RiskRuleIds;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Optional;

/** The French names of the risk limits, and the sentence for a limit that is reached or exceeded (ADR-108). */
public final class RiskLimitText {
    private static final int DECIMALS = 2;

    private RiskLimitText() {
    }

    private record Limit(String name, String basis) {
    }

    private static final Map<String, Limit> LIMITS = Map.of(
            RiskRuleIds.MAX_POSITION_RISK, new Limit("Perte par position", "du solde"),
            RiskRuleIds.MAX_EXPOSURE, new Limit("Valeur totale des positions", "du capital"),
            RiskRuleIds.DAILY_DRAWDOWN, new Limit("Perte par jour", "du solde de début de journée"),
            RiskRuleIds.MAX_TOTAL_DRAWDOWN, new Limit("Perte totale", "du solde de départ"));

    /** The name the Accounts page shows, or the rule itself when it has none. */
    public static String name(String rule) {
        Limit limit = LIMITS.get(rule);
        return limit == null ? rule : limit.name();
    }

    /** Empty when the rule is unknown or its values are missing: nothing is invented. */
    static Optional<String> sentence(String rule, Map<String, BigDecimal> values) {
        Limit limit = rule == null ? null : LIMITS.get(rule);
        BigDecimal current = values.get("current");
        BigDecimal maximum = values.get("maximum");
        if (limit == null || current == null || maximum == null) return Optional.empty();
        return Optional.of(limit.name() + " : " + percent(rounded(current.movePointRight(2), maximum.movePointRight(2)))
                + " " + limit.basis() + ", limite " + percent(maximum.movePointRight(2))
                + (current.compareTo(maximum) == 0 ? " atteinte" : ""));
    }

    /** Rounds without ever moving the value to the other side of the limit, or onto it. */
    private static BigDecimal rounded(BigDecimal value, BigDecimal limit) {
        for (int decimals = DECIMALS; decimals < value.scale(); decimals++) {
            BigDecimal candidate = value.setScale(decimals, RoundingMode.HALF_UP);
            if (candidate.compareTo(limit) == value.compareTo(limit)) return candidate;
        }
        return value;
    }

    private static String percent(BigDecimal value) {
        String text = value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
        return text.replace('.', ',') + " %";
    }
}
