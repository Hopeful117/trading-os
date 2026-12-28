package com.hope.trading.trading_core.controller;

import com.hope.trading.trading_core.broker.synchronization.AccountFactsRefreshService;
import com.hope.trading.trading_core.broker.synchronization.AutomaticAccountSynchronizationService;
import com.hope.trading.trading_core.broker.synchronization.AutomaticSynchronizationStatus;
import com.hope.trading.trading_core.dto.UserDto;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v2/accounts")
public class AccountFreshnessController {
    private final AccountFactsRefreshService refresh;
    private final AutomaticAccountSynchronizationService automaticSynchronization;

    public AccountFreshnessController(AccountFactsRefreshService refresh,
                                      AutomaticAccountSynchronizationService automaticSynchronization) {
        this.refresh = refresh;
        this.automaticSynchronization = automaticSynchronization;
    }

    public record RefreshResponse(AccountFactsRefreshService.Result result) {
    }

    /** {@code accountId} identifies the trading account, as a trade plan references it. */
    @PostMapping("/{accountId}/refresh-old-facts")
    public ResponseEntity<RefreshResponse> refreshOldFacts(@PathVariable UUID accountId,
                                                           Authentication authentication) {
        UserDto user = (UserDto) authentication.getPrincipal();
        return ResponseEntity.ok(new RefreshResponse(
                refresh.refreshIfOld(accountId, user.getUserId(), user.getUsername())));
    }

    @GetMapping("/automatic-synchronization")
    public ResponseEntity<List<AutomaticSynchronizationStatus>> automaticSynchronization(
            Authentication authentication) {
        UserDto user = (UserDto) authentication.getPrincipal();
        return ResponseEntity.ok(automaticSynchronization.statuses(user.getUserId()));
    }
}
