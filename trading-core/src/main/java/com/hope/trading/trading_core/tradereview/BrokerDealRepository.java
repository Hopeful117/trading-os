package com.hope.trading.trading_core.tradereview;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface BrokerDealRepository extends JpaRepository<BrokerDealEntity, UUID> {
    List<BrokerDealEntity> findByBrokerAccountIdAndOrderReferenceAndClosingFalse(UUID brokerAccountId,
                                                                                 String orderReference);

    List<BrokerDealEntity> findByBrokerAccountIdAndPositionReferenceIn(UUID brokerAccountId,
                                                                       Collection<String> positionReferences);
}
