package com.hope.trading.trading_core.positionclose;

import com.hope.trading.trading_core.positionclose.application.port.BrokerPositionClosePort;
import com.hope.trading.trading_core.positionclose.application.port.BrokerPositionClosePort.BrokerCloseResponse;
import com.hope.trading.trading_core.positionclose.application.port.BrokerPositionClosePort.BrokerReconcileResponse;
import com.hope.trading.trading_core.positionclose.application.port.BrokerPositionClosePort.ResolveTargetResponse;
import com.hope.trading.trading_core.positionclose.application.service.PositionCloseConflictException;
import com.hope.trading.trading_core.positionclose.application.service.PositionCloseService;
import com.hope.trading.trading_core.positionclose.domain.model.PositionCloseCommand;
import com.hope.trading.trading_core.positionclose.domain.model.PositionCloseStatus;
import com.hope.trading.trading_core.positionclose.infrastructure.persistence.JpaPositionCloseCommandRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The record of a close, with real transactions and the real unique indexes. */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class PositionClosePostgresIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @Autowired PositionCloseService service;
    @Autowired JpaPositionCloseCommandRepository closes;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean BrokerPositionClosePort broker;

    private final UUID userId = UUID.randomUUID();
    private final UUID accountId = UUID.randomUUID();
    private final UUID brokerAccountId = UUID.randomUUID();

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @BeforeEach
    void setUp() {
        jdbc.update("insert into users(user_id,username,password,email,role) values(?,?,?,?,?)",
                userId, "close-" + userId, "x", userId + "@test.local", "ROLE_USER");
        jdbc.update("insert into broker_account(id,owner_id,provider_registration_reference,execution_mode,"
                        + "connection_status,display_name,created_at,updated_at,version)"
                        + " values(?,?,?,'LIVE','CONNECTED','FTMO',now(),now(),0)",
                brokerAccountId, userId, UUID.randomUUID());
        jdbc.update("insert into accounts(account_id,name,base_currency,peak_equity,equity,user_id,broker_account_id)"
                + " values(?,?,?,?,?,?,?)", accountId, "FTMO", "EUR", 100000, 100000, userId, brokerAccountId);
        // Like cTrader: the scope is different at each reading.
        when(broker.resolveTarget(brokerAccountId, "42")).thenAnswer(call ->
                new ResolveTargetResponse(brokerAccountId, "CTRADER|1001|42|EURUSD|1000|" + UUID.randomUUID()));
    }

    @Test
    void theRequestIsStoredBeforeTheBrokerIsCalled() {
        when(broker.executeClose(eq(brokerAccountId), any(), any(), any())).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(storedStatus("key-stored" + accountId)).isEqualTo("SUBMITTED");
            return new BrokerCloseResponse("ACKNOWLEDGED", "order-1", "corr", "ACKNOWLEDGED", null);
        });

        PositionCloseCommand close = close("key-stored" + accountId);

        assertThat(close.status).isEqualTo(PositionCloseStatus.ACKNOWLEDGED);
        assertThat(storedStatus("key-stored" + accountId)).isEqualTo("ACKNOWLEDGED");
        assertThat(closes.findLatestAcceptance(brokerAccountId)).isPresent();
    }

    @Test
    void anInterruptedCloseIsStillVisibleAndCanBeCheckedThenClosedAgain() {
        when(broker.executeClose(eq(brokerAccountId), any(), any(), any()))
                .thenThrow(new OutOfMemoryError("the service stops here"))
                .thenReturn(new BrokerCloseResponse("ACKNOWLEDGED", "order-2", "corr", "ACKNOWLEDGED", null));
        assertThatThrownBy(() -> close("key-crash" + accountId)).isInstanceOf(OutOfMemoryError.class);

        PositionCloseCommand unfinished = service.findUnfinished(userId, accountId).getFirst();
        assertThat(unfinished.status).isEqualTo(PositionCloseStatus.SUBMITTED);
        assertThatThrownBy(() -> service.reconcile(userId, unfinished.id))
                .isInstanceOf(PositionCloseConflictException.class);
        assertThatThrownBy(() -> close("key-second" + accountId)).isInstanceOf(PositionCloseConflictException.class);

        jdbc.update("update position_close_command set attempted_at = attempted_at - interval '3 minutes' where id = ?",
                unfinished.id);
        when(broker.reconcileClose(eq(brokerAccountId), eq(unfinished.resolvedMutationScope), any(), any(Instant.class)))
                .thenReturn(new BrokerReconcileResponse("INCONCLUSIVE", "INCONCLUSIVE: LATE"))
                .thenReturn(new BrokerReconcileResponse("X", "COMMAND_CONFIRMED_NOT_EXECUTED", null, true));

        assertThat(service.reconcile(userId, unfinished.id).status).isEqualTo(PositionCloseStatus.SUBMITTED);
        assertThat(service.reconcile(userId, unfinished.id).status).isEqualTo(PositionCloseStatus.NOT_EXECUTED);
        assertThat(service.findUnfinished(userId, accountId)).isEmpty();
        assertThat(close("key-third" + accountId).status).isEqualTo(PositionCloseStatus.ACKNOWLEDGED);
    }

    @Test
    void twoClosesAtTheSameTimeSendOnlyOne() throws Exception {
        CyclicBarrier bothResolved = new CyclicBarrier(2);
        when(broker.resolveTarget(brokerAccountId, "42")).thenAnswer(call -> {
            bothResolved.await(10, TimeUnit.SECONDS);
            return new ResolveTargetResponse(brokerAccountId, "CTRADER|1001|42|EURUSD|1000|" + UUID.randomUUID());
        });
        when(broker.executeClose(eq(brokerAccountId), any(), any(), any()))
                .thenReturn(new BrokerCloseResponse("UNKNOWN", null, null, "UNKNOWN", "LOST"));

        try (var threads = Executors.newFixedThreadPool(2)) {
            var results = Stream.of("key-a", "key-b")
                    .map(key -> threads.submit((Callable<Object>) () -> {
                        try {
                            return close(key + accountId).status;
                        } catch (PositionCloseConflictException exception) {
                            return "REFUSED";
                        }
                    })).toList();
            assertThat(java.util.List.of(results.get(0).get(), results.get(1).get()))
                    .containsExactlyInAnyOrder(PositionCloseStatus.UNKNOWN, "REFUSED");
        }
        verify(broker, times(1)).executeClose(eq(brokerAccountId), any(), any(), any());
    }

    private PositionCloseCommand close(String key) {
        return service.close(userId, accountId, "42", key);
    }

    private String storedStatus(String key) {
        return jdbc.queryForObject("select status from position_close_command where idempotency_key = ?",
                String.class, key);
    }
}
