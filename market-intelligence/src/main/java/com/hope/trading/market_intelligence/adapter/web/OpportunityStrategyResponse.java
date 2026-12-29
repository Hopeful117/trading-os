package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.strategy.domain.StrategyDefinition;
import com.hope.trading.market_intelligence.strategy.domain.StrategyMatch;

import java.util.UUID;

/** Strategy behind an opportunity. An unreadable state is UNKNOWN, never VALIDATED. */
public record OpportunityStrategyResponse(
        UUID strategyId, Integer version, String name, ValidationState validationStatus
) {
    public enum ValidationState { UNVALIDATED, VALIDATED, UNKNOWN }

    static OpportunityStrategyResponse unknown() {
        return new OpportunityStrategyResponse(null, null, null, ValidationState.UNKNOWN);
    }

    static OpportunityStrategyResponse unknown(StrategyMatch match) {
        return new OpportunityStrategyResponse(match.strategyId().value(), match.strategyVersion(),
                null, ValidationState.UNKNOWN);
    }

    static OpportunityStrategyResponse from(StrategyDefinition definition) {
        return new OpportunityStrategyResponse(definition.strategyId().value(), definition.version(),
                definition.name(), switch (definition.validationStatus()) {
                    case VALIDATED -> ValidationState.VALIDATED;
                    case UNVALIDATED -> ValidationState.UNVALIDATED;
                });
    }
}
