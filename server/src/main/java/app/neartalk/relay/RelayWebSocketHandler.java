package app.neartalk.relay;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * WebSocket handler for /v1/relay.
 * Text frames carry control messages (join/waiting/paired/rejected/ping/pong/leave/peerLeft/expired).
 * Binary frames carry complete NT3 encrypted records (31..1835 bytes) forwarded verbatim.
 */
@Component
public class RelayWebSocketHandler extends AbstractWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(RelayWebSocketHandler.class);
    static final int MIN_FRAME_BYTES = 31;
    static final int MAX_FRAME_BYTES = 1835;

    private final RoomManager roomManager;
    private final TranslatorClient translatorClient;
    private final RelayProperties props;
    private final ObjectMapper mapper;
    private final Map<String, Object> sendLocks = new ConcurrentHashMap<>();
    private final Map<String, ScheduledFuture<?>> joinDeadlines = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "relay-join-timer");
        t.setDaemon(true);
        return t;
    });

    public RelayWebSocketHandler(
            RoomManager roomManager,
            TranslatorClient translatorClient,
            RelayProperties props,
            ObjectMapper mapper
    ) {
        this.roomManager = roomManager;
        this.translatorClient = translatorClient;
        this.props = props;
        this.mapper = mapper;
    }

    @PostConstruct
    void init() {
        roomManager.setExpiryListener((room, reason) -> {
            WebSocketSession h = room.hostSession();
            WebSocketSession g = room.guestSession();
            if ("invite_timeout".equals(reason)) {
                sendJsonAndClose(h, Map.of("type", "expired", "reason", reason), CloseStatus.NORMAL);
            } else {
                sendJsonAndClose(h, Map.of("type", "peerLeft", "reason", reason), CloseStatus.NORMAL);
                sendJsonAndClose(g, Map.of("type", "peerLeft", "reason", reason), CloseStatus.NORMAL);
            }
        });
    }

    @PreDestroy
    void shutdown() {
        scheduler.shutdownNow();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sendLocks.put(session.getId(), new Object());
        if (!props.isRelayEnabled()) {
            sendJsonAndClose(session, Map.of("type", "rejected", "code", "RELAY_DISABLED", "message", "Relay disabled"), CloseStatus.POLICY_VIOLATION);
            return;
        }
        ScheduledFuture<?> future = scheduler.schedule(() -> {
            if (roomManager.roomForSession(session).isEmpty() && session.isOpen()) {
                sendJsonAndClose(session, Map.of(
                        "type", "rejected",
                        "code", "BAD_REQUEST",
                        "message", "Join handshake timed out"
                ), CloseStatus.POLICY_VIOLATION);
            }
        }, Math.max(2, props.getJoinTimeoutSec()), TimeUnit.SECONDS);
        joinDeadlines.put(session.getId(), future);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        JsonNode root;
        try {
            root = mapper.readTree(message.getPayload());
        } catch (Exception ex) {
            sendJsonAndClose(session, Map.of("type", "rejected", "code", "BAD_REQUEST", "message", "Invalid JSON"), CloseStatus.BAD_DATA);
            return;
        }
        String type = root.path("type").asText("");
        Optional<RoomManager.Room> existing = roomManager.roomForSession(session);
        if (existing.isEmpty()) {
            if (!"join".equals(type)) {
                sendJsonAndClose(session, Map.of("type", "rejected", "code", "BAD_REQUEST", "message", "First frame must be join"), CloseStatus.POLICY_VIOLATION);
                return;
            }
            cancelJoinTimer(session);
            handleJoin(session, root);
            return;
        }
        RoomManager.Room room = existing.get();
        room.touch(roomManager.monoMs());
        switch (type) {
            case "ping" -> {
                long ts = root.path("ts").asLong(System.currentTimeMillis());
                sendJson(session, Map.of("type", "pong", "ts", ts));
            }
            case "leave" -> {
                Optional<WebSocketSession> peer = roomManager.destroyBySession(session);
                peer.ifPresent(p -> sendJsonAndClose(p, Map.of("type", "peerLeft", "reason", "left"), CloseStatus.NORMAL));
                safeClose(session, CloseStatus.NORMAL);
            }
            default -> {
                // Ignore unknown non-fatal control types or reject malformed join replays.
                if ("join".equals(type)) {
                    sendJsonAndClose(session, Map.of("type", "rejected", "code", "BAD_REQUEST", "message", "Already joined"), CloseStatus.POLICY_VIOLATION);
                }
            }
        }
    }

    private void handleJoin(WebSocketSession session, JsonNode root) {
        String roomId = root.path("roomId").asText(null);
        String role = root.path("role").asText(null);
        String ticket = root.path("ticket").asText(null);

        RoomManager.JoinOutcome outcome = roomManager.joinRoom(roomId, role, ticket, session);
        if (!outcome.ok()) {
            sendJsonAndClose(session, Map.of(
                    "type", "rejected",
                    "code", outcome.error().name(),
                    "message", "Join rejected: " + outcome.error().name()
            ), CloseStatus.POLICY_VIOLATION);
            return;
        }

        boolean transAvailable = translatorClient.isAvailable();
        RoomManager.Room room = outcome.room();
        if (outcome.state() == RoomManager.RoomState.WAITING) {
            log.info("room waiting roomId={}", shortId(room.roomId));
            sendJson(session, Map.of(
                    "type", "waiting",
                    "roomId", room.roomId,
                    "expiresAt", room.expiresAt.toString(),
                    "ttlSec", room.ttlSec,
                    "serviceToken", outcome.serviceToken(),
                    "translationAvailable", transAvailable
            ));
        } else if (outcome.state() == RoomManager.RoomState.PAIRED) {
            log.info("room paired roomId={}", shortId(room.roomId));
            WebSocketSession hostSession = room.hostSession();
            // Notify both peers that the encrypted channel is now open.
            sendJson(hostSession, Map.of(
                    "type", "paired",
                    "roomId", room.roomId,
                    "role", "host",
                    "translationAvailable", transAvailable
            ));
            sendJson(session, Map.of(
                    "type", "paired",
                    "roomId", room.roomId,
                    "role", "guest",
                    "serviceToken", outcome.serviceToken(),
                    "translationAvailable", transAvailable
            ));
        }
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        Optional<RoomManager.Room> opt = roomManager.roomForSession(session);
        if (opt.isEmpty()) {
            safeClose(session, CloseStatus.POLICY_VIOLATION);
            return;
        }
        RoomManager.Room room = opt.get();
        WebSocketSession peer = room.peerOf(session);
        if (peer == null) {
            // Binary frames are only permitted once paired.
            tearDown(session, "protocol_error", CloseStatus.POLICY_VIOLATION);
            return;
        }
        ByteBuffer payload = message.getPayload();
        int len = payload.remaining();
        if (len < MIN_FRAME_BYTES || len > MAX_FRAME_BYTES) {
            tearDown(session, "invalid_frame_size", CloseStatus.BAD_DATA);
            return;
        }
        byte[] copy = new byte[len];
        payload.get(copy);
        int declaredLen = ((copy[0] & 0xFF) << 8) | (copy[1] & 0xFF);
        if (declaredLen != len - 2 || declaredLen < 29 || declaredLen > MAX_FRAME_BYTES - 2) {
            tearDown(session, "invalid_frame_header", CloseStatus.BAD_DATA);
            return;
        }
        room.touch(roomManager.monoMs());
        if (!sendRaw(peer, new BinaryMessage(copy))) {
            tearDown(session, "peer_write_failed", CloseStatus.GOING_AWAY);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        cancelJoinTimer(session);
        sendLocks.remove(session.getId());
        Optional<WebSocketSession> peer = roomManager.destroyBySession(session);
        peer.ifPresent(p -> sendJsonAndClose(p, Map.of("type", "peerLeft", "reason", "disconnected"), CloseStatus.NORMAL));
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        tearDown(session, "disconnected", CloseStatus.SERVER_ERROR);
    }

    private void tearDown(WebSocketSession session, String peerReason, CloseStatus status) {
        cancelJoinTimer(session);
        Optional<WebSocketSession> peer = roomManager.destroyBySession(session);
        peer.ifPresent(p -> sendJsonAndClose(p, Map.of("type", "peerLeft", "reason", peerReason), CloseStatus.NORMAL));
        safeClose(session, status);
    }

    private void cancelJoinTimer(WebSocketSession session) {
        ScheduledFuture<?> f = joinDeadlines.remove(session.getId());
        if (f != null) f.cancel(false);
    }

    private boolean sendJson(WebSocketSession session, Map<String, Object> body) {
        if (session == null || !session.isOpen()) return false;
        try {
            return sendRaw(session, new TextMessage(mapper.writeValueAsString(body)));
        } catch (IOException ex) {
            return false;
        }
    }

    private void sendJsonAndClose(WebSocketSession session, Map<String, Object> body, CloseStatus status) {
        if (session == null) return;
        sendJson(session, body);
        safeClose(session, status);
    }

    private boolean sendRaw(WebSocketSession session, WebSocketMessage<?> msg) {
        if (session == null || !session.isOpen()) return false;
        Object lock = sendLocks.computeIfAbsent(session.getId(), k -> new Object());
        synchronized (lock) {
            if (!session.isOpen()) return false;
            try {
                session.sendMessage(msg);
                return true;
            } catch (IOException | IllegalStateException ex) {
                return false;
            }
        }
    }

    private void safeClose(WebSocketSession session, CloseStatus status) {
        if (session == null) return;
        Object lock = sendLocks.computeIfAbsent(session.getId(), k -> new Object());
        synchronized (lock) {
            if (session.isOpen()) {
                try { session.close(status); } catch (IOException ignored) {}
            }
        }
    }

    private static String shortId(String roomId) {
        return roomId == null ? "-" : roomId.substring(0, Math.min(6, roomId.length()));
    }
}
