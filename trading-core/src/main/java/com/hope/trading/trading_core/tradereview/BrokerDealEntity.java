package com.hope.trading.trading_core.tradereview;

import com.hope.trading.trading_core.broker.dto.BrokerDealSnapshotV2Dto;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

/** One deal of the broker with its costs. The fee is a positive cost, and a swap that costs money is negative. */
@Entity
@Immutable
@Table(name = "broker_deal")
public class BrokerDealEntity {
    @Id
    private UUID id;
    @Column(nullable = false)
    private UUID brokerAccountId;
    @Column(nullable = false)
    private String dealReference;
    @Column(nullable = false)
    private String positionReference;
    private String orderReference;
    @Column(nullable = false)
    private boolean closing;
    @Column(nullable = false, precision = 38, scale = 12)
    private BigDecimal quantity;
    @Column(nullable = false, precision = 38, scale = 12)
    private BigDecimal fee;
    @Column(nullable = false, precision = 38, scale = 12)
    private BigDecimal swap;
    @Column(nullable = false, precision = 38, scale = 12)
    private BigDecimal grossResult;
    @Column(nullable = false, length = 16)
    private String currency;
    @Column(nullable = false)
    private Instant executedAt;

    protected BrokerDealEntity() {
    }

    static BrokerDealEntity of(UUID brokerAccountId, BrokerDealSnapshotV2Dto deal) {
        BrokerDealEntity entity = new BrokerDealEntity();
        entity.id = idOf(brokerAccountId, deal.providerTradeReference());
        entity.brokerAccountId = brokerAccountId;
        entity.dealReference = deal.providerTradeReference();
        entity.positionReference = deal.providerPositionReference();
        entity.orderReference = deal.filledOrderReference();
        entity.closing = deal.closingPosition();
        entity.quantity = deal.quantity();
        entity.fee = deal.fee();
        // Only the deals that close a position have a result and an overnight fee.
        entity.swap = deal.closingPosition() ? deal.swap() : BigDecimal.ZERO;
        entity.grossResult = deal.closingPosition() ? deal.realizedPnl() : BigDecimal.ZERO;
        entity.currency = deal.settlementAsset();
        entity.executedAt = deal.closedAt();
        return entity;
    }

    /** The same deal always has the same identifier, so that it is written once. */
    static UUID idOf(UUID brokerAccountId, String dealReference) {
        return UUID.nameUUIDFromBytes((brokerAccountId + ":" + dealReference).getBytes(StandardCharsets.UTF_8));
    }

    public UUID id() { return id; }
    public String positionReference() { return positionReference; }
    public boolean closing() { return closing; }
    public BigDecimal quantity() { return quantity; }
    public BigDecimal fee() { return fee; }
    public BigDecimal swap() { return swap; }
    public BigDecimal grossResult() { return grossResult; }
    public String currency() { return currency; }
}
