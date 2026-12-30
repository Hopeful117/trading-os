package com.hope.trading.gateway;

import com.hope.trading.gateway.dto.UserAuthenticationDto;
import com.hope.trading.gateway.helper.Role;
import com.hope.trading.gateway.security.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** Browsers can only put the token of a WebSocket in its address, which ends up in logs. */
@ExtendWith(OutputCaptureExtension.class)
class GatewayWebSocketTokenTest {

    private static final String SECRET = "YWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFh";
    private static final String QUERY = "symbol=EUR%2FUSD&type=TICKER";

    private final BlockingQueue<List<String>> received = new LinkedBlockingQueue<>();
    private final CountDownLatch closed = new CountDownLatch(1);
    private volatile boolean refuse;
    private ServerSocket marketData;
    private ConfigurableApplicationContext gateway;
    private String token;

    @BeforeEach
    void start() throws Exception {
        marketData = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread.ofVirtual().start(this::serveMarketData);
        gateway = new SpringApplicationBuilder(GatewayApplication.class)
                .profiles("test")
                .initializers(context -> context.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("overrides", Map.of(
                                "server.port", "0",
                                "gateway.targets.market-data-ws",
                                "ws://127.0.0.1:" + marketData.getLocalPort(),
                                "logging.level.com.hope.trading", "DEBUG",
                                "security.jwt.secret", SECRET))))
                .run();
        token = gateway.getBean(JwtService.class).generateToken(UserAuthenticationDto.builder()
                .userId(UUID.randomUUID()).username("trader").email("trader@example.com")
                .role(Role.ROLE_USER).build());
    }

    @AfterEach
    void stop() throws IOException {
        gateway.close();
        marketData.close();
    }

    @Test
    void opensTheStreamWithoutPassingTheTokenInTheAddress(CapturedOutput output) throws Exception {
        WebSocket socket = open(QUERY + "&access_token=" + token + "&marketId=m-1");
        List<String> request = received.poll(10, TimeUnit.SECONDS);
        socket.abort();

        assertThat(request).isNotNull();
        assertThat(request.getFirst())
                .isEqualTo("GET /ws/market-data?" + QUERY + "&marketId=m-1 HTTP/1.1");
        assertThat(output.getAll()).doesNotContain(token);
    }

    @Test
    void doesNotLogTheTokenWhenMarketDataRefusesTheConnection(CapturedOutput output) throws Exception {
        refuse = true;
        assertClosedByTheGateway();
        assertThat(output.getAll()).contains("path=/ws/market-data").doesNotContain(token);
    }

    @Test
    void doesNotLogTheTokenWhenMarketDataIsStopped(CapturedOutput output) throws Exception {
        marketData.close();
        assertClosedByTheGateway();
        assertThat(output.getAll()).contains("path=/ws/market-data").doesNotContain(token);
    }

    @Test
    void stillRefusesAConnectionWithoutAValidToken(CapturedOutput output) {
        assertThat(statusOf(QUERY)).isEqualTo(401);
        assertThat(statusOf(QUERY + "&access_token=wrong-token")).isEqualTo(401);
        assertThat(received).isEmpty();
        assertThat(output.getAll()).doesNotContain("wrong-token");
    }

    /** The Gateway accepts the browser first, then closes when Market Data does not answer. */
    private void assertClosedByTheGateway() throws Exception {
        open(QUERY + "&access_token=" + token);
        assertThat(closed.await(10, TimeUnit.SECONDS)).isTrue();
    }

    private WebSocket open(String query) throws Exception {
        String port = gateway.getEnvironment().getProperty("local.server.port");
        return HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/market-data?" + query),
                        new WebSocket.Listener() {
                            @Override
                            public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
                                closed.countDown();
                                return null;
                            }

                            @Override
                            public void onError(WebSocket socket, Throwable error) {
                                closed.countDown();
                            }
                        })
                .get(10, TimeUnit.SECONDS);
    }

    private int statusOf(String query) {
        Exception failure = catchThrowableOfType(Exception.class, () -> open(query));
        Throwable cause = failure.getCause() instanceof CompletionException wrapped
                ? wrapped.getCause() : failure.getCause();
        assertThat(cause).isInstanceOf(WebSocketHandshakeException.class);
        return ((WebSocketHandshakeException) cause).getResponse().statusCode();
    }

    private void serveMarketData() {
        while (!marketData.isClosed()) {
            try {
                var connection = marketData.accept();
                var reader = new BufferedReader(new InputStreamReader(
                        connection.getInputStream(), StandardCharsets.US_ASCII));
                List<String> request = new ArrayList<>();
                for (String line = reader.readLine(); line != null && !line.isEmpty(); line = reader.readLine()) {
                    request.add(line);
                }
                received.add(request);
                connection.getOutputStream().write(answer(request).getBytes(StandardCharsets.US_ASCII));
                connection.getOutputStream().flush();
                if (refuse) connection.close();
            } catch (Exception stopped) {
                // The test closed the server or the connection.
            }
        }
    }

    private String answer(List<String> request) throws Exception {
        if (refuse) return "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
        String key = request.stream().filter(line -> line.toLowerCase().startsWith("sec-websocket-key:"))
                .findFirst().orElseThrow().split(":", 2)[1].trim();
        String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
        return "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
    }
}
