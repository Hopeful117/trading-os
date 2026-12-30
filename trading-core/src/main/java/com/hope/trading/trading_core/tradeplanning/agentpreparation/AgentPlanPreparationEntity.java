package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One request of an agent to prepare a plan, with the price and risk calculated for it. */
@Entity
@Table(name = "trade_plan_agent_preparation")
public class AgentPlanPreparationEntity {
    /** CREATING: the plan was requested, but its creation is not confirmed. */
    public enum Status { CREATING, CREATED, REFUSED }

    @Id
    private UUID id;
    @Column(nullable = false, updatable = false)
    private UUID agentId;
    @Column(nullable = false, updatable = false)
    private UUID credentialId;
    @Column(nullable = false, updatable = false)
    private UUID grantId;
    @Column(nullable = false, updatable = false)
    private UUID ownerUserId;
    @Column(nullable = false, updatable = false)
    private UUID brokerAccountId;
    @Column(nullable = false, updatable = false)
    private UUID tradingAccountId;
    @Column(nullable = false, updatable = false, length = 200)
    private String idempotencyKey;
    @Column(nullable = false, updatable = false, length = 64)
    private String requestDigest;
    @Column(nullable = false, updatable = false, precision = 38, scale = 18)
    private BigDecimal referencePrice;
    @Column(nullable = false, updatable = false, precision = 38, scale = 18)
    private BigDecimal monetaryRisk;
    /** The amount the trader accepts to lose, when the request gave one instead of a quantity (ADR-106). */
    @Column(updatable = false, precision = 38, scale = 18)
    private BigDecimal riskAmount;
    /** Empty for a preparation older than ADR-106: its quantity is the one of the request. */
    @Column(updatable = false, precision = 38, scale = 18)
    private BigDecimal quantity;
    /** The kept idea behind the plan, when the request gave one (ADR-119). */
    @Column(updatable = false)
    private UUID ideaId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    /** Known before the creation, so that the plan never exists without its preparation record. */
    private UUID tradePlanId;
    private Long tradePlanVersion;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected AgentPlanPreparationEntity() {
    }

    AgentPlanPreparationEntity(UUID id, UUID expectedPlanId, UUID agentId, UUID credentialId, UUID grantId, UUID ownerUserId,
                               UUID brokerAccountId, UUID tradingAccountId, String idempotencyKey, String requestDigest,
                               BigDecimal referencePrice, BigDecimal monetaryRisk, BigDecimal riskAmount,
                               BigDecimal quantity, UUID ideaId, Instant createdAt) {
        this.id = id;
        this.tradePlanId = expectedPlanId;
        this.agentId = agentId;
        this.credentialId = credentialId;
        this.grantId = grantId;
        this.ownerUserId = ownerUserId;
        this.brokerAccountId = brokerAccountId;
        this.tradingAccountId = tradingAccountId;
        this.idempotencyKey = idempotencyKey;
        this.requestDigest = requestDigest;
        this.referencePrice = referencePrice;
        this.monetaryRisk = monetaryRisk;
        this.riskAmount = riskAmount;
        this.quantity = quantity;
        this.ideaId = ideaId;
        this.createdAt = createdAt;
        this.status = Status.CREATING;
    }

    void created(UUID planId, long planVersion) {
        status = Status.CREATED;
        tradePlanId = planId;
        tradePlanVersion = planVersion;
    }

    void refused() {
        status = Status.REFUSED;
        tradePlanId = null;
    }

    public UUID id() { return id; }
    public UUID agentId() { return agentId; }
    public UUID tradingAccountId() { return tradingAccountId; }
    public String requestDigest() { return requestDigest; }
    public BigDecimal referencePrice() { return referencePrice; }
    public BigDecimal monetaryRisk() { return monetaryRisk; }
    public BigDecimal riskAmount() { return riskAmount; }
    public BigDecimal quantity() { return quantity; }
    public UUID ideaId() { return ideaId; }
    public Status status() { return status; }
    public UUID tradePlanId() { return tradePlanId; }
    public Long tradePlanVersion() { return tradePlanVersion; }
    public Instant createdAt() { return createdAt; }
}
