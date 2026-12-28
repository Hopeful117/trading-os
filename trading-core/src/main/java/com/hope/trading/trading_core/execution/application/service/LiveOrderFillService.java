package com.hope.trading.trading_core.execution.application.service;

import com.hope.trading.trading_core.execution.domain.aggregate.BrokerOrder;
import com.hope.trading.trading_core.execution.domain.aggregate.ExecutionIntent;
import com.hope.trading.trading_core.execution.domain.repository.BrokerOrderRepositoryPort;
import com.hope.trading.trading_core.execution.domain.repository.ExecutionIntentRepositoryPort;
import com.hope.trading.trading_core.execution.domain.valueobject.BrokerOrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Records on LIVE orders the fills that the broker reported. It never contacts the broker and never
 * creates, changes or cancels an order.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class LiveOrderFillService {
    private final BrokerOrderRepositoryPort orders;
    private final ExecutionIntentRepositoryPort intents;

    /** A fill reported by the broker for one of its orders. */
    public record ReportedFill(String externalOrderId, String fillReference, BigDecimal quantity,
                               BigDecimal price, BigDecimal fee, Instant executedAt) {
        /** A missing fact stays missing: it is never replaced by zero or by a planned value. */
        private boolean complete() {
            return present(externalOrderId) && present(fillReference) && positive(quantity) && positive(price)
                    && fee != null && fee.signum() >= 0 && executedAt != null;
        }

        private static boolean present(String value) {
            return value != null && !value.isBlank();
        }

        private static boolean positive(BigDecimal value) {
            return value != null && value.signum() > 0;
        }
    }

    public void record(UUID brokerAccountId, List<ReportedFill> reported, Instant now) {
        Map<String, List<ReportedFill>> byOrder = reported.stream()
                .filter(fill -> fill.externalOrderId() != null)
                .collect(Collectors.groupingBy(ReportedFill::externalOrderId));
        byOrder.forEach((externalOrderId, fills) -> orders.findByExternalOrderId(externalOrderId)
                .filter(LiveOrderFillService::acceptsFills)
                .ifPresent(order -> intents.findById(order.intentId())
                        .filter(intent -> brokerAccountId.equals(intent.brokerAccountId()))
                        .ifPresent(intent -> record(order, intent, fills, now))));
    }

    private void record(BrokerOrder order, ExecutionIntent intent, List<ReportedFill> fills, Instant now) {
        boolean changed = false;
        for (ReportedFill fill : fills.stream().filter(ReportedFill::complete)
                .sorted(Comparator.comparing(ReportedFill::executedAt)
                        .thenComparing(ReportedFill::fillReference)).toList()) {
            // Fill identities are global in Trading OS, whereas brokers number their fills independently.
            String fillId = intent.brokerAccountId() + ":" + fill.fillReference();
            if (!acceptsFills(order) || order.fills().stream().anyMatch(known -> known.fillId().equals(fillId))) {
                continue;
            }
            BigDecimal filled = order.fills().stream().map(BrokerOrder.Fill::quantity)
                    .reduce(fill.quantity(), BigDecimal::add);
            order.addFill(new BrokerOrder.Fill(fillId, fill.quantity(), fill.price(), fill.fee(), fill.executedAt()),
                    filled.compareTo(intent.parameters().quantity()) >= 0, now);
            changed = true;
        }
        if (fills.stream().anyMatch(fill -> !fill.complete())) {
            log.warn("live_order_fill_facts_incomplete externalOrderId={}", order.externalOrderId());
        }
        if (changed) orders.save(order);
    }

    private static boolean acceptsFills(BrokerOrder order) {
        return order.status() == BrokerOrderStatus.ACKNOWLEDGED
                || order.status() == BrokerOrderStatus.PARTIALLY_FILLED;
    }
}
