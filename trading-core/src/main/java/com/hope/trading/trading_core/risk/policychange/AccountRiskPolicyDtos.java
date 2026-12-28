package com.hope.trading.trading_core.risk.policychange;

import com.hope.trading.trading_core.risk.api.RiskProfileCatalogResponse;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AccountRiskPolicyDtos {
    private AccountRiskPolicyDtos() { }

    public record PolicyReference(@NotNull UUID profileId, @NotBlank @Size(max = 64) String semanticVersion) { }

    /** {@code expectedCurrent} is the policy the trader saw, so that a change made meanwhile is not overwritten. */
    public record ChangeRequest(@NotNull @jakarta.validation.Valid PolicyReference expectedCurrent,
                                @NotNull @jakarta.validation.Valid PolicyReference newPolicy,
                                @NotBlank @Size(max = 500) String reason,
                                @AssertTrue(message = "must be confirmed by the trader") boolean confirmed) { }

    public record View(UUID brokerAccountId, Instant assignedAt, RiskProfileCatalogResponse current,
                       List<Change> changes) { }

    public record Change(UUID id, NamedPolicy previous, NamedPolicy next, String changedBy, String reason,
                         Instant changedAt) { }

    public record NamedPolicy(UUID profileId, String semanticVersion, String policyId) { }
}
