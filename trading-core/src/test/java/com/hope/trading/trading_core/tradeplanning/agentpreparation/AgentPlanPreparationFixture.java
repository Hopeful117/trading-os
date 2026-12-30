package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A plan already prepared by an agent, for the tests of other packages. */
public final class AgentPlanPreparationFixture {
    private AgentPlanPreparationFixture() {
    }

    public static AgentPlanPreparationEntity created(UUID planId, UUID agentId, UUID ownerId, UUID brokerAccountId,
                                                     UUID accountId, BigDecimal referencePrice, UUID ideaId,
                                                     Instant now) {
        var preparation = new AgentPlanPreparationEntity(UUID.randomUUID(), planId, agentId, UUID.randomUUID(),
                UUID.randomUUID(), ownerId, brokerAccountId, accountId, UUID.randomUUID().toString(), "d".repeat(64),
                referencePrice, new BigDecimal("100"), null, new BigDecimal("10000"), ideaId, now);
        preparation.created(planId, 1);
        return preparation;
    }
}
