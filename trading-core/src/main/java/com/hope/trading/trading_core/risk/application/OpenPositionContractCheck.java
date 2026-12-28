package com.hope.trading.trading_core.risk.application;

import com.hope.trading.trading_core.market_data.service.FinancialContractUnresolvedException;
import com.hope.trading.trading_core.market_data.service.InstrumentFinancialContractResolver;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.Trade;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider;
import com.hope.trading.trading_core.shared.domain.model.ContractResolutionIssue;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;

import java.util.List;
import java.util.Optional;

/** Finds the first open broker position whose financial contract is not established. */
public final class OpenPositionContractCheck {
    private OpenPositionContractCheck() { }

    /** @param cfdOnly the broker trades CFDs only, so another product sharing the symbol is not the market */
    public static Optional<ContractResolutionIssue> firstIssue(List<RiskFactsProvider.Position> positions,
                                                               Account account,
                                                               InstrumentFinancialContractResolver contracts,
                                                               boolean cfdOnly) {
        if (positions == null) return Optional.empty();
        return positions.stream()
                .map(position -> issue(position, account, contracts, cfdOnly))
                .flatMap(Optional::stream)
                .findFirst();
    }

    private static Optional<ContractResolutionIssue> issue(RiskFactsProvider.Position position, Account account,
                                                           InstrumentFinancialContractResolver contracts,
                                                           boolean cfdOnly) {
        Trade trade = matchingTrade(position, account);
        if (trade != null && trade.getContractIssue() != null) return Optional.of(trade.getContractIssue());
        if (trade != null && trade.getProductType() != null) return Optional.empty();
        if (contracts == null) return Optional.empty();
        try {
            return contracts.resolveIfCfd(position.instrument()) == null && cfdOnly
                    ? Optional.of(ContractResolutionIssue.MARKET_UNKNOWN) : Optional.empty();
        } catch (FinancialContractUnresolvedException unresolved) {
            return Optional.of(unresolved.issue());
        }
    }

    private static Trade matchingTrade(RiskFactsProvider.Position position, Account account) {
        if (account == null || account.getTrades() == null || position.sourcePositionReference() == null) return null;
        return account.getTrades().stream()
                .filter(trade -> trade != null
                        && position.sourcePositionReference().equals(trade.getBrokerPositionReference()))
                .findFirst().orElse(null);
    }
}
