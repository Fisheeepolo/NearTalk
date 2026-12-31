package app.neartalk;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MotionTest {
    @Test
    public void reducedMotionReturnsZeroDuration() {
        assertEquals(0L, Motion.adjustDuration(Motion.SCREEN_IN, 0f));
        assertEquals(0L, Motion.adjustDuration(Motion.BASE, -1f));
        assertEquals(0L, Motion.adjustDuration(0L, 1f));
    }

    @Test
    public void normalAndSlowScalesPreserveBaseDuration() {
        assertEquals(Motion.SCREEN_IN, Motion.adjustDuration(Motion.SCREEN_IN, 1f));
        assertEquals(Motion.BASE, Motion.adjustDuration(Motion.BASE, 1.5f));
        assertEquals(Motion.FAST, Motion.adjustDuration(Motion.FAST, 2f));
    }

    @Test
    public void halfScaleRemainsSnappierYetVisible() {
        long setDur = Motion.adjustDuration(Motion.SCREEN_IN, 0.5f);
        long wallClock = Math.round(setDur * 0.5f);
        assertTrue("Expected compensated duration above base so wall-clock stays visible", setDur > Motion.SCREEN_IN);
        assertTrue("Expected 0.5x wall-clock to stay faster than 1.0x", wallClock < Motion.SCREEN_IN);
        assertTrue("Expected 0.5x wall-clock to stay >= 220ms for screen transitions", wallClock >= 220L);
    }

    @Test
    public void extremeSmallScaleIsCapped() {
        long setDur = Motion.adjustDuration(300L, 0.05f);
        assertEquals(660L, setDur);
    }
}
