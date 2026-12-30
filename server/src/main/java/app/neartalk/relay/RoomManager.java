package app.neartalk.relay;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * In-memory ephemeral two-party room store with atomic one-time ticket consumption.
 * No chat plaintext, translation text, or persistent history is ever stored.
 */
@Component
public class RoomManager {
    public enum RoomState { CREATED, WAITING, PAIRED, CLOSED }

    public enum JoinError {
        ROOM_NOT_FOUND,
        ROOM_EXPIRED,
        ROOM_FULL,
        INVALID_TICKET,
        HOST_NOT_READY,
        BAD_REQUEST
    }

    public record CreatedRoom(
            String roomId,
            String hostTicket,
            String guestTicket,
            Instant expiresAt,
            int ttlSec
    ) {}

    public record ServiceTokenInfo(String roomId, String role, long createdAtMs) {}

    public record JoinOutcome(
            boolean ok,
            JoinError error,
            RoomState state,
            Room room,
            String serviceToken
    ) {
        static JoinOutcome fail(JoinError err) {
            return new JoinOutcome(false, err, null, null, null);
        }
        static JoinOutcome success(RoomState st, Room room, String token) {
            return new JoinOutcome(true, null, st, room, token);
        }
    }

    public static final class Room {
        public final String roomId;
        private final byte[] hostTicketBytes;
        private final byte[] guestTicketBytes;
        public final long createdMonoMs;
        public final long inviteDeadlineMonoMs;
        public final Instant expiresAt;
        public final int ttlSec;

        private volatile long lastActivityMonoMs;
        private RoomState state = RoomState.CREATED;
        private boolean hostTicketUsed;
        private boolean guestTicketUsed;
        private WebSocketSession hostSession;
        private WebSocketSession guestSession;
        private String hostServiceToken;
        private String guestServiceToken;

        Room(String roomId, String hostTicket, String guestTicket, long nowMonoMs, Instant nowWall, int ttlSec) {
            this.roomId = roomId;
            this.hostTicketBytes = hostTicket.getBytes(StandardCharsets.UTF_8);
            this.guestTicketBytes = guestTicket.getBytes(StandardCharsets.UTF_8);
            this.createdMonoMs = nowMonoMs;
            this.lastActivityMonoMs = nowMonoMs;
            this.inviteDeadlineMonoMs = nowMonoMs + ttlSec * 1000L;
            this.expiresAt = nowWall.plusSeconds(ttlSec);
            this.ttlSec = ttlSec;
        }

        public synchronized RoomState state() { return state; }
        public synchronized WebSocketSession hostSession() { return hostSession; }
        public synchronized WebSocketSession guestSession() { return guestSession; }
        public synchronized WebSocketSession peerOf(WebSocketSession self) {
            if (state != RoomState.PAIRED) return null;
            if (self == hostSession) return guestSession;
            if (self == guestSession) return hostSession;
            return null;
        }
        public synchronized String roleOf(WebSocketSession self) {
            if (self == hostSession) return "host";
            if (self == guestSession) return "guest";
            return null;
        }
        public void touch(long nowMonoMs) {
            this.lastActivityMonoMs = nowMonoMs;
        }
        public long lastActivityMonoMs() { return lastActivityMonoMs; }
    }

    private final SecureRandom random = new SecureRandom();
    private final Base64.Encoder b64Url = Base64.getUrlEncoder().withoutPadding();
    private final Map<String, Room> rooms = new ConcurrentHashMap<>();
    private final Map<String, ServiceTokenInfo> serviceTokens = new ConcurrentHashMap<>();
    private final Map<String, String> sessionToRoom = new ConcurrentHashMap<>();
    private final RelayProperties props;
    private final RateLimiter rateLimiter;
    private volatile BiConsumer<Room, String> expiryListener;

    public RoomManager(RelayProperties props, RateLimiter rateLimiter) {
        this.props = props;
        this.rateLimiter = rateLimiter;
    }

    public void setExpiryListener(BiConsumer<Room, String> listener) {
        this.expiryListener = listener;
    }

    protected long monoMs() {
        return System.nanoTime() / 1_000_000L;
    }

    protected Instant wallNow() {
        return Instant.now();
    }

    private String randomToken(int bytes) {
        byte[] buf = new byte[bytes];
        random.nextBytes(buf);
        return b64Url.encodeToString(buf);
    }

    public CreatedRoom createRoom() {
        String roomId = randomToken(16); // 22 base64url chars
        String hostTicket = randomToken(32); // 43 base64url chars
        String guestTicket = randomToken(32);
        int ttl = Math.max(10, props.getInviteTtlSec());
        Room room = new Room(roomId, hostTicket, guestTicket, monoMs(), wallNow(), ttl);
        rooms.put(roomId, room);
        return new CreatedRoom(roomId, hostTicket, guestTicket, room.expiresAt, ttl);
    }

