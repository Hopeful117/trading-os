package com.hope.trading.trading_core.broker.service;

import com.hope.trading.trading_core.broker.dto.BrokerAccountSnapshotV2Dto;
import com.hope.trading.trading_core.broker.dto.BrokerAccountSynchronizationResult;

import java.util.UUID;

public interface BrokerSynchronizationService {
    void synchronize(String username);
    BrokerAccountSynchronizationResult synchronize(UUID ownerId, UUID brokerAccountId);

    /** Same synchronization without a user request, on behalf of the owner of the account. */
    BrokerAccountSynchronizationResult synchronizeAutomatically(UUID ownerId, UUID brokerAccountId);

    LiveCfdReconciliationService.Result reconcileLiveCfd(UUID ownerId, UUID brokerAccountId);

    /** Synchronizes from a snapshot the caller just loaded, without asking the broker for another one. */
    BrokerAccountSynchronizationResult synchronize(UUID ownerId, UUID brokerAccountId,
                                                   BrokerAccountSnapshotV2Dto snapshot);
}
