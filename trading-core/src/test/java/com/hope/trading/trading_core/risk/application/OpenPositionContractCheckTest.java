package com.hope.trading.trading_core.risk.application;

import com.hope.trading.trading_core.market_data.service.FinancialContractUnresolvedException;
import com.hope.trading.trading_core.market_data.service.InstrumentFinancialContractResolver;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.Trade;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider;
import com.hope.trading.trading_core.shared.domain.model.ContractResolutionIssue;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OpenPositionContractCheckTest {
    private final InstrumentFinancialContractResolver contracts = mock(InstrumentFinancialContractResolver.class);
    private final RiskFactsProvider.Position position = position();

    @Test
    void reportsTheIssueRecordedBySynchronizationEvenWhenAnOlderContractIsStored() {
        Account account = accountWith(Trade.builder().brokerPositionReference("p1")
                .productType(InstrumentProductType.CFD)
                .contractIssue(ContractResolutionIssue.MARKET_DATA_UNAVAILABLE).build());

        assertThat(OpenPositionContractCheck.firstIssue(List.of(position), account, contracts, true))
                .contains(ContractResolutionIssue.MARKET_DATA_UNAVAILABLE);
        verifyNoInteractions(contracts);
    }

    @Test
    void acceptsAPositionWhoseContractIsStored() {
        Account account = accountWith(Trade.builder().brokerPositionReference("p1")
                .productType(InstrumentProductType.CFD).build());

        assertThat(OpenPositionContractCheck.firstIssue(List.of(position), account, contracts, true)).isEmpty();
    }

    @Test
    void resolvesAPositionThatIsNotSynchronizedYet() {
        Account account = accountWith();
        assertThat(OpenPositionContractCheck.firstIssue(List.of(position), account, contracts, true))
                .contains(ContractResolutionIssue.MARKET_UNKNOWN);
        assertThat(OpenPositionContractCheck.firstIssue(List.of(position), account, contracts, false)).isEmpty();

        when(contracts.resolveIfCfd("ETH/USD")).thenThrow(new FinancialContractUnresolvedException(
                ContractResolutionIssue.MARKET_AMBIGUOUS, "ambiguous"));
        assertThat(OpenPositionContractCheck.firstIssue(List.of(position), account, contracts, false))
                .contains(ContractResolutionIssue.MARKET_AMBIGUOUS);
    }

    private static Account accountWith(Trade... trades) {
        Account account = Account.builder().build();
        account.getTrades().addAll(List.of(trades));
        return account;
    }

    private static RiskFactsProvider.Position position() {
        RiskFactsProvider.Position position = mock(RiskFactsProvider.Position.class);
        when(position.sourcePositionReference()).thenReturn("p1");
        when(position.instrument()).thenReturn("ETH/USD");
        return position;
    }
}
