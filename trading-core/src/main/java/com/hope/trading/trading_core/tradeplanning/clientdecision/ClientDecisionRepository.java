package com.hope.trading.trading_core.tradeplanning.clientdecision;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ClientDecisionRepository extends JpaRepository<ClientDecisionEntity, UUID> {
    Optional<ClientDecisionEntity> findByIdAndAgentId(UUID id, UUID agentId);

    List<ClientDecisionEntity> findByAgentIdAndTradePlanIdAndTradePlanVersionAndStatusOrderByCreatedAtDesc(
            UUID agentId, UUID tradePlanId, long tradePlanVersion, ClientDecisionEntity.Status status);

    Optional<ClientDecisionEntity> findFirstByOwnerUserIdAndTradePlanIdAndStatusOrderByDecidedAtDesc(
            UUID ownerUserId, UUID tradePlanId, ClientDecisionEntity.Status status);

    /** Lets a form be answered once, and only while it is still open. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ClientDecisionEntity form
            set form.status = com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionEntity.Status.RECORDING,
                form.decision = :decision
            where form.id = :id
              and form.status = com.hope.trading.trading_core.tradeplanning.clientdecision.ClientDecisionEntity.Status.REQUESTED
              and form.expiresAt > :now
            """)
    int claim(@Param("id") UUID id, @Param("decision") ClientDecisionEntity.Decision decision,
              @Param("now") Instant now);
}
