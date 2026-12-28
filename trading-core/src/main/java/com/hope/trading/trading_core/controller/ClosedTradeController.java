package com.hope.trading.trading_core.controller;

import com.hope.trading.trading_core.dashboard.model.ClosedTradeView;
import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.TradeRepository;
import com.hope.trading.trading_core.service.AccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
@RequiredArgsConstructor
public class ClosedTradeController {
    private final AccountService accountService;
    private final TradeRepository trades;

    /** The last 100 closed trades of an account owned by the user, most recent first. */
    @GetMapping("/{accountId}/closed-trades")
    public ResponseEntity<List<ClosedTradeView>> findClosedTrades(@PathVariable UUID accountId,
                                                                  Authentication authentication) {
        UserDto user = (UserDto) authentication.getPrincipal();
        Account account = accountService.getAccountById(accountId, user.getUsername());
        return ResponseEntity.ok(trades
                .findTop100ByAccount_AccountIdAndClosedAtIsNotNullOrderByClosedAtDesc(accountId).stream()
                .map(trade -> ClosedTradeView.from(trade, account.getBaseCurrency()))
                .toList());
    }
}
