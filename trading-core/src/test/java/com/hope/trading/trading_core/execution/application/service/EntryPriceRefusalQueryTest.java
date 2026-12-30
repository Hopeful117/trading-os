package com.hope.trading.trading_core.execution.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.trading_core.execution.api.dto.ExecutionDto;
import com.hope.trading.trading_core.execution.domain.aggregate.ExecutionIntent;
import com.hope.trading.trading_core.execution.domain.model.*;
import com.hope.trading.trading_core.execution.domain.service.ExecutionLifecycleService;
import com.hope.trading.trading_core.execution.domain.valueobject.*;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels.Reason;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.shared.domain.model.EntryPriceLimit;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EntryPriceRefusalQueryTest {
    private static final Instant NOW = Instant.parse("2026-12-30T14:00:00Z");
    private final RiskPersistence evaluations = mock(RiskPersistence.class);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final EntryPriceRefusalQuery query = new EntryPriceRefusalQuery(evaluations, mapper);
    private final ExecutionIntent intent = refused();

    @Test
    void givesThePriceAndTheLimitOfTheLastCheck() throws Exception {
        stored(new Reason(EntryPriceLimit.EXCEEDED, null, "BLOCKING", "beyond",
                EntryPriceLimit.values(new BigDecimal("1.0599"), new BigDecimal("1.05980"))));

        ExecutionDto shown = ExecutionDto.from(intent, Optional.empty(), Optional.empty(), query.of(intent));

        assertThat(shown.failureCode()).isEqualTo("ENTRY_PRICE_LIMIT_EXCEEDED");
        assertThat(shown.failureReason())
                .isEqualTo("Le prix de vente (1.0598) est au-dessous de votre limite (1.0599).");
    }

    @Test
    void saysNothingForARefusalOfARiskRule() throws Exception {
        stored(new Reason("DAILY_DRAWDOWN", "1", "BLOCKING", "message", Map.of()));

        assertThat(query.of(intent)).isEmpty();
    }

    private void stored(Reason reason) throws Exception {
        String response = mapper.writeValueAsString(Map.of("reasons", List.of(reason)));
        when(evaluations.t1EvaluationsByIntentId(intent.id().value())).thenReturn(List.of(
                evaluation("{\"reasons\":[]}", NOW.minusSeconds(60)), evaluation(response, NOW)));
    }

    private RiskPersistence.T1StoredEvaluation evaluation(String response, Instant at) {
        return new RiskPersistence.T1StoredEvaluation(UUID.randomUUID(), intent.id().value(), UUID.randomUUID(),
                UUID.randomUUID(), "COMPLETED", "REJECTED", null, 1, "{}", 1, response, at, at);
    }

    private static ExecutionIntent refused() {
        ExecutionIntent intent = ExecutionIntent.create(ExecutionIntentId.newId(),
                new TradePlanReference(UUID.randomUUID(), 1),
                new RiskApprovalReference(UUID.randomUUID(), RiskApprovalReference.Decision.APPROVED, NOW),
                new IdempotencyKey("key"), UUID.randomUUID(), UUID.randomUUID(),
                new ExecutionParameters("EUR/USD", ExecutionParameters.Side.SELL,
                        ExecutionParameters.OrderType.MARKET, new BigDecimal("1000"), null),
                NOW, NOW.plusSeconds(3600));
        ExecutionLifecycleService lifecycle = new ExecutionLifecycleService();
        lifecycle.validate(intent, NOW);
        lifecycle.riskRejected(intent, UUID.randomUUID(), NOW);
        return intent;
    }
}
