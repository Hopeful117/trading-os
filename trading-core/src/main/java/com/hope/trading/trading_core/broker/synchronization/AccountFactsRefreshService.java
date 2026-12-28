package com.hope.trading.trading_core.broker.synchronization;

import com.hope.trading.trading_core.broker.service.BrokerSynchronizationService;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountNotFoundException;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.repository.AccountRepository;
import feign.FeignException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Refreshes the account facts a risk evaluation or an execution is about to use, at the request of
 * the user. It is a step of its own: the evaluation never asks the broker for a refresh (ADR-087).
 */
@Service
public class AccountFactsRefreshService {
    /** Time left for the evaluation or the execution to finish before the facts become too old. */
    private static final Duration USE_MARGIN = Duration.ofMinutes(1);

    private final AccountRepository accounts;
    private final BrokerAccountRepository brokerAccounts;
    private final BrokerSynchronizationService synchronization;
    private final Clock clock;
    private final Duration maxAge;

    public AccountFactsRefreshService(AccountRepository accounts, BrokerAccountRepository brokerAccounts,
                                      BrokerSynchronizationService synchronization, Clock clock,
                                      @Value("${trading-core.risk.broker-facts-max-age:PT5M}") Duration maxAge) {
        this.accounts = accounts;
        this.brokerAccounts = brokerAccounts;
        this.synchronization = synchronization;
        this.clock = clock;
        this.maxAge = maxAge;
    }

    public enum Result { NOT_REQUIRED, RECENT, REFRESHED }

    public Result refreshIfOld(UUID accountId, UUID ownerId, String username) {
        var account = accounts.findByAccountIdAndUser_Username(accountId, username)
                .orElseThrow(BrokerAccountNotFoundException::new);
        if (account.getBrokerAccountId() == null) return Result.NOT_REQUIRED;
        var brokerAccount = brokerAccounts.findByIdAndOwnerId(account.getBrokerAccountId(), ownerId)
                .orElseThrow(BrokerAccountNotFoundException::new);
        if (brokerAccount.executionMode() != ExecutionMode.LIVE
                || !BrokerAccountService.CTRADER_PROVIDER.equals(brokerAccount.providerRegistrationReference())) {
            return Result.NOT_REQUIRED;
        }
        Instant observedAt = account.getMarketDataTimestamp();
        if (isYoungerThan(observedAt, maxAge.minus(USE_MARGIN))) return Result.RECENT;
        try {
            synchronization.synchronize(ownerId, brokerAccount.id());
            return Result.REFRESHED;
        } catch (FeignException.Conflict exception) {
            if (BrokerRefusal.SNAPSHOT_DEFERRED.equals(BrokerRefusal.codeOf(exception))
                    && isYoungerThan(observedAt, maxAge)) {
                return Result.RECENT;
            }
            throw exception;
        }
    }

    private boolean isYoungerThan(Instant observedAt, Duration age) {
        return observedAt != null && observedAt.isAfter(clock.instant().minus(age));
    }
}
