package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentPlanPreparationRepository extends JpaRepository<AgentPlanPreparationEntity, UUID> {
    Optional<AgentPlanPreparationEntity> findByAgentIdAndIdempotencyKey(UUID agentId, String idempotencyKey);

    Optional<AgentPlanPreparationEntity> findFirstByOwnerUserIdAndTradePlanId(UUID ownerUserId, UUID tradePlanId);

    List<AgentPlanPreparationEntity> findByOwnerUserIdAndIdeaIdIsNotNull(UUID ownerUserId);
}
