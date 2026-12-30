package com.hope.trading.trading_core.tradereview;

import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.helper.Role;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.service.AccountService;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TradeReviewControllerTest {
    private static final String FROM = "2026-12-01T00:00:00Z";
    private static final String UNTIL = "2026-12-30T00:00:00Z";
    private final UUID accountId = UUID.randomUUID();
    private final UserDto trader = new UserDto(UUID.randomUUID(), "trader", "trader@test.local", Role.ROLE_USER);
    private final AccountService accounts = mock(AccountService.class);
    private final TradeReviewService reviews = mock(TradeReviewService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new TradeReviewController(accounts, reviews)).build();

    @Test
    void readsTheAccountOfTheTraderOnly() throws Exception {
        Account account = new Account();
        when(accounts.getAccountById(accountId, "trader")).thenReturn(account);

        mvc.perform(review(FROM, UNTIL)).andExpect(status().isOk());

        verify(reviews).review(account, trader.getUserId(), Instant.parse(FROM), Instant.parse(UNTIL));
    }

    @Test
    void refusesAPeriodThatEndsBeforeItStarts() throws Exception {
        mvc.perform(review(UNTIL, FROM)).andExpect(status().isBadRequest());
        verifyNoInteractions(accounts, reviews);
    }

    private MockHttpServletRequestBuilder review(String from, String until) {
        return get("/api/v1/accounts/{accountId}/trade-review", accountId).param("from", from).param("until", until)
                .principal(new UsernamePasswordAuthenticationToken(trader, null, List.of()));
    }
}
