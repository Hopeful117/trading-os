package com.hope.trading.trading_core.broker.synchronization;

import com.hope.trading.trading_core.broker.service.BrokerSynchronizationService;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountNotFoundException;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.AccountRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccountFactsRefreshServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final BrokerAccountRepository brokerAccounts = mock(BrokerAccountRepository.class);
    private final BrokerSynchronizationService synchronization = mock(BrokerSynchronizationService.class);
    private final AccountFactsRefreshService service = new AccountFactsRefreshService(accounts, brokerAccounts,
            synchronization, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));
    private final UUID accountId = UUID.randomUUID();
    private final UUID ownerId = UUID.randomUUID();

    @Test
    void keepsRecentFacts() {
        account(ExecutionMode.LIVE, Duration.ofMinutes(3));

        assertThat(refresh()).isEqualTo(AccountFactsRefreshService.Result.RECENT);
        verifyNoInteractions(synchronization);
    }

    @Test
    void synchronizesOldFacts() {
        BrokerAccount brokerAccount = account(ExecutionMode.LIVE, Duration.ofMinutes(12));

        assertThat(refresh()).isEqualTo(AccountFactsRefreshService.Result.REFRESHED);
        verify(synchronization).synchronize(ownerId, brokerAccount.id());
    }

    @Test
    void reportsARefusedRefreshWhenTheFactsAreTooOld() {
        account(ExecutionMode.LIVE, Duration.ofMinutes(6));
        when(synchronization.synchronize(any(), any()))
                .thenThrow(AutomaticAccountSynchronizationServiceTest.refusal("BROKER_SNAPSHOT_DEFERRED"));

        assertThatThrownBy(this::refresh).isInstanceOf(feign.FeignException.Conflict.class);
    }

    @Test
    void acceptsFactsThatAreStillUsableWhenTheRefreshIsDeferred() {
        account(ExecutionMode.LIVE, Duration.ofSeconds(270));
        when(synchronization.synchronize(any(), any()))
                .thenThrow(AutomaticAccountSynchronizationServiceTest.refusal("BROKER_SNAPSHOT_DEFERRED"));

        assertThat(refresh()).isEqualTo(AccountFactsRefreshService.Result.RECENT);
    }

    @Test
    void ignoresPaperAccounts() {
        account(ExecutionMode.PAPER, Duration.ofDays(3));

        assertThat(refresh()).isEqualTo(AccountFactsRefreshService.Result.NOT_REQUIRED);
        verifyNoInteractions(synchronization);
    }

    @Test
    void hidesTheAccountOfAnotherUser() {
        when(accounts.findByAccountIdAndUser_Username(accountId, "ludo")).thenReturn(Optional.empty());

        assertThatThrownBy(this::refresh).isInstanceOf(BrokerAccountNotFoundException.class);
        verifyNoInteractions(synchronization);
    }

    private AccountFactsRefreshService.Result refresh() {
        return service.refreshIfOld(accountId, ownerId, "ludo");
    }

    private BrokerAccount account(ExecutionMode mode, Duration age) {
        BrokerAccount brokerAccount = BrokerAccount.create(ownerId, BrokerAccountService.CTRADER_PROVIDER, mode,
                "FTMO", NOW);
        when(accounts.findByAccountIdAndUser_Username(accountId, "ludo")).thenReturn(Optional.of(
                Account.builder().accountId(accountId).brokerAccountId(brokerAccount.id())
                        .marketDataTimestamp(NOW.minus(age)).build()));
        when(brokerAccounts.findByIdAndOwnerId(brokerAccount.id(), ownerId)).thenReturn(Optional.of(brokerAccount));
        return brokerAccount;
    }
}
