package com.hope.trading.trading_core.positionclose.infrastructure.persistence;

import com.hope.trading.trading_core.positionclose.domain.model.PositionCloseStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface JpaPositionCloseCommandRepository extends JpaRepository<PositionCloseCommandEntity, UUID> {
    List<PositionCloseStatus> ACTIVE = List.of(PositionCloseStatus.CREATED, PositionCloseStatus.SUBMITTED,
            PositionCloseStatus.ACKNOWLEDGED, PositionCloseStatus.UNKNOWN);

    Optional<PositionCloseCommandEntity> findByIdempotencyKey(String idempotencyKey);

    List<PositionCloseCommandEntity> findByAccountId(UUID accountId);

    List<PositionCloseCommandEntity> findByAccountIdAndStatusInOrderByCreatedAtDesc(
            UUID accountId, List<PositionCloseStatus> statuses);

    @Query("""
            SELECT e FROM PositionCloseCommandEntity e
             WHERE e.brokerAccountId = :brokerAccountId AND e.status IN :statuses
               AND (e.brokerPositionReference = :reference OR e.resolvedMutationScope = :scope)
            """)
    List<PositionCloseCommandEntity> findForPosition(@Param("brokerAccountId") UUID brokerAccountId,
            @Param("reference") String brokerPositionReference, @Param("scope") String resolvedMutationScope,
            @Param("statuses") List<PositionCloseStatus> statuses);

    /** When the broker last accepted a close of this account. */
    @Query("""
            SELECT max(e.attemptedAt) FROM PositionCloseCommandEntity e
             WHERE e.brokerAccountId = :brokerAccountId
               AND e.status IN ('ACKNOWLEDGED', 'CLOSED', 'PARTIALLY_CLOSED')
            """)
    Optional<Instant> findLatestAcceptance(@Param("brokerAccountId") UUID brokerAccountId);
}
