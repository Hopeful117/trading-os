package com.hope.trading.trading_core.risk.policychange;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** One change of the risk policy of an account. Rows are never updated (ADR-107). */
@Entity
@Immutable
@Table(name = "account_risk_policy_change")
class AccountRiskPolicyChange {
    @Id
    UUID id;
    @Column(name = "account_id", nullable = false)
    UUID accountId;
    @Column(name = "broker_account_id", nullable = false)
    UUID brokerAccountId;
    @Column(name = "previous_profile_id", nullable = false)
    UUID previousProfileId;
    @Column(name = "previous_profile_semantic_version", nullable = false, length = 64)
    String previousProfileSemanticVersion;
    @Column(name = "new_profile_id", nullable = false)
    UUID newProfileId;
    @Column(name = "new_profile_semantic_version", nullable = false, length = 64)
    String newProfileSemanticVersion;
    @Column(name = "changed_by_user_id", nullable = false)
    UUID changedByUserId;
    @Column(nullable = false, length = 500)
    String reason;
    @Column(name = "changed_at", nullable = false)
    Instant changedAt;
}
