package com.hope.trading.trading_core.controller;

import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.exception.EntityNotFoundException;
import com.hope.trading.trading_core.helper.TradeStatus;
import com.hope.trading.trading_core.helper.TradeType;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.Trade;
import com.hope.trading.trading_core.repository.TradeRepository;
import com.hope.trading.trading_core.service.AccountService;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ClosedTradeControllerTest {
    private final AccountService accounts = mock(AccountService.class);
    private final TradeRepository trades = mock(TradeRepository.class);
    private final ClosedTradeController controller = new ClosedTradeController(accounts, trades);
    private final UUID accountId = UUID.randomUUID();

    @Test
    void listsClosedTradesInTheAccountCurrency() {
        Instant closedAt = Instant.parse("2026-12-27T23:54:24Z");
        when(accounts.getAccountById(accountId, "trader")).thenReturn(Account.builder().baseCurrency("USD").build());
        when(trades.findTop100ByAccount_AccountIdAndClosedAtIsNotNullOrderByClosedAtDesc(accountId))
                .thenReturn(List.of(Trade.builder().symbol("EUR/USD").type(TradeType.SELL)
                        .quantity(new BigDecimal("1000")).entryPrice(new BigDecimal("1.06971"))
                        .exitPrice(new BigDecimal("1.06991")).pnl(new BigDecimal("-0.20"))
                        .tradeStatus(TradeStatus.CLOSED).closedAt(closedAt).build()));

        assertThat(controller.findClosedTrades(accountId, authentication()).getBody()).singleElement()
                .satisfies(trade -> {
                    assertThat(trade.symbol()).isEqualTo("EUR/USD");
                    assertThat(trade.side()).isEqualTo(TradeType.SELL);
                    assertThat(trade.grossPnl()).isEqualByComparingTo("-0.20");
                    assertThat(trade.currency()).isEqualTo("USD");
                    assertThat(trade.closedAt()).isEqualTo(closedAt);
                });
    }

    @Test
    void refusesAnAccountTheUserDoesNotOwn() {
        when(accounts.getAccountById(accountId, "trader")).thenThrow(new EntityNotFoundException("Account not found"));

        assertThatThrownBy(() -> controller.findClosedTrades(accountId, authentication()))
                .isInstanceOf(EntityNotFoundException.class);
        verifyNoInteractions(trades);
    }

    private Authentication authentication() {
        UserDto user = mock(UserDto.class);
        when(user.getUsername()).thenReturn("trader");
        return new UsernamePasswordAuthenticationToken(user, null, List.of());
    }
}
