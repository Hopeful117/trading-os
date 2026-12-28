package com.hope.trading.trading_core.market_data.service;

import com.hope.trading.trading_core.shared.domain.model.ContractResolutionIssue;

/** The financial contract of an instrument could not be established. No default value replaces it. */
public class FinancialContractUnresolvedException extends IllegalStateException {
    private final ContractResolutionIssue issue;

    public FinancialContractUnresolvedException(ContractResolutionIssue issue, String message) {
        this(issue, message, null);
    }

    public FinancialContractUnresolvedException(ContractResolutionIssue issue, String message, Throwable cause) {
        super(message, cause);
        this.issue = issue;
    }

    public ContractResolutionIssue issue() {
        return issue;
    }
}
