package com.hope.trading.broker_service.ctrader.protocol;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.broker_service.broker.domain.model.BrokerModels;
import com.hope.trading.broker_service.connection.application.BrokerConnectionRepository;
import com.hope.trading.broker_service.connection.domain.BrokerConnection;
import com.hope.trading.broker_service.connection.domain.BrokerPermission;
import com.hope.trading.broker_service.connection.domain.BrokerProviderId;
import com.hope.trading.broker_service.ctrader.authentication.CTraderRequestSafetyGuard;
import com.hope.trading.broker_service.ctrader.authentication.CTraderToken;
import com.hope.trading.broker_service.ctrader.authentication.CTraderTokenCodec;
import com.hope.trading.broker_service.ctrader.authentication.JsonWebSocketCTraderOpenApiClient;
import com.hope.trading.broker_service.ctrader.config.CTraderProperties;
import com.hope.trading.broker_service.ctrader.config.CTraderSafetyProperties;
import com.hope.trading.broker_service.ctrader.execution.CTraderExecutionCapability;
import com.hope.trading.broker_service.ctrader.position.CTraderPositionManagementCapability;
import com.hope.trading.broker_service.secret.application.SecretReader;
import com.hope.trading.broker_service.secret.domain.PlainSecret;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Exercises the cTrader adapter over a local WebSocket with documented message shapes. */
class CTraderExecutionProtocolTest {
    private static final UUID ACCOUNT = UUID.randomUUID();
    private static final String KEY = "idempotency-key";
    private static final String CLIENT_ORDER_ID =
            UUID.nameUUIDFromBytes(KEY.getBytes(StandardCharsets.UTF_8)).toString();
    private static final int NEW_ORDER = 2106;
    private static final int CLOSE_POSITION = 2110;
    private static final int EXECUTION_EVENT = 2126;
    private static final int ORDER_ERROR = 2132;
    private static final int RECONCILE = 2124;
    private static final int ORDER_LIST = 2175;

    private final OffsetClock clock = new OffsetClock();
    private FakeCTraderServer server;
    private CTraderExecutionCapability execution;
    private CTraderPositionManagementCapability positions;

    @BeforeEach
    void start() throws Exception {
        server = new FakeCTraderServer();
        server.reply(ORDER_LIST, 2176, "{\"order\":[],\"hasMore\":false}");
        var properties = new CTraderProperties("client", "secret", "redirect", "auth", "demo", "token",
                server.endpoint(), 600);
        var safetyProperties = new CTraderSafetyProperties(true, true, 1000, 700, 800,
                Duration.ofMinutes(20), Duration.ofMinutes(30));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        var guard = new CTraderRequestSafetyGuard(jdbc, safetyProperties, Clock.systemUTC());
        var client = new JsonWebSocketCTraderOpenApiClient(properties, guard, new ObjectMapper());
        Instant now = clock.instant();
        BrokerConnection connection = BrokerConnection.create(ACCOUNT, UUID.randomUUID(),
                BrokerProviderId.CTRADER, now);
        connection.bindExternalAccount("1001", "demo", now);
        connection.connected(UUID.randomUUID(), Set.of(BrokerPermission.READ_ACCOUNT, BrokerPermission.TRADE),
                "1001", null, now);
        connection.confirmProviderAccountEnvironment(false, now);
        var connections = mock(BrokerConnectionRepository.class);
        when(connections.findByBrokerAccountId(ACCOUNT)).thenReturn(Optional.of(connection));
        var secrets = mock(SecretReader.class);
        when(secrets.read(any())).thenAnswer(invocation -> new PlainSecret(CTraderTokenCodec.encode(
                new CTraderToken("access", "refresh", now.plus(Duration.ofDays(30))))));
        execution = new CTraderExecutionCapability(connections, secrets, client, properties, clock, safetyProperties);
        positions = new CTraderPositionManagementCapability(connections, secrets, client, properties, guard, clock);
    }

