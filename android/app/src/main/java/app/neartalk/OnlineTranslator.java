package app.neartalk;

import android.os.Handler;
import android.os.Looper;
import okhttp3.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** HTTPS client for /v1/capabilities and /v1/translations (M2M100 via Shanghai Spring Boot). */
final class OnlineTranslator {
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    static final Set<String> SUPPORTED_LANGS = Set.of(
            "zh-Hans", "zh-Hant", "en", "ja", "ko", "fr", "de", "es", "ru", "pt", "it"
    );

    interface CapabilitiesCallback {
        void onResult(boolean relayReachable, boolean translationAvailable, Set<String> languages);
    }

    interface TranslationCallback {
        void onSuccess(String requestId, String translatedText, String engine, long elapsedMs);
        void onFailure(String requestId, String code, boolean retryable);
    }

    private final OkHttpClient client;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Call> inFlight = new ConcurrentHashMap<>();

    OnlineTranslator() {
        this.client = new OkHttpClient.Builder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(9, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.SECONDS)
                .callTimeout(10, TimeUnit.SECONDS)
                .build();
    }

    static boolean supportsPair(String source, String target) {
        if (source == null || target == null) return false;
        return SUPPORTED_LANGS.contains(source)
                && SUPPORTED_LANGS.contains(target)
                && !Wire.model(source).equals(Wire.model(target));
    }

    void fetchCapabilities(String apiBase, CapabilitiesCallback cb) {
        Request req = new Request.Builder()
                .url(apiBase + "/v1/capabilities")
                .get()
                .header("Cache-Control", "no-store")
                .build();
        client.newCall(req).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                main.post(() -> cb.onResult(false, false, SUPPORTED_LANGS));
            }
            @Override public void onResponse(Call call, Response response) {
                boolean relayOk = false;
                boolean transOk = false;
                Set<String> langs = new LinkedHashSet<>(SUPPORTED_LANGS);
                try (Response r = response) {
                    if (r.isSuccessful() && r.body() != null) {
                        JSONObject root = new JSONObject(r.body().string());
                        relayOk = root.optJSONObject("relay") != null && root.optJSONObject("relay").optBoolean("enabled", false);
                        JSONObject tr = root.optJSONObject("translation");
                        if (tr != null) {
                            transOk = tr.optBoolean("enabled", false) && tr.optBoolean("available", false);
                            JSONArray arr = tr.optJSONArray("languages");
                            if (arr != null && arr.length() > 0) {
                                langs.clear();
                                for (int i = 0; i < arr.length(); i++) langs.add(arr.optString(i));
                            }
                        }
                    }
                } catch (Exception ignored) {
                    relayOk = false;
                    transOk = false;
                }
                final boolean fRelay = relayOk;
                final boolean fTrans = transOk;
                final Set<String> fLangs = langs;
                main.post(() -> cb.onResult(fRelay, fTrans, fLangs));
            }
        });
    }

    void translate(
            String apiBase,
            String serviceToken,
            boolean samePhone,
            String requestId,
            String source,
            String target,
            String text,
            TranslationCallback cb
    ) {
        if (!supportsPair(source, target)) {
            main.post(() -> cb.onFailure(requestId, "UNSUPPORTED_LANGUAGE", false));
            return;
        }
        try {
            JSONObject body = new JSONObject();
            body.put("requestId", requestId);
            body.put("source", source);
            body.put("target", target);
            body.put("text", text);
            body.put("consent", true);

            Request.Builder rb = new Request.Builder()
                    .url(apiBase + "/v1/translations")
                    .post(RequestBody.create(body.toString(), JSON))
                    .header("Cache-Control", "no-store");
            if (serviceToken != null && !serviceToken.isEmpty()) {
                rb.header("Authorization", "Bearer " + serviceToken);
            } else if (samePhone) {
                rb.header("X-NearTalk-Mode", "same-phone");
            }

            Call call = client.newCall(rb.build());
            Call prev = inFlight.put(requestId, call);
            if (prev != null) prev.cancel();

            call.enqueue(new Callback() {
                @Override public void onFailure(Call c, IOException e) {
                    inFlight.remove(requestId, c);
                    if (c.isCanceled()) return;
                    String code = (e instanceof java.net.SocketTimeoutException || e instanceof java.io.InterruptedIOException)
                            ? "TRANSLATION_TIMEOUT" : "NETWORK_ERROR";
                    main.post(() -> cb.onFailure(requestId, code, true));
                }
                @Override public void onResponse(Call c, Response response) {
                    inFlight.remove(requestId, c);
                    if (c.isCanceled()) {
                        response.close();
                        return;
                    }
                    try (Response r = response) {
                        String raw = r.body() != null ? r.body().string() : "";
                        JSONObject json = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
                        if (r.isSuccessful()) {
                            String translated = json.optString("text", "");
                            String engine = json.optString("engine", "m2m100-418m-int8");
                            long elapsed = json.optLong("elapsedMs", 0L);
                            if (!Wire.blank(translated)) {
                                main.post(() -> cb.onSuccess(requestId, translated, engine, elapsed));
                                return;
                            }
                            main.post(() -> cb.onFailure(requestId, "EMPTY_TRANSLATION", true));
                            return;
                        }
                        String code = json.optString("code", r.code() == 504 ? "TRANSLATION_TIMEOUT" : "SERVER_ERROR");
                        boolean retryable = json.optBoolean("retryable", r.code() >= 500 || r.code() == 429);
                        main.post(() -> cb.onFailure(requestId, code, retryable));
                    } catch (Exception ex) {
                        main.post(() -> cb.onFailure(requestId, "PARSE_ERROR", true));
                    }
                }
            });
        } catch (Exception ex) {
            main.post(() -> cb.onFailure(requestId, "CLIENT_ERROR", false));
        }
    }

    void cancelAll() {
        for (Call c : inFlight.values()) c.cancel();
        inFlight.clear();
    }
}
