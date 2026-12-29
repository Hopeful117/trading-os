package com.hope.trading.trading_core.execution.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.*;

public interface JpaBrokerOrderRepository extends JpaRepository<BrokerOrderEntity, UUID> {
    Optional<BrokerOrderEntity> findByIntentId(UUID intentId);
    Optional<BrokerOrderEntity> findByExternalOrderId(String externalOrderId);

    /**
     * When the broker last accepted an order of this account whose fill is not known yet. An order found
     * again after an unknown outcome is already filled, but without the facts of its fill.
     */
    @Query("""
            select max(orders.updatedAt) from BrokerOrderEntity orders, ExecutionIntentEntity intent
             where intent.id = orders.intentId
               and intent.brokerAccountId = :brokerAccountId
               and (orders.status = 'ACKNOWLEDGED'
                    or orders.status in ('FILLED', 'PARTIALLY_FILLED') and not exists (
                        select fill.fillId from BrokerFillEntity fill where fill.brokerOrderId = orders.id))
            """)
    Optional<Instant> findLatestAcknowledgement(@Param("brokerAccountId") UUID brokerAccountId);
}
