package app.neartalk.relay;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@RestController
public class ApiController {
    private final RelayProperties props;
    private final RoomManager roomManager;
    private final TranslatorClient translatorClient;
    private final RateLimiter rateLimiter;

    public ApiController(
            RelayProperties props,
            RoomManager roomManager,
            TranslatorClient translatorClient,
            RateLimiter rateLimiter
    ) {
        this.props = props;
        this.roomManager = roomManager;
        this.translatorClient = translatorClient;
        this.rateLimiter = rateLimiter;
    }

    public record TranslationRequest(
            String requestId,
            String source,
            String target,
            String text,
            Boolean consent
    ) {}

    @GetMapping("/healthz")
    public ResponseEntity<Map<String, Object>> healthz() {
        return noStore(HttpStatus.OK, Map.of(
                "ok", true,
                "service", "neartalk-relay",
                "activeRooms", roomManager.activeRoomCount(),
                "translationAvailable", translatorClient.isAvailable()
        ));
    }

    @GetMapping("/v1/capabilities")
    public ResponseEntity<Map<String, Object>> capabilities() {
        boolean transAvailable = translatorClient.isAvailable();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("service", "neartalk-relay");
        body.put("version", "1.0.0");
        body.put("relay", Map.of(
                "enabled", props.isRelayEnabled(),
                "inviteTtlSec", props.getInviteTtlSec(),
                "sessionMaxSec", props.getSessionMaxSec(),
                "idleTimeoutSec", props.getIdleTimeoutSec(),
                "maxFrameBytes", RelayWebSocketHandler.MAX_FRAME_BYTES
        ));
        body.put("translation", Map.of(
                "enabled", props.isTranslationEnabled(),
                "available", transAvailable,
                "engine", TranslatorClient.ENGINE_NAME,
                "provider", "NearTalk Self-Hosted",
                "languages", TranslatorClient.SUPPORTED_LANGUAGES,
                "maxTextBytes", TranslatorClient.MAX_TEXT_BYTES,
                "timeoutMs", props.getTranslatorTimeoutMs()
        ));
        return noStore(HttpStatus.OK, body);
    }

    @PostMapping("/v1/rooms")
    public ResponseEntity<Map<String, Object>> createRoom(HttpServletRequest request) {
        if (!props.isRelayEnabled()) {
            return error(HttpStatus.SERVICE_UNAVAILABLE, "RELAY_DISABLED", "Relay mode is disabled", false, "");
        }
        String ip = clientIp(request);
        if (!rateLimiter.tryAcquire("room:" + ip, props.getRoomRateLimitPerMin())) {
            return error(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many rooms created", true, "");
        }
        RoomManager.CreatedRoom created = roomManager.createRoom();
        return noStore(HttpStatus.CREATED, Map.of(
                "roomId", created.roomId(),
                "hostTicket", created.hostTicket(),
                "guestTicket", created.guestTicket(),
                "expiresAt", created.expiresAt().toString(),
                "ttlSec", created.ttlSec()
        ));
    }

    @PostMapping("/v1/translations")
    public ResponseEntity<Map<String, Object>> translate(
            @RequestBody(required = false) TranslationRequest req,
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestHeader(value = "X-NearTalk-Mode", required = false) String modeHeader,
            HttpServletRequest servletRequest
    ) {
        String reqId = req != null && req.requestId() != null ? req.requestId() : "";
        if (req == null) {
            return error(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "Request body is required", false, reqId);
        }

        String ip = clientIp(servletRequest);
        String scopeKey;
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring("Bearer ".length()).trim();
            Optional<RoomManager.ServiceTokenInfo> info = roomManager.validateServiceToken(token);
            if (info.isEmpty()) {
                return error(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Invalid or expired room service token", false, reqId);
            }
            if (!rateLimiter.tryAcquire("tr-room:" + info.get().roomId(), props.getTranslationRateLimitPerMin())) {
                return error(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Translation rate limit exceeded", true, reqId);
            }
            scopeKey = "room:" + info.get().roomId() + ":" + info.get().role();
        } else if ("same-phone".equalsIgnoreCase(modeHeader)) {
            if (!rateLimiter.tryAcquire("tr-local:" + ip, props.getSamePhoneRateLimitPerMin())) {
                return error(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Translation rate limit exceeded", true, reqId);
            }
            scopeKey = "local:" + ip;
        } else {
            return error(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authorization token or same-phone mode required", false, reqId);
        }

        boolean consent = Boolean.TRUE.equals(req.consent());
        TranslatorClient.TranslationResult result = translatorClient.translate(
                scopeKey, req.requestId(), req.source(), req.target(), req.text(), consent
        );
        if (result.ok()) {
            return noStore(HttpStatus.OK, Map.of(
                    "requestId", result.requestId(),
                    "text", result.text(),
                    "source", result.source(),
                    "target", result.target(),
                    "engine", result.engine(),
                    "elapsedMs", result.elapsedMs()
            ));
        }
        return error(
                HttpStatus.valueOf(result.httpStatus()),
                result.errorCode(),
                result.errorMessage(),
                result.retryable(),
                result.requestId()
        );
    }

    private static ResponseEntity<Map<String, Object>> noStore(HttpStatus status, Map<String, Object> body) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    private static ResponseEntity<Map<String, Object>> error(
            HttpStatus status, String code, String message, boolean retryable, String requestId
    ) {
        return noStore(status, Map.of(
                "code", code,
                "message", message,
                "retryable", retryable,
                "requestId", requestId == null ? "" : requestId
        ));
    }

    private static String clientIp(HttpServletRequest req) {
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String real = req.getHeader("X-Real-IP");
        if (real != null && !real.isBlank()) {
            return real.trim();
        }
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "unknown";
    }
}
