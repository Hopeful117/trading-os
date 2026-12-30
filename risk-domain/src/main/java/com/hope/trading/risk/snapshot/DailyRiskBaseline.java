package com.hope.trading.risk.snapshot;

import com.hope.trading.risk.domain.Money;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable, externally established reference for resettable daily risk. The loss of the day is counted from
 * {@code referenceBalance}; the limit is a ratio of {@code limitBasis}, usually the same amount.
 */
public record DailyRiskBaseline(Money referenceBalance, Instant effectiveAt,
                                String source, Map<String, String> provenance, Money limitBasis) {
    public DailyRiskBaseline(Money referenceBalance, Instant effectiveAt,
                             String source, Map<String, String> provenance) {
        this(referenceBalance, effectiveAt, source, provenance, referenceBalance);
    }

    public DailyRiskBaseline {
        Objects.requireNonNull(limitBasis);
        Objects.requireNonNull(referenceBalance);
        Objects.requireNonNull(effectiveAt);
        source = Objects.requireNonNull(source).trim();
        if (source.isEmpty()) throw new IllegalArgumentException("baseline source is required");
        provenance = Map.copyOf(Objects.requireNonNull(provenance));
        if (referenceBalance.amount().signum() <= 0) {
            throw new IllegalArgumentException("baseline balance must be positive");
        }
        if (limitBasis.amount().signum() <= 0 || !limitBasis.currency().equals(referenceBalance.currency())) {
            throw new IllegalArgumentException("baseline limit basis must be positive and share its currency");
        }
    }
}
