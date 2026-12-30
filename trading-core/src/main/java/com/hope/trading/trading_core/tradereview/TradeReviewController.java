package com.hope.trading.trading_core.tradereview;

import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.service.AccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.UUID;

/** For the trader only: an agent has no access to it (Story 0313). */
@RestController
@RequestMapping("/api/v1/accounts")
@RequiredArgsConstructor
public class TradeReviewController {
    private final AccountService accounts;
    private final TradeReviewService reviews;

    @GetMapping("/{accountId}/trade-review")
    public ResponseEntity<TradeReview> review(@PathVariable UUID accountId, @RequestParam Instant from,
                                              @RequestParam Instant until, Authentication authentication) {
        UserDto user = (UserDto) authentication.getPrincipal();
        if (!from.isBefore(until)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD");
        }
        Account account = accounts.getAccountById(accountId, user.getUsername());
        return ResponseEntity.ok(reviews.review(account, user.getUserId(), from, until));
    }
}