    @AfterEach
    void stop() throws Exception {
        server.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"2", "3", "11", "\"ORDER_ACCEPTED\"", "\"ORDER_FILLED\""})
    void acceptedOrderIsAcknowledgedWithItsProviderIdentity(String executionType) {
        server.reply(NEW_ORDER, EXECUTION_EVENT,
                "{\"executionType\":" + executionType + ",\"order\":{\"orderId\":555}}");

        assertThat(submit()).isEqualTo(new BrokerModels.Acknowledged("555", attempt.toString()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"executionType\":7,\"order\":{\"orderId\":555}}",
            "{\"executionType\":\"ORDER_REJECTED\",\"order\":{\"orderId\":555}}",
            "{\"executionType\":2,\"errorCode\":\"NOT_ENOUGH_MONEY\",\"order\":{\"orderId\":555}}"})
    void refusalCarryingAnOrderIsNotAnAcceptance(String event) {
        server.reply(NEW_ORDER, EXECUTION_EVENT, event);

        assertThat(submit()).isInstanceOf(BrokerModels.Rejected.class);
    }

    @Test
    void explicitProviderErrorIsRejectedWithItsCode() {
        server.reply(NEW_ORDER, ORDER_ERROR, "{\"errorCode\":\"NOT_ENOUGH_MONEY\"}");

        assertThat(submit()).isEqualTo(new BrokerModels.Rejected(null, "CTRADER_REFUSED_NOT_ENOUGH_MONEY"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"executionType\":2}",
            "{\"executionType\":2,\"order\":{}}",
            "{\"executionType\":5,\"order\":{\"orderId\":555}}",
            "{\"order\":{\"orderId\":555}}",
            "{\"ctidTraderAccountId\":9999,\"executionType\":2,\"order\":{\"orderId\":555}}"})
    void unusableAnswerAfterSendingIsUnknown(String event) {
        server.reply(NEW_ORDER, EXECUTION_EVENT, event);

        assertThat(submit()).isInstanceOf(BrokerModels.Unknown.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"TIMEOUT_ERROR", "UNKNOWN_ERROR"})
    void ambiguousProviderErrorIsUnknown(String code) {
        server.reply(NEW_ORDER, 50, "{\"errorCode\":\"" + code + "\"}");

        assertThat(submit()).isInstanceOf(BrokerModels.Unknown.class);
    }

    @Test
    void accountDisconnectAfterSendingIsUnknown() {
        server.reply(NEW_ORDER, 2164, "{\"reason\":\"maintenance\"}");

        assertThat(submit()).isInstanceOf(BrokerModels.Unknown.class);
    }

    @Test
    void generalErrorWithACodeIsRejectedAndWithoutACodeIsUnknown() {
        server.reply(NEW_ORDER, 2142, "{\"errorCode\":\"MARKET_CLOSED\"}");
        assertThat(submit()).isEqualTo(new BrokerModels.Rejected(null, "CTRADER_REFUSED_MARKET_CLOSED"));

        server.reply(NEW_ORDER, 2142, "{\"description\":\"no code\"}");
        assertThat(submit()).isInstanceOf(BrokerModels.Unknown.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"TIMEOUT_ERROR", "UNKNOWN_ERROR"})
    void ambiguousGeneralErrorIsUnknown(String code) {
        server.reply(NEW_ORDER, 2142, "{\"errorCode\":\"" + code + "\"}");

        assertThat(submit()).isInstanceOf(BrokerModels.Unknown.class);
    }

    @Test
    void lostAnswerAfterSendingIsUnknown() {
        server.dropConnectionOn(NEW_ORDER);

        assertThat(submit()).isInstanceOf(BrokerModels.Unknown.class);
        assertThat(server.received(NEW_ORDER)).hasSize(1);
    }

    @Test
    void failureBeforeSendingIsRejected() {
        server.reply(2116, 50, "{\"errorCode\":\"TIMEOUT_ERROR\"}");

        assertThat(submit()).isInstanceOf(BrokerModels.Rejected.class);
        assertThat(server.received(NEW_ORDER)).isEmpty();
    }

    @Test
    void newAccountWithOmittedDealListCanSubmit() {
        server.reply(2133, 2134, "{\"hasMore\":false}");
        server.reply(NEW_ORDER, EXECUTION_EVENT, "{\"executionType\":2,\"order\":{\"orderId\":555}}");

        assertThat(submit()).isInstanceOf(BrokerModels.Acknowledged.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"hasMore\":true}", "{\"deal\":{},\"hasMore\":false}"})
    void truncatedOrMalformedDealListStillBlocks(String deals) {
        server.reply(2133, 2134, deals);

        assertThat(submit()).isInstanceOf(BrokerModels.Rejected.class);
        assertThat(server.received(NEW_ORDER)).isEmpty();
    }

    @Test
    void pendingOrderWithoutExecutedVolumeDoesNotBlock() {
        server.reply(RECONCILE, 2125, """
                {"order":[{"orderId":9,"orderStatus":1,"tradeData":{"symbolId":7,"volume":1000}}]}""");
        server.reply(NEW_ORDER, EXECUTION_EVENT, "{\"executionType\":2,\"order\":{\"orderId\":555}}");

        assertThat(submit()).isInstanceOf(BrokerModels.Acknowledged.class);
    }

    @Test
    void filledOrderWithoutExecutedVolumeStillBlocks() {
        server.reply(RECONCILE, 2125, """
                {"order":[{"orderId":9,"orderStatus":2,"tradeData":{"symbolId":7,"volume":1000}}]}""");

        assertThat(submit()).isInstanceOf(BrokerModels.Rejected.class);
    }

    @Test
    void filledOrderIsReconciledFromHistory() {
        server.reply(ORDER_LIST, 2176, history(CLIENT_ORDER_ID, 2, false));

        assertThat(reconcile()).isEqualTo(
                new BrokerModels.ReconciledOrder("555", attempt.toString(), BrokerModels.OrderStatus.FILLED));
    }

    @Test
    void historyOverridesTheEarlierPendingView() {
        server.reply(RECONCILE, 2125, "{\"order\":[" + order(CLIENT_ORDER_ID, 1) + "]}");
        server.reply(ORDER_LIST, 2176, history(CLIENT_ORDER_ID, 2, false));

        assertThat(reconcile()).isEqualTo(
                new BrokerModels.ReconciledOrder("555", attempt.toString(), BrokerModels.OrderStatus.FILLED));
    }

    @Test
    void pendingOrderIsReconciled() {
        server.reply(RECONCILE, 2125, "{\"order\":[" + order(CLIENT_ORDER_ID, 1) + "]}");

        assertThat(reconcile()).isEqualTo(
                new BrokerModels.ReconciledOrder("555", attempt.toString(), BrokerModels.OrderStatus.ACKNOWLEDGED));
    }

    @Test
    void absenceIsConfirmedOnlyAfterTheSettlingDelay() {
        server.reply(NEW_ORDER, 2164, "{}");
        submit();
        server.reply(ORDER_LIST, 2176, history("another-order", 2, false));

        clock.advance(Duration.ofSeconds(55));
        assertThat(reconcile()).isEqualTo(new BrokerModels.Inconsistent("CTRADER_ORDER_ABSENCE_NOT_SETTLED"));
        clock.advance(Duration.ofSeconds(10));
        assertThat(reconcile()).isInstanceOf(BrokerModels.ConfirmedAbsent.class);
    }

    @Test
    void absenceIsNeverConfirmedWhenTheAttemptTimeIsUnknown() {
        assertThat(reconcile()).isEqualTo(new BrokerModels.Inconsistent("CTRADER_ORDER_ABSENCE_NOT_SETTLED"));
    }

    @Test
    void absenceIsNotConfirmedOutsideTheHistoryWindow() {
        server.reply(NEW_ORDER, 2164, "{}");
        submit();

        clock.advance(Duration.ofDays(8));
        assertThat(reconcile()).isInstanceOf(BrokerModels.Inconsistent.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"hasMore\":true,\"order\":[]}", "{\"hasMore\":false}",
            "{\"hasMore\":false,\"order\":{}}"})
    void incompleteHistoryNeverConfirmsAbsence(String orders) {
        server.reply(NEW_ORDER, 2164, "{}");
        submit();
        clock.advance(Duration.ofMinutes(2));
        server.reply(ORDER_LIST, 2176, orders);

        assertThat(reconcile()).isEqualTo(new BrokerModels.Inconsistent("CTRADER_ORDER_HISTORY_INCOMPLETE"));
    }

    @Test
    void closeWithLostAnswerIsUnknownAndRefusalIsRejected() {
        server.reply(2187, 2188, """
                {"moneyDigits":2,"positionUnrealizedPnL":[{"positionId":10,"grossUnrealizedPnL":1,"netUnrealizedPnL":1}]}""");
        server.reply(CLOSE_POSITION, 2164, "{}");
        server.reply(RECONCILE, 2125, """
                {"position":[{"positionId":10,"price":1.1,"usedMargin":100,"tradeData":{"symbolId":7,"volume":1000,"tradeSide":1}}]}""");
        assertThat(close()).isInstanceOf(BrokerModels.CloseUnknown.class);

        server.reply(CLOSE_POSITION, EXECUTION_EVENT, "{\"executionType\":7,\"order\":{\"orderId\":12}}");
        assertThat(close()).isInstanceOf(BrokerModels.CloseRejected.class);

        server.reply(CLOSE_POSITION, 2142, "{\"errorCode\":\"MARKET_CLOSED\"}");
        assertThat(close()).isEqualTo(new BrokerModels.CloseRejected(null, "CTRADER_REFUSED_MARKET_CLOSED"));

        server.reply(CLOSE_POSITION, EXECUTION_EVENT, "{\"executionType\":2,\"order\":{\"orderId\":12}}");
        assertThat(close()).isInstanceOf(BrokerModels.CloseAcknowledged.class);
    }

    private final UUID attempt = UUID.randomUUID();

    private BrokerModels.ExecutionResult submit() {
        return execution.execute(new BrokerModels.ExecutionRequest(UUID.randomUUID(), attempt, KEY, ACCOUNT,
                "EUR/USD", BrokerModels.Side.BUY, BrokerModels.OrderType.MARKET, BigDecimal.TEN, null,
                new BigDecimal("1.09000"), List.of(), new BigDecimal("1.10000"), "OPEN", true, clock.instant()));
    }

    private BrokerModels.ReconciliationResult reconcile() {
        return execution.reconcile(new BrokerModels.ReconciliationRequest(UUID.randomUUID(), attempt, KEY, ACCOUNT));
    }

    private BrokerModels.CloseResult close() {
        var target = positions.resolveTarget(new BrokerModels.ResolveTargetRequest(ACCOUNT, "10"));
        return positions.executeClose(new BrokerModels.ExecuteCloseRequest(ACCOUNT, target.resolvedMutationScope(),
                "close-key"));
    }

    private String history(String clientOrderId, int status, boolean hasMore) {
        return "{\"order\":[" + order(clientOrderId, status) + "],\"hasMore\":" + hasMore + "}";
    }

    private String order(String clientOrderId, int status) {
        return "{\"orderId\":555,\"clientOrderId\":\"" + clientOrderId + "\",\"orderStatus\":" + status
                + ",\"executedVolume\":1000,\"tradeData\":{\"symbolId\":7,\"volume\":1000,\"tradeSide\":1}}";
    }

    private static final class OffsetClock extends Clock {
        private Duration offset = Duration.ZERO;

        void advance(Duration value) {
            offset = offset.plus(value);
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return Instant.now().plus(offset); }
    }
}
