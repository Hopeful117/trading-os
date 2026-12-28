package com.hope.trading.trading_core.risk.policychange;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface AccountRiskPolicyChangeRepository extends JpaRepository<AccountRiskPolicyChange, UUID> {
    List<AccountRiskPolicyChange> findAllByAccountIdOrderByChangedAtDesc(UUID accountId);
}
