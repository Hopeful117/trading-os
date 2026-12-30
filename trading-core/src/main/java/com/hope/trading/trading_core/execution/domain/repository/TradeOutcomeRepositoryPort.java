package com.hope.trading.trading_core.execution.domain.repository;

import com.hope.trading.trading_core.execution.domain.aggregate.TradeOutcome;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TradeOutcomeRepositoryPort {
    TradeOutcome save(TradeOutcome outcome);
    Optional<TradeOutcome> findByExecutionIntentId(UUID executionIntentId);
    Optional<TradeOutcome> findByTradeId(UUID tradeId);
    /** The orders of this broker account that no trade is attached to. */
    List<TradeOutcome> findWithoutTrade(UUID brokerAccountId);
    List<TradeOutcome> findByAccountId(UUID accountId);
    Optional<TradeOutcome> findById(UUID id);
}
