package com.hope.trading.trading_core.tradereview;

import com.hope.trading.trading_core.broker.dto.BrokerDealSnapshotV2Dto;
import com.hope.trading.trading_core.execution.domain.aggregate.BrokerOrder;
import com.hope.trading.trading_core.execution.domain.aggregate.TradeOutcome;
import com.hope.trading.trading_core.execution.domain.repository.BrokerOrderRepositoryPort;
import com.hope.trading.trading_core.execution.domain.repository.TradeOutcomeRepositoryPort;
import com.hope.trading.trading_core.execution.domain.valueobject.ExecutionIntentId;
import com.hope.trading.trading_core.model.Trade;
import com.hope.trading.trading_core.repository.TradeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Keeps the deals reported by the broker, and attaches each trade to the order that opened it (Story 0313). The broker
 * gives both references in the opening deal, so the link is never guessed. It never contacts the broker.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BrokerDealService {
    private final BrokerDealRepository deals;
    private final BrokerOrderRepositoryPort orders;
    private final TradeOutcomeRepositoryPort outcomes;
    private final TradeRepository trades;

    /** Runs in the transaction of the synchronization. The same deals given twice change nothing. */
    public void record(UUID brokerAccountId, UUID accountId, List<BrokerDealSnapshotV2Dto> reported, Instant now) {
        keep(brokerAccountId, reported);
        for (TradeOutcome outcome : outcomes.findWithoutTrade(brokerAccountId)) {
            tradeOpenedBy(brokerAccountId, accountId, outcome)
                    .ifPresent(trade -> outcomes.save(outcome.attachedTo(trade.getTradeId(), now)));
        }
    }

    private void keep(UUID brokerAccountId, List<BrokerDealSnapshotV2Dto> reported) {
        // An incomplete deal is not kept: a later synchronization can still give its missing facts.
        Map<UUID, BrokerDealEntity> complete = reported.stream().filter(BrokerDealService::complete)
                .map(deal -> BrokerDealEntity.of(brokerAccountId, deal))
                .collect(Collectors.toMap(BrokerDealEntity::id, Function.identity(), (first, second) -> first));
        if (complete.size() < reported.size()) {
            log.warn("broker_deals_incomplete brokerAccountId={} incomplete={}", brokerAccountId,
                    reported.size() - complete.size());
        }
        if (complete.isEmpty()) return;
        Set<UUID> known = deals.findAllById(complete.keySet()).stream().map(BrokerDealEntity::id)
                .collect(Collectors.toSet());
        deals.saveAll(complete.values().stream().filter(deal -> !known.contains(deal.id())).toList());
    }

    private Optional<Trade> tradeOpenedBy(UUID brokerAccountId, UUID accountId, TradeOutcome outcome) {
        Set<String> positions = orders.findByIntentId(new ExecutionIntentId(outcome.executionIntentId()))
                .map(BrokerOrder::externalOrderId)
                .map(order -> deals.findByBrokerAccountIdAndOrderReferenceAndClosingFalse(brokerAccountId, order))
                .orElse(List.of()).stream().map(BrokerDealEntity::positionReference)
                .collect(Collectors.toCollection(HashSet::new));
        if (positions.size() != 1) return Optional.empty();
        return trades.findFirstByAccount_AccountIdAndBrokerPositionReference(accountId, positions.iterator().next());
    }

    private static boolean complete(BrokerDealSnapshotV2Dto deal) {
        return present(deal.providerTradeReference()) && present(deal.providerPositionReference())
                && deal.quantity() != null && deal.quantity().signum() > 0 && deal.fee() != null
                && present(deal.settlementAsset()) && deal.closedAt() != null
                && (!deal.closingPosition() || deal.swap() != null && deal.realizedPnl() != null);
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
