package com.hope.trading.trading_core.broker.synchronization;

import com.hope.trading.trading_core.broker.apiClient.BrokerAccountSnapshotV2Client;
import com.hope.trading.trading_core.broker.dto.BrokerAccountFactsV2Dto;
import com.hope.trading.trading_core.broker.dto.BrokerAccountSnapshotV2Dto;
import com.hope.trading.trading_core.broker.service.BrokerSynchronizationService;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.execution.infrastructure.persistence.*;
import com.hope.trading.trading_core.positionclose.infrastructure.persistence.JpaPositionCloseCommandRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Runs like the scheduler does: no web request, no signed-in user, no surrounding transaction. */
@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class AutomaticSynchronizationPersistenceTest {
    @Autowired BrokerAccountRepository brokerAccounts;
    @Autowired AutomaticSynchronizationAttemptRepository attempts;
    @Autowired JpaBrokerOrderRepository orders;
    @Autowired JpaPositionCloseCommandRepository closes;
    @Autowired JpaExecutionIntentRepository intents;
    @Autowired JpaExecutionAttemptRepository executionAttempts;
    @Autowired JpaBrokerFillRepository fills;
    @Autowired BrokerSynchronizationService synchronization;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean BrokerAccountSnapshotV2Client snapshots;

    @Test
    void storesTheSynchronizationTimeAndDoesNotRunAgain() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UUID ownerId = UUID.randomUUID();
        UUID brokerAccountId = UUID.randomUUID();
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                ownerId, "automatic-user", "x", "automatic@test.local", "ROLE_USER");
        BrokerAccount account = BrokerAccount.importConnected(brokerAccountId, ownerId,
                BrokerAccountService.CTRADER_PROVIDER, ExecutionMode.LIVE, "FTMO", "50056451",
                now.minus(Duration.ofDays(1)));
        account.markSynchronized(now.minus(Duration.ofMinutes(31)));
        brokerAccounts.save(account);
        jdbc.update("insert into accounts(account_id,name,base_currency,peak_equity,equity,user_id,broker_account_id)"
                + " values(?,?,?,?,?,?,?)", UUID.randomUUID(), "FTMO", "EUR", 100000, 100000, ownerId, brokerAccountId);
        when(snapshots.getAccountSnapshot(ownerId, brokerAccountId, "AUTOMATIC")).thenReturn(
                new BrokerAccountSnapshotV2Dto(brokerAccountId, BrokerAccountService.CTRADER_PROVIDER, "50056451",
                        Map.of("EUR", new BigDecimal("99999")), List.of(), now,
                        new BrokerAccountFactsV2Dto("EUR", new BigDecimal("99999"), new BigDecimal("99999"),
                                BigDecimal.ZERO, new BigDecimal("99999")),
                        List.of(), List.of(), "COMPLETE", "FRESH", now, now, List.of()));
        var service = new AutomaticAccountSynchronizationService(brokerAccounts, attempts, orders, closes, synchronization,
                new AutomaticSynchronizationProperties(true, Duration.ofMinutes(30), Duration.ofSeconds(10),
                        Duration.ofSeconds(130)), Clock.fixed(now, ZoneOffset.UTC));

        service.synchronizeDueAccounts();
        service.synchronizeDueAccounts();

        verify(snapshots).getAccountSnapshot(ownerId, brokerAccountId, "AUTOMATIC");
        assertThat(brokerAccounts.findById(brokerAccountId).orElseThrow().lastSynchronizedAt()).isEqualTo(now);
        assertThat(attempts.findById(brokerAccountId).orElseThrow().lastOutcome())
                .isEqualTo(AutomaticSynchronizationOutcome.SUCCEEDED);
        assertThat(jdbc.queryForObject("select market_data_timestamp from accounts where broker_account_id = ?",
                java.time.OffsetDateTime.class, brokerAccountId).toInstant()).isEqualTo(now);
    }

    @Test
    void anOrderFoundAgainAsFilledIsReadUntilItsFillIsKnown() {
        UUID brokerAccountId = UUID.randomUUID();
        Instant found = Instant.parse("2026-12-29T20:33:50Z");
        ExecutionIntentEntity intent = new ExecutionIntentEntity();
        intent.id = UUID.randomUUID();
        intent.purpose = "ENTRY";
        intent.idempotencyKey = intent.id.toString();
        intent.initiatorId = UUID.randomUUID();
        intent.brokerAccountId = brokerAccountId;
        intent.instrument = "EUR/USD";
        intent.side = "BUY";
        intent.orderType = "MARKET";
        intent.quantity = new BigDecimal("1000");
        intent.status = "COMPLETED";
        intent.createdAt = intent.updatedAt = found;
        intent.expiresAt = found.plusSeconds(3600);
        intents.saveAndFlush(intent);
        BrokerOrderEntity order = new BrokerOrderEntity();
        order.id = UUID.randomUUID();
        order.intentId = intent.id;
        order.attemptId = attempt(intent.id, found);
        order.externalOrderId = "found-" + order.id;
        order.status = "FILLED";
        order.createdAt = order.updatedAt = found;
        orders.saveAndFlush(order);

        assertThat(orders.findLatestAcknowledgement(brokerAccountId)).contains(found);

        BrokerFillEntity fill = new BrokerFillEntity();
        fill.fillId = "fill-" + order.id;
        fill.brokerOrderId = order.id;
        fill.quantity = new BigDecimal("1000");
        fill.price = new BigDecimal("1.06");
        fill.fee = BigDecimal.ZERO;
        fill.executedAt = found;
        fills.saveAndFlush(fill);

        assertThat(orders.findLatestAcknowledgement(brokerAccountId)).isEmpty();
    }

    private UUID attempt(UUID intentId, Instant at) {
        ExecutionAttemptEntity attempt = new ExecutionAttemptEntity();
        attempt.id = UUID.randomUUID();
        attempt.intentId = intentId;
        attempt.attemptNumber = 1;
        attempt.status = "RECONCILED";
        attempt.createdAt = at;
        return executionAttempts.saveAndFlush(attempt).id;
    }
}
