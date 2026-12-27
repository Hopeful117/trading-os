package com.hope.trading.broker_service.ctrader.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Local WebSocket peer that answers with documented cTrader JSON messages. */
final class FakeCTraderServer implements AutoCloseable {
    private static final long ACCOUNT_ID = 1001;

    private final ObjectMapper mapper = new ObjectMapper();
    private final ServerSocket server;
    private final Map<Integer, Reply> replies = new ConcurrentHashMap<>();
    private final List<JsonNode> received = new CopyOnWriteArrayList<>();

    private record Reply(int payloadType, String payload, boolean dropConnection) { }

    FakeCTraderServer() throws IOException {
        server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        reply(2100, 2101, "{}");
        reply(2102, 2103, "{}");
        reply(2121, 2122, """
                {"trader":{"balance":5000000,"moneyDigits":2,"depositAssetId":1}}""");
        reply(2112, 2113, """
                {"asset":[{"assetId":1,"name":"USD"}]}""");
        reply(2114, 2115, """
                {"symbol":[{"symbolId":7,"symbolName":"EURUSD"}]}""");
        reply(2116, 2117, """
                {"symbol":[{"symbolId":7,"digits":5,"pipPosition":4,"minVolume":100,
                  "maxVolume":100000000,"stepVolume":100,"lotSize":10000000}]}""");
        reply(2124, 2125, "{}");
        reply(2187, 2188, """
                {"moneyDigits":2}""");
        reply(2133, 2134, """
                {"deal":[],"hasMore":false}""");
        Thread.ofVirtual().start(this::acceptConnections);
    }

    /** The path satisfies the client's demo-endpoint check without any external host. */
    String endpoint() {
        return "ws://127.0.0.1:" + server.getLocalPort() + "/demo.ctraderapi.com";
    }

    void reply(int requestType, int responseType, String payload) {
        replies.put(requestType, new Reply(responseType, payload, false));
    }

    void ignore(int requestType) {
        replies.remove(requestType);
    }

    void dropConnectionOn(int requestType) {
        replies.put(requestType, new Reply(0, "{}", true));
    }

    List<JsonNode> received(int payloadType) {
        return received.stream().filter(message -> message.path("payloadType").asInt() == payloadType).toList();
    }

    @Override
    public void close() throws IOException {
        server.close();
    }

    private void acceptConnections() {
        while (!server.isClosed()) {
            try {
                Socket socket = server.accept();
                Thread.ofVirtual().start(() -> serve(socket));
            } catch (IOException closed) {
                return;
            }
        }
    }

    private void serve(Socket socket) {
        try (socket) {
            DataInputStream input = new DataInputStream(socket.getInputStream());
            OutputStream output = socket.getOutputStream();
            output.write(handshake(input).getBytes(StandardCharsets.US_ASCII));
            output.flush();
            while (true) {
                int opcode = input.readUnsignedByte() & 0x0F;
                byte[] body = body(input);
                if (opcode == 8) {
                    write(output, 8, body);
                    return;
                }
                if (opcode != 1) continue;
                JsonNode message = mapper.readTree(body);
                received.add(message);
                Reply reply = replies.get(message.path("payloadType").asInt());
                if (reply == null) continue;
                if (reply.dropConnection()) return;
                ObjectNode payload = (ObjectNode) mapper.readTree(reply.payload());
                if (!payload.has("ctidTraderAccountId")) payload.put("ctidTraderAccountId", ACCOUNT_ID);
                ObjectNode envelope = mapper.createObjectNode()
                        .put("clientMsgId", message.path("clientMsgId").asText())
                        .put("payloadType", reply.payloadType());
                envelope.set("payload", payload);
                write(output, 1, mapper.writeValueAsBytes(envelope));
            }
        } catch (IOException disconnected) {
            // The client closed the session.
        }
    }

    private String handshake(DataInputStream input) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        while (true) {
            int value = input.readUnsignedByte();
            if (value == '\r') continue;
            if (value != '\n') {
                line.append((char) value);
                continue;
            }
            if (line.isEmpty()) break;
            lines.add(line.toString());
            line.setLength(0);
        }
        String key = lines.stream().filter(value -> value.toLowerCase().startsWith("sec-websocket-key:"))
                .findFirst().orElseThrow().split(":", 2)[1].trim();
        try {
            String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                    .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
            return "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new UncheckedIOException(new IOException(impossible));
        }
    }

    private byte[] body(DataInputStream input) throws IOException {
        int length = input.readUnsignedByte() & 0x7F;
        if (length == 126) length = input.readUnsignedShort();
        else if (length == 127) length = Math.toIntExact(input.readLong());
        byte[] mask = input.readNBytes(4);
        byte[] data = input.readNBytes(length);
        for (int index = 0; index < data.length; index++) data[index] ^= mask[index % 4];
        return data;
    }

    private void write(OutputStream output, int opcode, byte[] data) throws IOException {
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write(0x80 | opcode);
        if (data.length < 126) {
            frame.write(data.length);
        } else {
            frame.write(126);
            frame.write(data.length >>> 8);
            frame.write(data.length);
        }
        frame.write(data);
        output.write(frame.toByteArray());
        output.flush();
    }
}
