package com.hope.trading.trading_core.execution;

import com.hope.trading.trading_core.execution.application.service.LiveOrderFillService;
import com.hope.trading.trading_core.execution.application.service.LiveOrderFillService.ReportedFill;
import com.hope.trading.trading_core.execution.domain.aggregate.BrokerOrder;
import com.hope.trading.trading_core.execution.domain.aggregate.ExecutionIntent;
import com.hope.trading.trading_core.execution.domain.valueobject.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static com.hope.trading.trading_core.execution.ExecutionTestSupport.*;
import static org.assertj.core.api.Assertions.assertThat;

class LiveOrderFillServiceTest {
    private final Orders orders = new Orders();
    private final Intents intents = new Intents();
    private final LiveOrderFillService service = new LiveOrderFillService(orders, intents);
    private BrokerOrder order;

    @BeforeEach
    void setUp() {
        ExecutionIntent intent = intents.save(intent(ExecutionStatus.CREATED));
        order = orders.save(BrokerOrder.acknowledged(new BrokerOrderId(uuid(30)), intent.id(),
                new ExecutionAttemptId(uuid(20)), "20848440", NOW));
    }

    @Test
    void recordsTheReportedFillOnceEvenWhenItIsReadAgain() {
        service.record(ACCOUNT, List.of(fill("deal-1", "1", "0.03")), NOW);
        service.record(ACCOUNT, List.of(fill("deal-1", "1", "0.03")), NOW);

        assertThat(order.status()).isEqualTo(BrokerOrderStatus.FILLED);
        assertThat(order.fills()).singleElement().satisfies(fill -> {
            assertThat(fill.price()).isEqualByComparingTo("1.06971");
            assertThat(fill.quantity()).isEqualByComparingTo("1");
            assertThat(fill.fee()).isEqualByComparingTo("0.03");
            assertThat(fill.executedAt()).isEqualTo(NOW);
        });
    }

    @Test
    void keepsAPartialFillPartialUntilTheRemainingDealArrives() {
        service.record(ACCOUNT, List.of(fill("deal-1", "0.4", "0.01")), NOW);
        assertThat(order.status()).isEqualTo(BrokerOrderStatus.PARTIALLY_FILLED);

        service.record(ACCOUNT, List.of(fill("deal-1", "0.4", "0.01"), fill("deal-2", "0.6", "0.02")), NOW);

        assertThat(order.status()).isEqualTo(BrokerOrderStatus.FILLED);
        assertThat(order.fills()).hasSize(2);
    }

    @Test
    void leavesTheOrderAcknowledgedWithoutCompleteEvidence() {
        service.record(ACCOUNT, List.of(fill("deal-1", "1", null)), NOW);
        service.record(ACCOUNT, List.of(), NOW);

        assertThat(order.status()).isEqualTo(BrokerOrderStatus.ACKNOWLEDGED);
        assertThat(order.fills()).isEmpty();
    }

    @Test
    void completesAnOrderFoundAgainAsFilledWithoutTheFactsOfItsFill() {
        BrokerOrder found = orders.save(BrokerOrder.rehydrate(order.id(), order.intentId(), order.attemptId(),
                order.externalOrderId(), BrokerOrderStatus.FILLED, List.of(), NOW, NOW, 0));

        service.record(ACCOUNT, List.of(fill("deal-1", "0.4", "0.01"), fill("deal-2", "0.6", "0.02")), NOW);
        service.record(ACCOUNT, List.of(fill("deal-1", "0.4", "0.01"), fill("deal-3", "1", "0.02")), NOW);

        assertThat(found.status()).isEqualTo(BrokerOrderStatus.FILLED);
        assertThat(found.fills()).extracting(BrokerOrder.Fill::fillId)
                .containsExactly(ACCOUNT + ":deal-1", ACCOUNT + ":deal-2");
    }

    @Test
    void ignoresAFillReportedForAnotherAccount() {
        service.record(uuid(99), List.of(fill("deal-1", "1", "0.03")), NOW);

        assertThat(order.fills()).isEmpty();
    }

    private static ReportedFill fill(String reference, String quantity, String fee) {
        return new ReportedFill("20848440", reference, new BigDecimal(quantity), new BigDecimal("1.06971"),
                fee == null ? null : new BigDecimal(fee), NOW);
    }
}
