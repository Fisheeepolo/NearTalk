package app.neartalk.relay;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** HTTP client for Coreyun internal M2M100 FastAPI translator with short health cache & idempotency. */
@Component
public class TranslatorClient {
    private static final Logger log = LoggerFactory.getLogger(TranslatorClient.class);

    public static final List<String> SUPPORTED_LANGUAGES = List.of(
            "zh-Hans", "zh-Hant", "en", "ja", "ko", "fr", "de", "es", "ru", "pt", "it"
    );
    private static final Set<String> LANG_SET = Set.copyOf(SUPPORTED_LANGUAGES);
    public static final String ENGINE_NAME = "m2m100-418m-int8";
    public static final int MAX_TEXT_BYTES = 600;
    private static final long HEALTH_CACHE_MS = 5000L;
    private static final long DEDUP_TTL_MS = 60_000L;

    public record TranslationResult(
            int httpStatus,
            boolean ok,
            String requestId,
            String text,
            String source,
            String target,
            String engine,
            long elapsedMs,
            String errorCode,
            String errorMessage,
            boolean retryable
    ) {
        public static TranslationResult success(String requestId, String text, String source, String target, String engine, long elapsedMs) {
            return new TranslationResult(200, true, requestId, text, source, target, engine, elapsedMs, null, null, false);
        }

        public static TranslationResult failure(int status, String code, String msg, boolean retryable, String requestId) {
            return new TranslationResult(status, false, requestId, null, null, null, null, 0, code, msg, retryable);
        }
    }

    private record CachedResult(TranslationResult result, long savedAtMs) {}

    private final RelayProperties props;
    private final ObjectMapper mapper;
    private final HttpClient httpClient;
    private final Map<String, CachedResult> dedupCache = new ConcurrentHashMap<>();
    private volatile boolean cachedAvailable = false;
    private volatile long lastHealthCheckMs = 0L;

