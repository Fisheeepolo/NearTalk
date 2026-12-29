package app.neartalk;

import org.junit.Test;
import java.util.Locale;
import static org.junit.Assert.*;
import static app.neartalk.VoiceReaderPolicy.Decision.*;

public class VoiceReaderPolicyTest {
    private final VoiceReaderPolicy queue = new VoiceReaderPolicy();

    private int score(Locale voice, boolean network, boolean missing, int quality, int latency) {
        return VoiceReaderPolicy.score(Locale.US, voice, network, missing, quality, latency);
    }

    @Test public void networkMissingAndWrongLanguageCanNeverWin() {
        assertEquals(-1, score(Locale.US, true, false, 500, 10));
        assertEquals(-1, score(Locale.US, false, true, 500, 10));
        assertEquals(-1, score(Locale.UK, true, true, 500, 10));
        assertEquals(-1, score(Locale.CHINA, false, false, 500, 10));
        assertEquals(-1, score(null, false, false, 500, 10));
        assertTrue(score(Locale.UK, false, false, 100, 500) >= 0);
    }

    @Test public void voiceOrderIsAccentThenQualityThenLatency() {
        int regional = score(Locale.US, false, false, 100, 500);
        int high = score(Locale.US, false, false, 400, 500);
        int fast = score(Locale.US, false, false, 400, 100);
        assertTrue(regional > score(Locale.UK, false, false, 500, 100));
        assertTrue(fast > high);
        assertTrue(high > regional);
        assertTrue(score(Locale.US, false, false, Integer.MIN_VALUE, Integer.MAX_VALUE) >
                score(Locale.UK, false, false, Integer.MAX_VALUE, Integer.MIN_VALUE));
    }

    @Test public void manualOverridesActiveAndPendingAuto() {
        assertEquals(ACCEPTED, queue.submit(Locale.US, "first", true));
        VoiceReaderPolicy.Request old = queue.next();
        assertTrue(old.automatic);
        assertEquals(ACCEPTED, queue.submit(Locale.UK, "stale", true));
        assertNull(queue.next());
        assertEquals(INTERRUPT, queue.submit(Locale.JAPAN, "manual", false));
        VoiceReaderPolicy.Request manual = queue.next();
        assertFalse(manual.automatic);
        assertEquals(Locale.JAPAN, manual.language);
        assertNull(queue.finish(old.id));
        assertEquals(ACCEPTED, queue.submit(Locale.CHINA, "latest", true));
        assertNull(queue.next());
        assertSame(manual, queue.finish(manual.id));
        assertNull(queue.finish(manual.id));
        VoiceReaderPolicy.Request latest = queue.next();
        assertEquals("latest", latest.text);
        assertSame(latest, queue.finish(latest.id));
        assertNull(queue.next());
    }

    @Test public void manualBeforeInitializationReplacesBacklog() {
        for (int i = 0; i < VoiceReaderPolicy.MAX_PENDING; i++)
            assertEquals(ACCEPTED, queue.submit(Locale.US, "auto", true));
        assertEquals(BUSY, queue.submit(Locale.US, "overflow", true));
        assertEquals(ACCEPTED, queue.submit(Locale.UK, "picked", false));
        VoiceReaderPolicy.Request picked = queue.next();
        assertEquals("picked", picked.text);
        assertEquals(INTERRUPT, queue.submit(Locale.US, "another tap", false));
        assertNull(queue.finish(picked.id));
        VoiceReaderPolicy.Request last = queue.next();
        assertEquals("another tap", last.text);
        queue.finish(last.id);
        assertNull(queue.next());
    }

    @Test public void busyDoesNotDisplaceTheCurrentOrQueuedText() {
        queue.submit(Locale.ITALY, "manual", false);
        VoiceReaderPolicy.Request first = queue.next();
        for (int i = 0; i < VoiceReaderPolicy.MAX_PENDING; i++)
            assertEquals(ACCEPTED, queue.submit(Locale.US, "auto " + i, true));
        assertEquals(BUSY, queue.submit(Locale.US, "overflow", true));
        assertSame(first, queue.finish(first.id));
        for (int i = 0; i < VoiceReaderPolicy.MAX_PENDING; i++) {
            VoiceReaderPolicy.Request job = queue.next();
            assertEquals("auto " + i, job.text);
            queue.finish(job.id);
        }
        assertNull(queue.next());
    }

    @Test public void stopInvalidatesBothBacklogAndLateCompletion() {
        queue.submit(Locale.US, "old session", true);
        VoiceReaderPolicy.Request first = queue.next();
        queue.submit(Locale.US, "old backlog", true);
        queue.clear();
        assertNull(queue.next());
        queue.submit(Locale.CANADA, "new session", true);
        VoiceReaderPolicy.Request fresh = queue.next();
        assertNull(queue.finish(null));
        assertNull(queue.finish(first.id));
        assertSame(fresh, queue.finish(fresh.id));
    }

    @Test public void autoFailureNoticesAreOncePerSession() {
        assertTrue(queue.shouldNotify(true));
        assertTrue(queue.shouldNotify(false));
        assertTrue(queue.shouldNotify(false));
        assertFalse(queue.shouldNotify(true));
        queue.discard(); // Losing the engine is not a new chat session.
        assertFalse(queue.shouldNotify(true));
        queue.clear();
        assertTrue(queue.shouldNotify(true));
        assertFalse(queue.shouldNotify(true));
    }
}
