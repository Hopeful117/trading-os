package com.hope.trading.market_data.ctrader;

import com.hope.trading.market_data.ctrader.authentication.CTraderEnvironment;
import com.hope.trading.market_data.ctrader.authentication.CTraderMarketDataProperties;
import com.hope.trading.market_data.ctrader.authentication.CTraderTokenLifecycleService;
import com.hope.trading.market_data.ctrader.authentication.CTraderTokenMaterial;
import com.hope.trading.market_data.ctrader.authentication.CTraderTokenRecord;
import com.hope.trading.market_data.ctrader.authentication.CTraderTokenStore;
import com.hope.trading.market_data.ctrader.authentication.CTraderTokenStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import java.net.http.WebSocket;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.hope.trading.ctrader.openapi.protocol.CTraderPayloadTypes.ACCOUNT_AUTH_RESPONSE;
import static com.hope.trading.ctrader.openapi.protocol.CTraderPayloadTypes.ACCOUNT_LIST_RESPONSE;
import static com.hope.trading.ctrader.openapi.protocol.CTraderPayloadTypes.APPLICATION_AUTH_RESPONSE;
import static com.hope.trading.ctrader.openapi.protocol.CTraderPayloadTypes.SYMBOL_BY_ID_RESPONSE;
import static com.hope.trading.ctrader.openapi.protocol.CTraderPayloadTypes.SYMBOL_LIST_RESPONSE;
import static com.hope.trading.ctrader.openapi.protocol.CTraderPayloadTypes.UNSUBSCRIBE_LIVE_TRENDBAR_RESPONSE;
import static com.hope.trading.ctrader.openapi.protocol.CTraderPayloadTypes.UNSUBSCRIBE_SPOTS_RESPONSE;
import static com.hope.trading.ctrader.openapi.protocol.CTraderPayloadTypes.UNSUBSCRIBE_DEPTH_QUOTES_RESPONSE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JsonWebSocketCTraderOpenApiClientTest {
    @Test
    void symbolDiagnosticsAreGatedByConfiguredAccountAndSymbol() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonWebSocketCTraderOpenApiClient client = diagnosticClient(mapper);
        var response = mapper.readTree("{\"ctidTraderAccountId\":49411967,\"symbol\":[{\"symbolId\":41,\"symbolName\":\"XAUUSD\"}]} ");

        assertThat(client.diagnoseSymbolByIdResponse(response, 49411966, 41, Map.of())).isEmpty();
        assertThat(client.diagnoseSymbolByIdResponse(response, 49411967, 40, Map.of())).isEmpty();
        assertThat(client.diagnoseSymbolByIdResponse(response, 49411967, 41, Map.of()))
                .get().extracting(JsonWebSocketCTraderOpenApiClient.SymbolByIdDiagnostic::symbolPresent)
                .isEqualTo(true);
    }

    @Test
    void symbolDiagnosticsDistinguishAbsentNullZeroAndNestedScheduleFields() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonWebSocketCTraderOpenApiClient client = diagnosticClient(mapper);
        var response = mapper.readTree("""
                {"ctidTraderAccountId":49411967,"accessToken":"must-not-appear",
                 "symbol":[{"symbolId":41,"symbolName":"XAUUSD","digits":0,"minVolume":null,"maxVolume":1000,
                 "stepVolume":0,"tradingMode":null,"scheduleTimeZone":"UTC",
                 "schedule":[{"startSecond":0}]}]}
                """);

        var diagnostic = client.diagnoseSymbolByIdResponse(response, 49411967, 41, Map.of()).orElseThrow();
        var fields = diagnostic.fields().stream().collect(java.util.stream.Collectors.toMap(
                JsonWebSocketCTraderOpenApiClient.SymbolFieldDiagnostic::name, field -> field));

        assertThat(fields.get("digits").presence()).isEqualTo("PRESENT");
        assertThat(fields.get("digits").rawValue()).isEqualTo("0");
        assertThat(fields.get("minVolume").presence()).isEqualTo("NULL");
        assertThat(fields.get("stepVolume").presence()).isEqualTo("PRESENT");
        assertThat(fields.get("stepVolume").rawValue()).isEqualTo("0");
        assertThat(fields.get("tradingMode").presence()).isEqualTo("NULL");
        assertThat(fields.get("scheduleTimeZone").mappedValue()).isEqualTo("UTC");
        assertThat(fields.get("schedule").rawValue()).isEqualTo("count:1");
        assertThat(fields.get("schedule").accepted()).isFalse();
        assertThat(diagnostic.fields().toString()).doesNotContain("must-not-appear");
    }

    private JsonWebSocketCTraderOpenApiClient diagnosticClient(ObjectMapper mapper) {
        return new JsonWebSocketCTraderOpenApiClient(new CTraderMarketDataProperties(
                CTraderEnvironment.DEMO, "client", "secret", null, null, null, "wss://fixture",
                Duration.ofSeconds(1), Duration.ofMinutes(10), Map.of(), Map.of(), Map.of(), Map.of(),
                8, 720, true, 49411967L, 41L), mock(CTraderTokenLifecycleService.class), mapper,
                null);
    }

    @Test
    void buildsSpotSubscriptionWithRepeatedSymbolAndTimestamp() {
        var payload = JsonWebSocketCTraderOpenApiClient.spotSubscriptionPayload(
                new ObjectMapper(), 49289512L, 42L);

        assertThat(payload.path("ctidTraderAccountId").asLong()).isEqualTo(49289512L);
        assertThat(payload.path("symbolId").isArray()).isTrue();
        assertThat(payload.path("symbolId").size()).isEqualTo(1);
        assertThat(payload.path("symbolId").get(0).asLong()).isEqualTo(42L);
        assertThat(payload.path("subscribeToSpotTimestamp").asBoolean()).isTrue();
    }

    @Test
    void buildsOneSpotSubscriptionForMultipleSymbols() {
        var payload = JsonWebSocketCTraderOpenApiClient.spotSubscriptionPayload(
                new ObjectMapper(), 49289512L, List.of(42L, 43L));

        assertThat(payload.path("symbolId").size()).isEqualTo(2);
        assertThat(payload.path("symbolId").get(0).asLong()).isEqualTo(42L);
        assertThat(payload.path("symbolId").get(1).asLong()).isEqualTo(43L);
    }

    @Test
    void buildsDepthSubscriptionWithRepeatedSymbol() {
        var payload = JsonWebSocketCTraderOpenApiClient.depthSubscriptionPayload(
                new ObjectMapper(), 49289512L, List.of(42L, 43L));

        assertThat(payload.path("ctidTraderAccountId").asLong()).isEqualTo(49289512L);
        assertThat(payload.path("symbolId").toString()).isEqualTo("[42,43]");
    }

    @Test
    void authenticatesCorrelatesResponsesAndDispatchesSpotEvents() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        CTraderTokenLifecycleService tokenLifecycle = mock(CTraderTokenLifecycleService.class);
        when(tokenLifecycle.requireUsableToken(true)).thenReturn(token());
        AtomicReference<WebSocket.Listener> listener = new AtomicReference<>();
        WebSocket socket = mock(WebSocket.class);
        List<Integer> requestTypes = new ArrayList<>();
        List<tools.jackson.databind.JsonNode> requests = new ArrayList<>();
        AtomicBoolean failUnsubscribe = new AtomicBoolean();
        when(socket.isOutputClosed()).thenReturn(false);
        when(socket.sendClose(anyInt(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        when(socket.sendText(anyString(), eq(true))).thenAnswer(invocation -> {
            var request = mapper.readTree(invocation.getArgument(0, String.class));
            requestTypes.add(request.path("payloadType").asInt());
            requests.add(request);
            int responseType = switch (request.path("payloadType").asInt()) {
                case 2100 -> APPLICATION_AUTH_RESPONSE;
                case 2149 -> ACCOUNT_LIST_RESPONSE;
                case 2102 -> ACCOUNT_AUTH_RESPONSE;
                case 2112 -> 2113;
                case 2114 -> SYMBOL_LIST_RESPONSE;
                case 2116 -> SYMBOL_BY_ID_RESPONSE;
                    case 2129 -> UNSUBSCRIBE_SPOTS_RESPONSE;
                    case 2158 -> UNSUBSCRIBE_DEPTH_QUOTES_RESPONSE;
                case 2136 -> UNSUBSCRIBE_LIVE_TRENDBAR_RESPONSE;
                default -> throw new IllegalStateException("unexpected request");
            };
            if (request.path("payloadType").asInt() == 2129 && failUnsubscribe.get()) {
                listener.get().onText(socket, "{\"payloadType\":2130,\"clientMsgId\":\""
                        + request.path("clientMsgId").asText()
                        + "\",\"errorCode\":\"ERR_UNSUBSCRIBE\",\"description\":\"rejected\"}", true);
                return CompletableFuture.completedFuture(null);
            }
            String payload = responseType == ACCOUNT_LIST_RESPONSE
                    ? "{\"ctidTraderAccount\":[{\"ctidTraderAccountId\":42,\"isLive\":false}]}"
                    : responseType == SYMBOL_LIST_RESPONSE
                    ? "{\"symbol\":[{\"symbolId\":42,\"symbolName\":\"EURUSD\",\"digits\":5,\"enabled\":true,\"baseAssetId\":1,\"quoteAssetId\":2,\"description\":\"Euro\"}]}"
                    : responseType == 2113
                    ? "{\"asset\":[{\"assetId\":1,\"name\":\"EUR\"},{\"assetId\":2,\"name\":\"USD\"}]}"
                    : responseType == SYMBOL_BY_ID_RESPONSE
                    ? "{\"symbol\":[{\"symbolId\":42,\"symbolName\":\"EURUSD\",\"digits\":5,\"minVolume\":1000,\"maxVolume\":100000000,\"stepVolume\":1000,\"tradingMode\":\"ENABLED\",\"scheduleTimeZone\":\"UTC\",\"schedule\":[{\"startSecond\":0,\"endSecond\":86399}]}]}"
                    : "{}";
            listener.get().onText(socket, "{\"payloadType\":" + responseType
                    + ",\"clientMsgId\":\"" + request.path("clientMsgId").asText()
                    + "\",\"payload\":" + payload + "}", true);
            return CompletableFuture.completedFuture(null);
        });
        JsonWebSocketCTraderOpenApiClient client = new JsonWebSocketCTraderOpenApiClient(
                properties(Duration.ofSeconds(1)), tokenLifecycle, mapper,
                (endpoint, timeout, webSocketListener) -> {
                    listener.set(webSocketListener);
                    webSocketListener.onOpen(socket);
                    return CompletableFuture.completedFuture(socket);
                });
        assertThat(client.listedMarkets()).containsExactly(
                new CTraderOpenApiClient.CTraderListedMarket("EURUSD", "Euro", true, "EUR", "USD"));
        CTraderOpenApiClient.CTraderSymbol listedSymbol = client.symbols().getFirst();
        assertThat(listedSymbol.minVolume()).isEqualTo(1000);
        assertThat(listedSymbol.maxVolume()).isEqualTo(100000000);
        assertThat(listedSymbol.stepVolume()).isEqualTo(1000);
        assertThat(listedSymbol.scheduleTimeZone()).isEqualTo("UTC");
        assertThat(listedSymbol.schedule()).containsExactly(new CTraderOpenApiClient.CTraderInterval(0, 86399));

        CountDownLatch eventReceived = new CountDownLatch(2);
        List<CTraderOpenApiClient.CTraderStreamEvent> events = new ArrayList<>();

        CTraderOpenApiClient.CTraderStream stream = client.openStream(event -> {
            events.add(event);
            eventReceived.countDown();
        }, () -> { });
        assertThat(stream.symbol(42).name()).isEqualTo("EURUSD");
        listener.get().onText(socket, "{\"payloadType\":2131,\"payload\":{\"symbolId\":42,\"timestamp\":1000,\"bid\":123,\"ask\":124}}", true);
        listener.get().onText(socket, "{\"payloadType\":2155,\"payload\":{\"symbolId\":42,\"newQuotes\":[{\"id\":7,\"bid\":123450,\"size\":100}],\"deletedQuotes\":[]}}", true);
        stream.unsubscribeSpots(42);
        stream.unsubscribeDepth(42);
        stream.unsubscribeLiveTrendbar(42, "M1");

        assertThat(eventReceived.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(events).hasSize(2);
        assertThat(events.get(0)).isInstanceOf(CTraderOpenApiClient.CTraderSpotEvent.class);
        assertThat(events.get(1)).isInstanceOf(CTraderOpenApiClient.CTraderDepthEvent.class);
        assertThat(requestTypes).contains(2129, 2136);
        assertThat(requests.stream().filter(request -> request.path("payloadType").asInt() == 2129)
                .findFirst().orElseThrow().path("payload").path("ctidTraderAccountId").asLong()).isEqualTo(42L);
        assertThat(requests.stream().filter(request -> request.path("payloadType").asInt() == 2129)
                .findFirst().orElseThrow().path("payload").path("symbolId").toString()).isEqualTo("[42]");
        assertThat(requests.stream().filter(request -> request.path("payloadType").asInt() == 2136)
                .findFirst().orElseThrow().path("payload").path("period").asInt()).isEqualTo(1);
        failUnsubscribe.set(true);
        assertThatThrownBy(() -> stream.unsubscribeSpots(42))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("cTrader provider rejected the request: ERR_UNSUBSCRIBE (rejected)");
        stream.close();
        verify(socket, times(3)).sendClose(anyInt(), eq("done"));
    }

    @Test
    void closesSessionWhenAuthenticationResponseTimesOut() {
        CTraderTokenLifecycleService tokenLifecycle = mock(CTraderTokenLifecycleService.class);
        when(tokenLifecycle.requireUsableToken(true)).thenReturn(token());
        WebSocket socket = mock(WebSocket.class);
        when(socket.isOutputClosed()).thenReturn(false);
        when(socket.sendClose(anyInt(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        JsonWebSocketCTraderOpenApiClient client = new JsonWebSocketCTraderOpenApiClient(
                properties(Duration.ofMillis(20)), tokenLifecycle, new ObjectMapper(),
                (endpoint, timeout, listener) -> {
                    listener.onOpen(socket);
                    return CompletableFuture.completedFuture(socket);
                });

        assertThatThrownBy(() -> client.openStream(event -> { }, () -> { }))
                .isInstanceOf(com.hope.trading.market_data.exception.MarketDataProviderException.class)
                .hasMessage("cTrader Open API response timed out");
        verify(socket).sendClose(anyInt(), eq("done"));
    }

    @Test
    void listenerQueuesResponsesAndSignalsTransportFailures() throws Exception {
        ArrayBlockingQueue<String> messages = new ArrayBlockingQueue<>(2);
        List<String> events = new ArrayList<>();
        var terminated = new CountDownLatch(1);
        WebSocket.Listener listener = new JsonWebSocketCTraderOpenApiClient.Listener(messages,
                node -> events.add(node.path("payloadType").asText()), terminated::countDown,
                "diagnostic", "session", "fixture", 443);
        WebSocket socket = mock(WebSocket.class);

        listener.onText(socket, "{\"payloadType\":2101,\"clientMsgId\":\"1\",\"payload\":{}}", true);
        listener.onText(socket, "{\"payloadType\":2131,\"payload\":{}}", true);
        listener.onError(socket, new IllegalStateException("transport"));

        assertThat(messages).hasSize(1);
        assertThat(events).containsExactly("2131");
        assertThat(terminated.await(2, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void sendsHeartbeatsWhileTheStreamIsOpenAndNoneAfterItIsClosed() throws Exception {
        AuthenticatedSocket fixture = new AuthenticatedSocket();
        CTraderOpenApiClient.CTraderStream stream = fixture.client.openStream(event -> { }, () -> { });

        assertThat(fixture.heartbeats.tryAcquire(2, 5, TimeUnit.SECONDS)).isTrue();
        stream.close();
        Thread.sleep(60);
        fixture.heartbeats.drainPermits();

        assertThat(fixture.heartbeats.tryAcquire(200, TimeUnit.MILLISECONDS)).isFalse();
    }

    @Test
    void aFailedHeartbeatEndsTheStream() throws Exception {
        AuthenticatedSocket fixture = new AuthenticatedSocket();
        CountDownLatch terminated = new CountDownLatch(1);
        fixture.failHeartbeat.set(true);

        fixture.client.openStream(event -> { }, terminated::countDown);

        assertThat(terminated.await(5, TimeUnit.SECONDS)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {2147, 2148, 2164})
    void anAccountSessionEndedByTheProviderEndsTheStream(int payloadType) throws Exception {
        AuthenticatedSocket fixture = new AuthenticatedSocket();
        CountDownLatch terminated = new CountDownLatch(1);
        fixture.client.openStream(event -> { }, terminated::countDown);

        fixture.listener.get().onText(fixture.socket, "{\"payloadType\":" + payloadType + ",\"payload\":{}}", true);

        assertThat(terminated.await(2, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void providerHeartbeatsProveTheConnectionIsAliveAndAreNotQueued() throws Exception {
        ArrayBlockingQueue<String> messages = new ArrayBlockingQueue<>(1);
        AtomicBoolean terminated = new AtomicBoolean();
        var listener = new JsonWebSocketCTraderOpenApiClient.Listener(messages, node -> { },
                () -> terminated.set(true), "diagnostic", "session", "fixture", 443);
        Thread.sleep(30);
        assertThat(listener.silence()).isGreaterThanOrEqualTo(Duration.ofMillis(30));

        for (int i = 0; i < 3; i++) {
            listener.onText(mock(WebSocket.class), "{\"payloadType\":51,\"payload\":{}}", true);
        }

        assertThat(listener.silence()).isLessThan(Duration.ofSeconds(5));
        assertThat(messages).isEmpty();
        assertThat(terminated).isFalse();
    }

    /** A socket that accepts the authentication and counts the heartbeats, sent every 20 milliseconds. */
    private final class AuthenticatedSocket {
        private final AtomicReference<WebSocket.Listener> listener = new AtomicReference<>();
        private final Semaphore heartbeats = new Semaphore(0);
        private final AtomicBoolean failHeartbeat = new AtomicBoolean();
        private final WebSocket socket = mock(WebSocket.class);
        private final JsonWebSocketCTraderOpenApiClient client;

        private AuthenticatedSocket() {
            ObjectMapper mapper = new ObjectMapper();
            CTraderTokenLifecycleService tokenLifecycle = mock(CTraderTokenLifecycleService.class);
            when(tokenLifecycle.requireUsableToken(true)).thenReturn(token());
            when(socket.sendClose(anyInt(), anyString())).thenReturn(CompletableFuture.completedFuture(null));
            when(socket.sendText(anyString(), eq(true))).thenAnswer(invocation -> {
                var request = mapper.readTree(invocation.getArgument(0, String.class));
                int type = request.path("payloadType").asInt();
                if (type == 51) {
                    if (failHeartbeat.get()) return CompletableFuture.failedFuture(new java.io.IOException("lost"));
                    heartbeats.release();
                    return CompletableFuture.completedFuture(socket);
                }
                String payload = type == 2149
                        ? "{\"ctidTraderAccount\":[{\"ctidTraderAccountId\":42,\"isLive\":false}]}" : "{}";
                listener.get().onText(socket, "{\"payloadType\":" + (type + 1) + ",\"clientMsgId\":\""
                        + request.path("clientMsgId").asText() + "\",\"payload\":" + payload + "}", true);
                return CompletableFuture.completedFuture(socket);
            });
            client = new JsonWebSocketCTraderOpenApiClient(properties(Duration.ofSeconds(1)), tokenLifecycle, mapper,
                    (endpoint, timeout, webSocketListener) -> {
                        listener.set(webSocketListener);
                        return CompletableFuture.completedFuture(socket);
                    }, Duration.ofMillis(20));
        }
    }

    private CTraderTokenStore.StoredCTraderToken token() {
        var record = new CTraderTokenRecord(UUID.randomUUID(), CTraderEnvironment.DEMO, 42L, 1,
                Instant.now().plusSeconds(60), Instant.now(), CTraderTokenStatus.ACTIVE);
        return new CTraderTokenStore.StoredCTraderToken(record,
                new CTraderTokenMaterial("access".toCharArray(), "refresh".toCharArray(), record.expiresAt()));
    }

    private CTraderMarketDataProperties properties(Duration timeout) {
        return new CTraderMarketDataProperties(CTraderEnvironment.DEMO, "client", "secret",
                "wss://fixture", timeout, Map.of());
    }
}
