package com.hope.trading.trading_core.shared.domain.model;

/** Why the financial contract of an open position could not be established. */
public enum ContractResolutionIssue {
    MARKET_UNKNOWN,
    MARKET_AMBIGUOUS,
    CONTRACT_INCOMPLETE,
    MARKET_DATA_UNAVAILABLE;

    /** Reason code reported when risk is refused because of this issue. */
    public String riskReasonCode() {
        return "POSITION_CONTRACT_" + name();
    }
}
