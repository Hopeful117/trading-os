package com.hope.trading.trading_core.execution.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.*;

public interface JpaBrokerOrderRepository extends JpaRepository<BrokerOrderEntity, UUID> {
    Optional<BrokerOrderEntity> findByIntentId(UUID intentId);
    Optional<BrokerOrderEntity> findByExternalOrderId(String externalOrderId);

    /** When the broker last accepted an order of this account whose fill is not known yet. */
    @Query("""
            select max(orders.updatedAt) from BrokerOrderEntity orders, ExecutionIntentEntity intent
             where intent.id = orders.intentId
               and intent.brokerAccountId = :brokerAccountId
               and orders.status = 'ACKNOWLEDGED'
            """)
    Optional<Instant> findLatestAcknowledgement(@Param("brokerAccountId") UUID brokerAccountId);
}
