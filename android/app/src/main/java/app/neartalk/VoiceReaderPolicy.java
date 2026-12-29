package app.neartalk;

import java.util.ArrayDeque;
import java.util.Locale;

/** Main-thread playback policy. No Android dependencies, so tests can exercise it on the JVM. */
final class VoiceReaderPolicy {
    // At most one active utterance, plus a small backlog while a conversation is moving.
    static final int MAX_PENDING = 3;

    static final class Request {
        final Locale language;
        final String text, id;
        final boolean automatic;

        Request(Locale language, String text, boolean automatic, long serial) {
            this.language = language;
            this.text = text;
            this.automatic = automatic;
            id = Long.toString(serial);
        }
    }

    enum Decision { ACCEPTED, INTERRUPT, BUSY }
    private final ArrayDeque<Request> pending = new ArrayDeque<>();
    private Request current;
    private long serial;
    private boolean notified;

    Decision submit(Locale language, String text, boolean automatic) {
        boolean replace = false;
        if (!automatic) {
            // A tap supersedes stale automatic speech and the previous manual replay.
            replace = current != null;
            pending.clear();
            current = null;
        } else if (pending.size() >= MAX_PENDING) {
            return Decision.BUSY;
        }
        pending.addLast(new Request(language, text, automatic, ++serial));
        return replace ? Decision.INTERRUPT : Decision.ACCEPTED;
    }

    Request next() {
        if (current != null) return null;
        current = pending.pollFirst();
        return current;
    }

    Request finish(String id) {
        if (current == null || !current.id.equals(id)) return null;
        Request ended = current;
        current = null;
        return ended;
    }

    boolean shouldNotify(boolean automatic) {
        if (!automatic) return true;
        if (notified) return false;
        notified = true;
        return true;
    }

    void discard() {
        current = null;
        pending.clear();
        // Keep IDs unique even if a stopped engine delivers a delayed callback.
    }

    void clear() {
        discard();
        notified = false;
    }

    // Accent preference, then quality, then latency. Reject network-only or missing data first.
    static int score(Locale target, Locale offered, boolean needsNetwork, boolean notInstalled,
                     int quality, int latency) {
        if (needsNetwork || notInstalled) return -1;
        int match = SpeechLocale.match(target, offered);
        if (match < 0) return -1;
        int qualityRank = Math.max(0, Math.min(999, quality));
        int latencyRank = Math.max(0, Math.min(999, latency));
        return (match * 1000 + qualityRank) * 1000 + (999 - latencyRank);
    }
}
