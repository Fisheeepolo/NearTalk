package app.neartalk;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import okhttp3.*;
import okio.ByteString;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Online WSS relay session implementing ChatLink and wrapping the exact same NT3 Conversation engine.
 * Host creates room via POST /v1/rooms, registers via WSS join, then emits #R1 invite URL.
 * Server never sees chat keys or plaintext; only complete NT3 encrypted binary frames cross WSS.
 */
final class RelayLink implements ChatLink, Conversation.Events {
    interface Listener {
        void onRelayStage(String stage);
        void onRelayInvite(String url, int ttlSec);
        void onRelayReady(String peerLanguage, long elapsedMs, boolean host, boolean serverTranslationAvailable);
        boolean canTranslate(String source, String target);
        boolean canUseOpus(String source, String target);
        void onRelayIncoming(int id, String message);
        void onRelayTranslation(int id, String value, boolean opus);
        void onRelayBackup(int id);
        void onRelayReceipt(int id);
        /** Called when room fails before ready or ends cleanly/abnormally. */
        void onRelayClosed(boolean wasReady, String reason, String code);
    }

    private final String webBase;
    private final String apiBase;
    private final Listener ui;
    private final boolean host;
    private final String language;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OkHttpClient http;

    private Call createCall;
    private WebSocket ws;
    private Wire.Invitation ticket;
    private Conversation chat;
    private String roomId = "";
    private String roleTicket = "";
    private String guestTicket = "";
    private String serviceToken = "";
    private boolean serverTransAvailable = false;
    private boolean closed, closing, paired, linked;
    private long started, deadline, lastPing;

    RelayLink(String webBase, Listener ui, boolean host, String language) {
        String clean = (webBase == null || webBase.isBlank()) ? RelayInvite.DEFAULT_WEB_BASE : webBase.trim();
        while (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        this.webBase = clean;
        this.apiBase = clean + "/api";
        this.ui = ui;
        this.host = host;
        this.language = language;
        this.http = new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .build();
    }

    private static long now() { return SystemClock.elapsedRealtime(); }

    private void onMain(Runnable r) {
        main.post(() -> { if (!closed) r.run(); });
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (closed) return;
            long t = now();
            if (closing && t >= deadline) { finish("local", "CANCELLED"); return; }
            if (!linked && deadline > 0 && t >= deadline) {
                finish(paired ? "timeout" : "expired", paired ? "HANDSHAKE_TIMEOUT" : "ROOM_EXPIRED");
                return;
            }
            if (chat != null && chat.expired(t)) {
                finish("ack_timeout", "ACK_TIMEOUT");
                return;
            }
            if (ws != null && (paired || linked) && t - lastPing >= 20_000) {
                lastPing = t;
                ws.send("{\"type\":\"ping\",\"ts\":" + System.currentTimeMillis() + "}");
            }
            main.postDelayed(this, 400);
        }
    };

