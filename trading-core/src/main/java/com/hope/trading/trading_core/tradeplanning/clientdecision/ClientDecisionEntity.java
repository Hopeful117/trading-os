package com.hope.trading.trading_core.tradeplanning.clientdecision;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One decision form shown in an agent's client, and what became of it. */
@Entity
@Table(name = "trade_plan_client_decision")
public class ClientDecisionEntity {
    /** UNKNOWN: the decision was sent, but its outcome was not received. */
    public enum Status { REQUESTED, RECORDING, RECORDED, FAILED, UNKNOWN }

    public enum Decision { ACCEPT, REJECT }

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
    @Column(nullable = false, updatable = false)
    private UUID tradePlanId;
    @Column(nullable = false, updatable = false)
    private long tradePlanVersion;
    @Column(nullable = false, updatable = false, length = 64)
    private String contentDigest;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Decision decision;
    private Long decidedPlanVersion;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Column(nullable = false, updatable = false)
    private Instant expiresAt;
    private Instant decidedAt;

    protected ClientDecisionEntity() {
    }

    ClientDecisionEntity(UUID agentId, UUID credentialId, UUID grantId, UUID ownerUserId, UUID brokerAccountId,
                         UUID tradingAccountId, UUID tradePlanId, long tradePlanVersion, String contentDigest,
                         Instant createdAt, Instant expiresAt) {
        this.id = UUID.randomUUID();
        this.agentId = agentId;
        this.credentialId = credentialId;
        this.grantId = grantId;
        this.ownerUserId = ownerUserId;
        this.brokerAccountId = brokerAccountId;
        this.tradingAccountId = tradingAccountId;
        this.tradePlanId = tradePlanId;
        this.tradePlanVersion = tradePlanVersion;
        this.contentDigest = contentDigest;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.status = Status.REQUESTED;
    }

    void recorded(long planVersion, Instant now) {
        status = Status.RECORDED;
        decidedPlanVersion = planVersion;
        decidedAt = now;
    }

    void notRecorded(boolean outcomeKnown) {
        status = outcomeKnown ? Status.FAILED : Status.UNKNOWN;
    }

    public UUID id() { return id; }
    public UUID agentId() { return agentId; }
    public UUID ownerUserId() { return ownerUserId; }
    public UUID brokerAccountId() { return brokerAccountId; }
    public UUID tradingAccountId() { return tradingAccountId; }
    public UUID tradePlanId() { return tradePlanId; }
    public long tradePlanVersion() { return tradePlanVersion; }
    public String contentDigest() { return contentDigest; }
    public Status status() { return status; }
    public Decision decision() { return decision; }
    public Long decidedPlanVersion() { return decidedPlanVersion; }
    public Instant expiresAt() { return expiresAt; }
    public Instant decidedAt() { return decidedAt; }
}
