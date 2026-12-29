package app.neartalk;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Reads a translation using the system engine's installed, offline voices.
 * The activity owns one reader and calls its methods on the main thread.
 */
final class VoiceReader {
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final VoiceReaderPolicy policy = new VoiceReaderPolicy();
    private Consumer<String> notice;
    private TextToSpeech engine;
    private int generation;
    private boolean ready, closed, unavailable;
    private Runnable deadline;

    VoiceReader(Context context, Consumer<String> notice) {
        app = context.getApplicationContext();
        this.notice = notice;
    }

    void speak(String language, String text, boolean automatic) {
        if (closed || (automatic && unavailable)) return;
        Locale locale = SpeechLocale.forTag(language);
        if (locale.getLanguage().isEmpty()) {
            report(automatic, "language");
            return;
        }
        if (Wire.blank(text) || text.length() > TextToSpeech.getMaxSpeechInputLength()
                || Wire.bytes(text).length > Wire.MAX_TRANSLATION) {
            report(automatic, "failed");
            return;
        }
        switch (policy.submit(locale, text, automatic)) {
            case BUSY -> { report(automatic, "busy"); return; }
            case INTERRUPT -> {
                cancelDeadline();
                interrupt();
            }
            case ACCEPTED -> { }
        }
        if (engine == null) initialize();
        else pump();
    }

    private void report(boolean automatic, String error) {
        if (!closed && notice != null && policy.shouldNotify(automatic)) notice.accept(error);
    }

    private void initialize() {
        int token = ++generation;
        unavailable = false;
        try {
            // Even immediate initialization failures can be reported during construction.
            engine = new TextToSpeech(app, status -> main.post(() -> initialized(token, status)));
            deadline = () -> initialized(token, TextToSpeech.ERROR);
            main.postDelayed(deadline, 8000);
        } catch (RuntimeException ex) {
            initialized(token, TextToSpeech.ERROR);
        }
    }

    private void initialized(int token, int status) {
        if (closed || token != generation || ready) return;
        cancelDeadline();
        try {
            ready = status == TextToSpeech.SUCCESS && engine != null
                    && engine.setOnUtteranceProgressListener(listener) == TextToSpeech.SUCCESS;
        } catch (RuntimeException ex) {
            ready = false;
        }
        if (ready) {
            pump();
        } else {
            VoiceReaderPolicy.Request first = policy.next();
            policy.discard();
            release();
            unavailable = true; // Retry on a manual tap or in a new session.
            if (first != null) report(first.automatic, "unavailable");
        }
    }

    private static int score(Locale language, Voice voice) {
        if (voice == null || voice.getName() == null || voice.getName().isEmpty()) return -1;
        Set<String> features = voice.getFeatures();
        // Selecting a voice with this flag can itself trigger a download.
        return VoiceReaderPolicy.score(language, voice.getLocale(), voice.isNetworkConnectionRequired(),
                features == null || features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED),
                voice.getQuality(), voice.getLatency());
    }

    private String select(Locale language) {
        Set<Voice> voices = engine.getVoices();
        if (voices == null || voices.isEmpty()) return "unavailable";
        Voice candidate = null;
        int highest = -1;
        for (Voice voice : voices) {
            int rank = score(language, voice);
            if (rank < 0) continue;
            if (candidate == null || rank > highest || (rank == highest
                    && voice.getName().compareTo(candidate.getName()) < 0)) {
                candidate = voice;
                highest = rank;
            }
        }
        // Do not use setLanguage or the engine's default voice as an implicit fallback.
        if (candidate == null || engine.setVoice(candidate) != TextToSpeech.SUCCESS) return "language";
        Voice actual = engine.getVoice();
        if (score(language, actual) < 0 || !candidate.getName().equals(actual.getName())) return "language";
        return null;
    }

    private void pump() {
        if (closed || !ready) return;
        VoiceReaderPolicy.Request job = policy.next();
        if (job == null) return;
        String error;
        try {
            error = select(job.language);
            if (error == null) {
                if (engine.speak(job.text, TextToSpeech.QUEUE_FLUSH, null, job.id) == TextToSpeech.SUCCESS) {
                    // Bound stalls when an engine does not deliver a completion callback.
                    deadline = () -> {
                        interrupt();
                        finish(job.id, "failed");
                    };
                    main.postDelayed(deadline, Math.min(240000L, 15000L + 300L * job.text.length()));
                    return;
                }
                error = "failed";
            }
        } catch (RuntimeException ex) {
            error = "failed";
        }
        finish(job.id, error);
    }

    private void finish(String id, String error) {
        VoiceReaderPolicy.Request ended = policy.finish(id);
        if (ended == null) return;
        cancelDeadline();
        if (error != null) report(ended.automatic, error);
        if (ready) main.post(this::pump);
    }

    // Engine callbacks may arrive concurrently or after stop. IDs never include user text.
    private final UtteranceProgressListener listener = new UtteranceProgressListener() {
        @Override public void onStart(String id) {}
        @Override public void onDone(String id) { main.post(() -> finish(id, null)); }
        @SuppressWarnings("deprecation")
        @Override public void onError(String id) { main.post(() -> finish(id, "failed")); }
        @Override public void onError(String id, int code) {
            String error = code == TextToSpeech.ERROR_NOT_INSTALLED_YET ? "language" : "failed";
            main.post(() -> finish(id, error));
        }
        @Override public void onStop(String id, boolean interrupted) {
            main.post(() -> finish(id, "failed"));
        }
    };

    private void cancelDeadline() {
        if (deadline != null) main.removeCallbacks(deadline);
        deadline = null;
    }

    private void interrupt() {
        if (ready && engine != null) {
            try { engine.stop(); } catch (RuntimeException ignored) {}
        }
    }

    private void release() {
        ++generation;
        main.removeCallbacksAndMessages(null);
        deadline = null;
        interrupt();
        if (engine != null) {
            try { engine.shutdown(); } catch (RuntimeException ignored) {}
            engine = null;
        }
        ready = unavailable = false;
    }

    void silence() {
        policy.discard();
        // Preserve the per-session failure notice across successive mic presses.
        if (ready) {
            cancelDeadline();
            interrupt();
        } else if (engine != null) {
            release();
        }
    }

    void stop() {
        policy.clear();
        release();
    }

    void close() {
        closed = true;
        notice = null;
        stop();
    }
}