    /** Host flow: POST /v1/rooms -> WSS join(host) -> waiting -> emit QR. */
    void beginHost() {
        if (!host || closed) return;
        ui.onRelayStage("creating");
        deadline = now() + 12_000;
        main.postDelayed(tick, 400);

        Request req = new Request.Builder()
                .url(apiBase + "/v1/rooms")
                .post(RequestBody.create("{}", MediaType.get("application/json; charset=utf-8")))
                .header("Cache-Control", "no-store")
                .build();
        createCall = http.newCall(req);
        createCall.enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                if (call.isCanceled()) return;
                Log.w("NearTalkRelay", "create room failed: " + e.getClass().getSimpleName());
                onMain(() -> finish("error", "SERVER_UNREACHABLE"));
            }
            @Override public void onResponse(Call call, Response response) {
                if (call.isCanceled()) { response.close(); return; }
                try (Response r = response) {
                    String raw = r.body() != null ? r.body().string() : "";
                    if (!r.isSuccessful()) {
                        String code = "SERVER_ERROR";
                        try { code = new JSONObject(raw).optString("code", code); } catch (Exception ignored) {}
                        final String fCode = code;
                        onMain(() -> finish("error", fCode));
                        return;
                    }
                    JSONObject json = new JSONObject(raw);
                    String rId = json.getString("roomId");
                    String hTicket = json.getString("hostTicket");
                    String gTicket = json.getString("guestTicket");
                    onMain(() -> {
                        roomId = rId;
                        roleTicket = hTicket;
                        guestTicket = gTicket;
                        ticket = Wire.Invitation.create();
                        chat = new Conversation(ticket, true, language, RelayLink.this);
                        openSocket();
                    });
                } catch (Exception ex) {
                    onMain(() -> finish("error", "BAD_RESPONSE"));
                }
            }
        });
    }

    /** Guest flow (Android scanning an #R1: QR code). */
    void beginGuest(RelayInvite invite) {
        if (host || closed || invite == null) return;
        roomId = invite.roomId;
        roleTicket = invite.guestTicket;
        ticket = invite.crypto;
        chat = new Conversation(ticket, false, language, this);
        started = now();
        deadline = started + 15_000;
        ui.onRelayStage("connecting");
        main.postDelayed(tick, 400);
        openSocket();
    }

    private void openSocket() {
        String wsUrl = apiBase.replaceFirst("^https://", "wss://").replaceFirst("^http://", "ws://") + "/v1/relay";
        Request req = new Request.Builder().url(wsUrl).build();
        ws = http.newWebSocket(req, new WebSocketListener() {
            @Override public void onOpen(WebSocket socket, Response response) {
                onMain(() -> {
                    try {
                        JSONObject join = new JSONObject();
                        join.put("type", "join");
                        join.put("roomId", roomId);
                        join.put("role", host ? "host" : "guest");
                        join.put("ticket", roleTicket);
                        lastPing = now();
                        socket.send(join.toString());
                    } catch (Exception ex) {
                        finish("error", "JOIN_BUILD_ERROR");
                    }
                });
            }

            @Override public void onMessage(WebSocket socket, String text) {
                onMain(() -> handleControl(text));
            }

            @Override public void onMessage(WebSocket socket, ByteString bytes) {
                byte[] frame = bytes.toByteArray();
                onMain(() -> handleBinary(frame));
            }

            @Override public void onClosing(WebSocket socket, int code, String reason) {
                socket.close(1000, null);
                onMain(() -> finish("lost", "WS_CLOSING"));
            }

            @Override public void onClosed(WebSocket socket, int code, String reason) {
                onMain(() -> finish("lost", "WS_CLOSED"));
            }

            @Override public void onFailure(WebSocket socket, Throwable t, Response response) {
                Log.w("NearTalkRelay", "ws failure: " + (t != null ? t.getClass().getSimpleName() : "unknown")
                        + " http=" + (response != null ? response.code() : -1));
                onMain(() -> finish("lost", "WS_FAILURE"));
            }
        });
    }

    private void handleControl(String text) {
        try {
            JSONObject msg = new JSONObject(text);
            String type = msg.optString("type", "");
            switch (type) {
                case "waiting" -> {
                    serviceToken = msg.optString("serviceToken", "");
                    serverTransAvailable = msg.optBoolean("translationAvailable", false);
                    int ttl = msg.optInt("ttlSec", 90);
                    deadline = now() + ttl * 1000L;
                    String url = RelayInvite.buildUrl(webBase, roomId, guestTicket, ticket);
                    ui.onRelayInvite(url, ttl);
                }
                case "paired" -> {
                    paired = true;
                    String tok = msg.optString("serviceToken", "");
                    if (!tok.isEmpty()) serviceToken = tok;
                    serverTransAvailable = msg.optBoolean("translationAvailable", serverTransAvailable);
                    started = now();
                    deadline = started + 15_000;
                    ui.onRelayStage("handshake");
                    if (!host) {
                        try { chat.start(); } catch (Exception ex) { finish("protocol", "VERIFY"); }
                    }
                }
                case "rejected" -> finish("error", msg.optString("code", "REJECTED"));
                case "expired" -> finish("expired", "ROOM_EXPIRED");
                case "peerLeft" -> {
                    String r = msg.optString("reason", "disconnected");
                    finish("left".equals(r) ? "left" : "lost", r);
                }
                case "pong" -> { /* keepalive ack */ }
            }
        } catch (Exception ex) {
            finish("protocol", "BAD_CONTROL_JSON");
        }
    }

    private void handleBinary(byte[] frame) {
        if (!paired || chat == null) {
            finish("protocol", "UNEXPECTED_BINARY");
            return;
        }
        try {
            // Feed complete NT3 frame in <=20-byte chunks into existing Conversation/Wire state machine.
            for (int off = 0; off < frame.length; off += Wire.CHUNK) {
                int end = Math.min(frame.length, off + Wire.CHUNK);
                byte[] chunk = java.util.Arrays.copyOfRange(frame, off, end);
                chat.consume(chunk);
                if (closed) return;
            }
        } catch (Exception ex) {
            Log.w("NearTalkRelay", "binary frame error: " + ex.getClass().getSimpleName());
            finish("protocol", "VERIFY");
        }
    }

    @Override public void transmit(List<byte[]> parts) {
        if (closed || ws == null) return;
        ByteArrayOutputStream out = new ByteArrayOutputStream(256);
        for (byte[] p : parts) out.write(p, 0, p.length);
        byte[] full = out.toByteArray();
        if (!ws.send(ByteString.of(full))) {
            finish("lost", "WS_SEND_FAILED");
            return;
        }
        if (closing) {
            main.postDelayed(() -> finish("local", "CANCELLED"), 150);
        }
    }

    @Override public void connected(String peerLanguage) {
        if (!closed) {
            linked = true;
            deadline = 0;
            ui.onRelayReady(peerLanguage, now() - started, host, serverTransAvailable);
        }
    }

    @Override public boolean canTranslate(String from, String to) { return ui.canTranslate(from, to); }
    @Override public boolean canUseOpus(String from, String to) { return ui.canUseOpus(from, to); }
    @Override public void received(int id, String message) { if (!closed) ui.onRelayIncoming(id, message); }
    @Override public void translated(int id, String translation) { if (!closed) ui.onRelayTranslation(id, translation, false); }
    @Override public void opusTranslated(int id, String translation) { if (!closed) ui.onRelayTranslation(id, translation, true); }
    @Override public void backupRequested(int id) { if (!closed) ui.onRelayBackup(id); }
    @Override public void delivered(int id) { if (!closed) ui.onRelayReceipt(id); }
    @Override public void remoteLeft() { finish("left", "LEFT"); }

    @Override public boolean canSend() { return !closed && !closing && linked && chat != null && chat.canSend(); }
    @Override public int post(String message) {
        if (!canSend()) return -1;
        try {
            int id = chat.sendText(message, now());
            return closed ? -1 : id;
        } catch (Exception ex) {
            finish("lost", "SEND_ERROR");
            return -1;
        }
    }

    @Override public Conversation.Node node() { return chat == null ? Conversation.Node.NONE : chat.node(); }
    @Override public boolean prefersOpus() { return chat != null && chat.prefersOpus(); }
    @Override public boolean localOpus() { return chat != null && chat.localOpus(); }
    @Override public boolean legacy() { return false; }
    @Override public boolean hasBackup() { return chat != null && chat.hasBackup(); }
    @Override public boolean attach(int id, String value) { return attach(id, value, false); }
    @Override public boolean attach(int id, String value, boolean opus) {
        if (closed || closing || chat == null) return false;
        try { return chat.attach(id, value, opus) && !closed; }
        catch (Exception ex) { return false; }
    }
    @Override public boolean askBackup(int id) {
        if (closed || closing || chat == null) return false;
        try { return chat.askBackup(id) && !closed; }
        catch (Exception ex) { return false; }
    }

    @Override public boolean isOnlineRelay() { return true; }
    @Override public String serviceToken() { return serviceToken; }
    @Override public boolean serverTranslationAvailable() { return serverTransAvailable; }

    @Override public void leave() {
        if (closed || closing) return;
        if (!linked) { finish("local", "CANCELLED"); return; }
        closing = true;
        deadline = now() + 1200;
        if (ws != null) {
            try { chat.leave(); } catch (Exception ignored) {}
            ws.send("{\"type\":\"leave\"}");
        } else {
            finish("local", "CANCELLED");
        }
    }

    private void finish(String reason, String code) {
        if (closed) return;
        if (!"local".equals(reason)) {
            Log.i("NearTalkRelay", "finish reason=" + reason + " code=" + code + " linked=" + linked);
        }
        boolean wasReady = linked;
        boolean wasClosing = closing;
        close();
        ui.onRelayClosed(wasReady, wasClosing ? "local" : reason, code);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        main.removeCallbacksAndMessages(null);
        if (createCall != null) { createCall.cancel(); createCall = null; }
        if (ws != null) {
            try { ws.close(1000, "closed"); } catch (Exception ignored) {}
            ws = null;
        }
        if (chat != null) { chat.close(); chat = null; }
        if (ticket != null) { ticket.wipe(); ticket = null; }
        serviceToken = "";
        roleTicket = "";
        guestTicket = "";
    }
}
