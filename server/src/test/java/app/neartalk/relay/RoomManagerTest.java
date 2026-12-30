package app.neartalk.relay;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RoomManagerTest {

    private static WebSocketSession mockSession(String id) {
        WebSocketSession s = mock(WebSocketSession.class);
        when(s.getId()).thenReturn(id);
        when(s.isOpen()).thenReturn(true);
        return s;
    }

    @Test
    void atomicGuestTakeoverAllowsOnlyOneGuest() throws Exception {
        RelayProperties props = new RelayProperties();
        RoomManager mgr = new RoomManager(props, new RateLimiter());
        RoomManager.CreatedRoom created = mgr.createRoom();

        WebSocketSession host = mockSession("h1");
        RoomManager.JoinOutcome hostJoin = mgr.joinRoom(created.roomId(), "host", created.hostTicket(), host);
        assertTrue(hostJoin.ok());
        assertEquals(RoomManager.RoomState.WAITING, hostJoin.state());

        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Callable<RoomManager.JoinOutcome>> tasks = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            WebSocketSession g = mockSession("g" + i);
            tasks.add(() -> mgr.joinRoom(created.roomId(), "guest", created.guestTicket(), g));
        }
        List<Future<RoomManager.JoinOutcome>> results = pool.invokeAll(tasks);
        pool.shutdown();

        long wins = results.stream().filter(f -> {
            try { return f.get().ok(); } catch (Exception e) { throw new RuntimeException(e); }
        }).count();
        long fullErrors = results.stream().filter(f -> {
            try { return !f.get().ok() && f.get().error() == RoomManager.JoinError.ROOM_FULL; }
            catch (Exception e) { throw new RuntimeException(e); }
        }).count();

        assertEquals(1, wins, "Exactly one guest must win the one-time ticket");
        assertEquals(3, fullErrors, "All losing concurrent guests must get ROOM_FULL");
    }

    @Test
    void rejectsExpiredAndUnreadyHostAndRevokesTokensOnDestroy() {
        AtomicLong clock = new AtomicLong(1000L);
        RelayProperties props = new RelayProperties();
        props.setInviteTtlSec(10);
        RoomManager mgr = new RoomManager(props, new RateLimiter()) {
            @Override protected long monoMs() { return clock.get(); }
            @Override protected Instant wallNow() { return Instant.ofEpochMilli(clock.get()); }
        };

        RoomManager.CreatedRoom r1 = mgr.createRoom();
        // Guest before host is rejected
        RoomManager.JoinOutcome earlyGuest = mgr.joinRoom(r1.roomId(), "guest", r1.guestTicket(), mockSession("g1"));
        assertFalse(earlyGuest.ok());
        assertEquals(RoomManager.JoinError.HOST_NOT_READY, earlyGuest.error());

        // Host joins and gets token
        WebSocketSession h1 = mockSession("h1");
        RoomManager.JoinOutcome hJoin = mgr.joinRoom(r1.roomId(), "host", r1.hostTicket(), h1);
        assertTrue(hJoin.ok());
        assertTrue(mgr.validateServiceToken(hJoin.serviceToken()).isPresent());

        // Wrong ticket rejected
        RoomManager.JoinOutcome badTicket = mgr.joinRoom(r1.roomId(), "guest", "wrong-ticket", mockSession("g2"));
        assertFalse(badTicket.ok());
        assertEquals(RoomManager.JoinError.INVALID_TICKET, badTicket.error());

        // Destroy revokes token
        mgr.destroyBySession(h1);
        assertTrue(mgr.validateServiceToken(hJoin.serviceToken()).isEmpty());

        // Expiry check
        RoomManager.CreatedRoom r2 = mgr.createRoom();
        clock.addAndGet(15_000L);
        RoomManager.JoinOutcome expired = mgr.joinRoom(r2.roomId(), "host", r2.hostTicket(), mockSession("h2"));
        assertFalse(expired.ok());
        assertEquals(RoomManager.JoinError.ROOM_EXPIRED, expired.error());
    }
}
