package app.neartalk.relay;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RelayIntegrationTest {

    private static HttpServer mockTranslator;
    private static int mockPort;

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ObjectMapper mapper;

    @BeforeAll
    static void startMockTranslator() throws IOException {
        mockTranslator = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockTranslator.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        mockPort = mockTranslator.getAddress().getPort();
        mockTranslator.createContext("/health", exchange -> {
            byte[] body = "{\"ok\":true,\"ready\":true,\"engine\":\"m2m100-418m-int8\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockTranslator.createContext("/translate", exchange -> {
            String token = exchange.getRequestHeaders().getFirst("X-Internal-Token");
            if (!"unit-internal-secret".equals(token)) {
                exchange.sendResponseHeaders(401, -1);
                exchange.close();
                return;
            }
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (reqBody.contains("TRIGGER_TIMEOUT")) {
                try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
            }
            byte[] resp = "{\"requestId\":\"r1\",\"text\":\"Hello from mock M2M100\",\"source\":\"zh-Hans\",\"target\":\"en\",\"engine\":\"m2m100-418m-int8\",\"elapsedMs\":12}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        mockTranslator.start();
    }

    @AfterAll
    static void stopMockTranslator() {
        if (mockTranslator != null) mockTranslator.stop(0);
    }

    @DynamicPropertySource
    static void configureProps(DynamicPropertyRegistry reg) {
        reg.add("neartalk.translator-base-url", () -> "http://127.0.0.1:" + mockPort);
        reg.add("neartalk.translator-internal-token", () -> "unit-internal-secret");
        reg.add("neartalk.translator-timeout-ms", () -> 600);
    }

    private static class Collector extends AbstractWebSocketHandler {
        final BlockingQueue<String> texts = new LinkedBlockingQueue<>();
        final BlockingQueue<byte[]> binaries = new LinkedBlockingQueue<>();

        @Override protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            texts.add(message.getPayload());
        }
        @Override protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
            ByteBuffer bb = message.getPayload();
            byte[] data = new byte[bb.remaining()];
            bb.get(data);
            binaries.add(data);
        }
    }

    private static byte[] fakeNt3Frame(int bodyLen) {
        int len = 12 + bodyLen + 16; // nonce + cipher + tag (>= 29)
        byte[] frame = new byte[2 + len];
        frame[0] = (byte) ((len >> 8) & 0xFF);
        frame[1] = (byte) (len & 0xFF);
        for (int i = 2; i < frame.length; i++) frame[i] = (byte) (i & 0xFF);
        return frame;
    }

    @Test
    void endToEndRoomRelayBinaryForwardingAndTranslation() throws Exception {
        // 1. Capabilities
        ResponseEntity<String> cap = rest.getForEntity("/v1/capabilities", String.class);
        assertEquals(HttpStatus.OK, cap.getStatusCode());
        JsonNode capJson = mapper.readTree(cap.getBody());
        assertTrue(capJson.path("relay").path("enabled").asBoolean());
        assertTrue(capJson.path("translation").path("available").asBoolean());

        // 2. Create room
        ResponseEntity<String> roomResp = rest.postForEntity("/v1/rooms", "{}", String.class);
        assertEquals(HttpStatus.CREATED, roomResp.getStatusCode());
        assertTrue(roomResp.getHeaders().getCacheControl() != null && roomResp.getHeaders().getCacheControl().contains("no-store"));
        JsonNode roomJson = mapper.readTree(roomResp.getBody());
        String roomId = roomJson.get("roomId").asText();
        String hostTicket = roomJson.get("hostTicket").asText();
        String guestTicket = roomJson.get("guestTicket").asText();

        String wsUrl = "ws://127.0.0.1:" + port + "/v1/relay";
        StandardWebSocketClient client = new StandardWebSocketClient();

        // 3. Host joins
        Collector hostCol = new Collector();
        WebSocketSession hostWs = client.execute(hostCol, wsUrl).get(5, TimeUnit.SECONDS);
        hostWs.sendMessage(new TextMessage(mapper.writeValueAsString(Map.of(
                "type", "join", "roomId", roomId, "role", "host", "ticket", hostTicket
        ))));
        JsonNode waitingMsg = mapper.readTree(hostCol.texts.poll(5, TimeUnit.SECONDS));
        assertEquals("waiting", waitingMsg.get("type").asText());
        String hostToken = waitingMsg.get("serviceToken").asText();
        assertFalse(hostToken.isBlank());

        // 4. Guest 1 joins -> paired
        Collector guestCol = new Collector();
        WebSocketSession guestWs = client.execute(guestCol, wsUrl).get(5, TimeUnit.SECONDS);
        guestWs.sendMessage(new TextMessage(mapper.writeValueAsString(Map.of(
                "type", "join", "roomId", roomId, "role", "guest", "ticket", guestTicket
        ))));
        JsonNode guestPaired = mapper.readTree(guestCol.texts.poll(5, TimeUnit.SECONDS));
        JsonNode hostPaired = mapper.readTree(hostCol.texts.poll(5, TimeUnit.SECONDS));
        assertEquals("paired", guestPaired.get("type").asText());
        assertEquals("paired", hostPaired.get("type").asText());
        String guestToken = guestPaired.get("serviceToken").asText();

        // 5. Guest 2 attempting same ticket -> rejected
        Collector guest2Col = new Collector();
        WebSocketSession guest2Ws = client.execute(guest2Col, wsUrl).get(5, TimeUnit.SECONDS);
        guest2Ws.sendMessage(new TextMessage(mapper.writeValueAsString(Map.of(
                "type", "join", "roomId", roomId, "role", "guest", "ticket", guestTicket
        ))));
        JsonNode rejected = mapper.readTree(guest2Col.texts.poll(5, TimeUnit.SECONDS));
        assertEquals("rejected", rejected.get("type").asText());
        assertEquals("ROOM_FULL", rejected.get("code").asText());

        // 6. Bidirectional encrypted binary frame forwarding
        byte[] c2h = fakeNt3Frame(20);
        guestWs.sendMessage(new BinaryMessage(c2h));
        byte[] gotByHost = hostCol.binaries.poll(5, TimeUnit.SECONDS);
        assertArrayEquals(c2h, gotByHost);

        byte[] h2c = fakeNt3Frame(35);
        hostWs.sendMessage(new BinaryMessage(h2c));
        byte[] gotByGuest = guestCol.binaries.poll(5, TimeUnit.SECONDS);
        assertArrayEquals(h2c, gotByGuest);

        // 7. Authorized online translation
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(guestToken);
        ResponseEntity<String> trResp = rest.postForEntity(
                "/v1/translations",
                new HttpEntity<>(Map.of(
                        "requestId", "req-ok-1",
                        "source", "zh-Hans",
                        "target", "en",
                        "text", "你好",
                        "consent", true
                ), headers),
                String.class
        );
        assertEquals(HttpStatus.OK, trResp.getStatusCode());
        assertEquals("Hello from mock M2M100", mapper.readTree(trResp.getBody()).get("text").asText());

        // 8. Translation timeout returns 504 retryable without dropping WS
        ResponseEntity<String> timeoutResp = rest.postForEntity(
                "/v1/translations",
                new HttpEntity<>(Map.of(
                        "requestId", "req-timeout-1",
                        "source", "zh-Hans",
                        "target", "en",
                        "text", "TRIGGER_TIMEOUT",
                        "consent", true
                ), headers),
                String.class
        );
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, timeoutResp.getStatusCode());
        assertEquals("TRANSLATION_TIMEOUT", mapper.readTree(timeoutResp.getBody()).get("code").asText());

        // Binary forwarding still works right after translation timeout!
        byte[] afterTimeout = fakeNt3Frame(15);
        guestWs.sendMessage(new BinaryMessage(afterTimeout));
        assertArrayEquals(afterTimeout, hostCol.binaries.poll(5, TimeUnit.SECONDS));

        // 9. Same-phone mode translation works with explicit header & consent
        HttpHeaders localHeaders = new HttpHeaders();
        localHeaders.setContentType(MediaType.APPLICATION_JSON);
        localHeaders.set("X-NearTalk-Mode", "same-phone");
        ResponseEntity<String> localResp = rest.postForEntity(
                "/v1/translations",
                new HttpEntity<>(Map.of(
                        "requestId", "req-local-1",
                        "source", "zh-Hans",
                        "target", "en",
                        "text", "出口在哪里？",
                        "consent", true
                ), localHeaders),
                String.class
        );
        assertEquals(HttpStatus.OK, localResp.getStatusCode());

        // 10. Leave notifies peer & invalidates serviceToken
        hostWs.sendMessage(new TextMessage("{\"type\":\"leave\"}"));
        JsonNode peerLeft = mapper.readTree(guestCol.texts.poll(5, TimeUnit.SECONDS));
        assertEquals("peerLeft", peerLeft.get("type").asText());

        ResponseEntity<String> afterLeave = rest.postForEntity(
                "/v1/translations",
                new HttpEntity<>(Map.of(
                        "requestId", "req-after-leave",
                        "source", "zh-Hans",
                        "target", "en",
                        "text", "你好",
                        "consent", true
                ), headers),
                String.class
        );
        assertEquals(HttpStatus.UNAUTHORIZED, afterLeave.getStatusCode());

        hostWs.close();
        guestWs.close();
        guest2Ws.close();
    }
}