    public TranslatorClient(RelayProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    public static String normalizeLang(String tag) {
        if (tag == null) return "";
        return tag.startsWith("zh-") ? "zh" : tag;
    }

    public static boolean isBlank(String text) {
        if (text == null || text.isEmpty()) return true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c <= 0x20 || c == 0x85 || c == 0xa0 || c == 0x1680 || (c >= 0x2000 && c <= 0x200b)
                    || c == 0x2028 || c == 0x2029 || c == 0x202f || c == 0x205f || c == 0x3000 || c == 0xfeff) {
                continue;
            }
            return false;
        }
        return true;
    }

    public boolean isAvailable() {
        if (!props.isTranslationEnabled()) return false;
        long now = System.currentTimeMillis();
        if (now - lastHealthCheckMs < HEALTH_CACHE_MS) {
            return cachedAvailable;
        }
        lastHealthCheckMs = now;
        try {
            String url = stripTrailingSlash(props.getTranslatorBaseUrl()) + "/health";
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() == 200) {
                JsonNode node = mapper.readTree(resp.body());
                cachedAvailable = node.path("ready").asBoolean(false);
            } else {
                cachedAvailable = false;
            }
        } catch (Exception ex) {
            cachedAvailable = false;
        }
        return cachedAvailable;
    }

    public TranslationResult translate(String scopeKey, String requestId, String source, String target, String text, boolean consent) {
        String reqId = requestId == null ? "" : requestId.trim();
        if (!props.isTranslationEnabled()) {
            return TranslationResult.failure(503, "MODEL_UNAVAILABLE", "Online translation is disabled", false, reqId);
        }
        if (!consent) {
            return TranslationResult.failure(400, "CONSENT_REQUIRED", "Explicit user consent is required for online translation", false, reqId);
        }
        if (reqId.isEmpty() || reqId.length() > 128) {
            return TranslationResult.failure(400, "BAD_REQUEST", "requestId is required", false, reqId);
        }
        if (source == null || target == null || !LANG_SET.contains(source) || !LANG_SET.contains(target)) {
            return TranslationResult.failure(400, "UNSUPPORTED_LANGUAGE", "Unsupported source or target language", false, reqId);
        }
        if (normalizeLang(source).equals(normalizeLang(target))) {
            return TranslationResult.failure(400, "SAME_LANGUAGE", "Source and target languages are identical", false, reqId);
        }
        if (isBlank(text)) {
            return TranslationResult.failure(400, "BAD_REQUEST", "Text must not be blank", false, reqId);
        }
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > MAX_TEXT_BYTES) {
            return TranslationResult.failure(413, "PAYLOAD_TOO_LARGE", "Text exceeds 600 UTF-8 bytes", false, reqId);
        }

        String dedupKey = scopeKey + "|" + reqId;
        long now = System.currentTimeMillis();
        CachedResult cached = dedupCache.get(dedupKey);
        if (cached != null && now - cached.savedAtMs() < DEDUP_TTL_MS) {
            return cached.result();
        }
        if (dedupCache.size() > 512) {
            dedupCache.entrySet().removeIf(e -> now - e.getValue().savedAtMs() >= DEDUP_TTL_MS);
        }

        long t0 = System.nanoTime();
        try {
            String url = stripTrailingSlash(props.getTranslatorBaseUrl()) + "/translate";
            String payload = mapper.writeValueAsString(Map.of(
                    "requestId", reqId,
                    "source", source,
                    "target", target,
                    "text", text
            ));
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(Math.max(500, props.getTranslatorTimeoutMs())))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
            if (props.getTranslatorInternalToken() != null && !props.getTranslatorInternalToken().isBlank()) {
                builder.header("X-Internal-Token", props.getTranslatorInternalToken());
            }

            HttpResponse<String> resp = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
            if (resp.statusCode() == 200) {
                JsonNode node = mapper.readTree(resp.body());
                String translated = node.path("text").asText("");
                String engine = node.path("engine").asText(ENGINE_NAME);
                if (isBlank(translated)) {
                    return TranslationResult.failure(503, "MODEL_UNAVAILABLE", "Empty translation from upstream", true, reqId);
                }
                cachedAvailable = true;
                lastHealthCheckMs = System.currentTimeMillis();
                TranslationResult ok = TranslationResult.success(reqId, translated, source, target, engine, elapsedMs);
                dedupCache.put(dedupKey, new CachedResult(ok, System.currentTimeMillis()));
                log.info("translate ok req={} pair={}->{} bytes={} elapsedMs={}", reqId, source, target, utf8.length, elapsedMs);
                return ok;
            }
            if (resp.statusCode() == 504) {
                log.warn("translate upstream timeout req={} pair={}->{} elapsedMs={}", reqId, source, target, elapsedMs);
                return TranslationResult.failure(504, "TRANSLATION_TIMEOUT", "Translation service timed out", true, reqId);
            }
            if (resp.statusCode() == 503) {
                String code = "MODEL_UNAVAILABLE";
                try {
                    code = mapper.readTree(resp.body()).path("code").asText("MODEL_UNAVAILABLE");
                } catch (Exception ignored) {}
                return TranslationResult.failure(503, code, "Translation service temporarily unavailable", true, reqId);
            }
            if (resp.statusCode() == 400 || resp.statusCode() == 413) {
                return TranslationResult.failure(resp.statusCode(), "BAD_REQUEST", "Upstream rejected request", false, reqId);
            }
            return TranslationResult.failure(503, "MODEL_UNAVAILABLE", "Upstream error " + resp.statusCode(), true, reqId);
        } catch (HttpTimeoutException ex) {
            long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
            log.warn("translate http timeout req={} pair={}->{} elapsedMs={}", reqId, source, target, elapsedMs);
            return TranslationResult.failure(504, "TRANSLATION_TIMEOUT", "Translation request timed out", true, reqId);
        } catch (IOException ex) {
            cachedAvailable = false;
            lastHealthCheckMs = System.currentTimeMillis();
            log.warn("translate io error req={} pair={}->{}: {}", reqId, source, target, ex.getClass().getSimpleName());
            return TranslationResult.failure(503, "MODEL_UNAVAILABLE", "Translation service unreachable", true, reqId);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return TranslationResult.failure(503, "MODEL_UNAVAILABLE", "Translation interrupted", true, reqId);
        }
    }

    private static String stripTrailingSlash(String url) {
        if (url == null) return "";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