    public JoinOutcome joinRoom(String roomId, String role, String ticket, WebSocketSession session) {
        if (roomId == null || role == null || ticket == null || session == null) {
            return JoinOutcome.fail(JoinError.BAD_REQUEST);
        }
        if (!"host".equals(role) && !"guest".equals(role)) {
            return JoinOutcome.fail(JoinError.BAD_REQUEST);
        }
        Room room = rooms.get(roomId);
        if (room == null) {
            return JoinOutcome.fail(JoinError.ROOM_NOT_FOUND);
        }
        long now = monoMs();
        byte[] provided = ticket.getBytes(StandardCharsets.UTF_8);
        synchronized (room) {
            if (room.state == RoomState.CLOSED) {
                return JoinOutcome.fail(JoinError.ROOM_NOT_FOUND);
            }
            if ((room.state == RoomState.CREATED || room.state == RoomState.WAITING) && now >= room.inviteDeadlineMonoMs) {
                closeRoomLocked(room);
                return JoinOutcome.fail(JoinError.ROOM_EXPIRED);
            }
            if ("host".equals(role)) {
                if (room.hostTicketUsed || room.hostSession != null || room.state != RoomState.CREATED) {
                    return JoinOutcome.fail(JoinError.ROOM_FULL);
                }
                if (!MessageDigest.isEqual(room.hostTicketBytes, provided)) {
                    return JoinOutcome.fail(JoinError.INVALID_TICKET);
                }
                room.hostTicketUsed = true;
                room.hostSession = session;
                room.state = RoomState.WAITING;
                room.touch(now);
                String svcToken = randomToken(32);
                room.hostServiceToken = svcToken;
                serviceTokens.put(svcToken, new ServiceTokenInfo(roomId, "host", now));
                sessionToRoom.put(session.getId(), roomId);
                return JoinOutcome.success(RoomState.WAITING, room, svcToken);
            } else {
                if (room.state == RoomState.CREATED) {
                    return JoinOutcome.fail(JoinError.HOST_NOT_READY);
                }
                if (room.guestTicketUsed || room.guestSession != null || room.state != RoomState.WAITING) {
                    return JoinOutcome.fail(JoinError.ROOM_FULL);
                }
                if (!MessageDigest.isEqual(room.guestTicketBytes, provided)) {
                    return JoinOutcome.fail(JoinError.INVALID_TICKET);
                }
                room.guestTicketUsed = true;
                room.guestSession = session;
                room.state = RoomState.PAIRED;
                room.touch(now);
                String svcToken = randomToken(32);
                room.guestServiceToken = svcToken;
                serviceTokens.put(svcToken, new ServiceTokenInfo(roomId, "guest", now));
                sessionToRoom.put(session.getId(), roomId);
                return JoinOutcome.success(RoomState.PAIRED, room, svcToken);
            }
        }
    }

    public Optional<Room> roomForSession(WebSocketSession session) {
        if (session == null) return Optional.empty();
        String roomId = sessionToRoom.get(session.getId());
        if (roomId == null) return Optional.empty();
        return Optional.ofNullable(rooms.get(roomId));
    }

    public Optional<ServiceTokenInfo> validateServiceToken(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        ServiceTokenInfo info = serviceTokens.get(token);
        if (info == null) return Optional.empty();
        Room room = rooms.get(info.roomId());
        if (room == null || room.state() == RoomState.CLOSED) {
            serviceTokens.remove(token);
            return Optional.empty();
        }
        return Optional.of(info);
    }

    /** Idempotently destroys a room and returns the peer session (if any) to notify. */
    public Optional<WebSocketSession> destroyBySession(WebSocketSession initiator) {
        if (initiator == null) return Optional.empty();
        String roomId = sessionToRoom.remove(initiator.getId());
        if (roomId == null) return Optional.empty();
        Room room = rooms.get(roomId);
        if (room == null) return Optional.empty();
        synchronized (room) {
            if (room.state == RoomState.CLOSED) return Optional.empty();
            WebSocketSession peer = (initiator == room.hostSession) ? room.guestSession : room.hostSession;
            closeRoomLocked(room);
            return Optional.ofNullable(peer);
        }
    }

    public void destroyRoom(String roomId) {
        Room room = rooms.get(roomId);
        if (room == null) return;
        synchronized (room) {
            if (room.state != RoomState.CLOSED) {
                closeRoomLocked(room);
            }
        }
    }

    private void closeRoomLocked(Room room) {
        room.state = RoomState.CLOSED;
        rooms.remove(room.roomId, room);
        if (room.hostServiceToken != null) serviceTokens.remove(room.hostServiceToken);
        if (room.guestServiceToken != null) serviceTokens.remove(room.guestServiceToken);
        if (room.hostSession != null) sessionToRoom.remove(room.hostSession.getId());
        if (room.guestSession != null) sessionToRoom.remove(room.guestSession.getId());
    }

    public int activeRoomCount() {
        return rooms.size();
    }

    @Scheduled(fixedDelay = 5000)
    public void sweepExpired() {
        long now = monoMs();
        long maxSessionMs = props.getSessionMaxSec() * 1000L;
        long idleMs = props.getIdleTimeoutSec() * 1000L;
        for (Room room : rooms.values()) {
            String reason = null;
            synchronized (room) {
                if (room.state == RoomState.CLOSED) continue;
                if ((room.state == RoomState.CREATED || room.state == RoomState.WAITING) && now >= room.inviteDeadlineMonoMs) {
                    reason = "invite_timeout";
                } else if (room.state == RoomState.PAIRED && (now - room.createdMonoMs >= maxSessionMs)) {
                    reason = "session_max_duration";
                } else if (room.state == RoomState.PAIRED && (now - room.lastActivityMonoMs >= idleMs)) {
                    reason = "idle_timeout";
                }
                if (reason != null) {
                    closeRoomLocked(room);
                }
            }
            if (reason != null && expiryListener != null) {
                expiryListener.accept(room, reason);
            }
        }
        rateLimiter.cleanup();
    }
}
