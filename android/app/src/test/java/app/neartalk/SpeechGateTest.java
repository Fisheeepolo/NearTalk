package app.neartalk;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

/** Pure Java tests for PCM framing and acceptance. No microphone or model files. */
public final class SpeechGateTest {
    private static final int FRAME=512;
    private static boolean frames(int samples,float... scores) throws Exception {
        int[] i={0};
        return SpeechGate.detect(new short[samples],window->scores[i[0]++]);
    }

    @Test public void shortPressAndSilence() throws Exception {
        assertFalse(SpeechGate.detect(null,window->{throw new AssertionError();}));
        assertFalse(frames(0));
        assertFalse(frames(2559));
        assertFalse(SpeechGate.detect(new short[16000],window->0));
        assertTrue(frames(2560,.5f,.5f,.5f,.5f,.5f));
        assertFalse(frames(2560,1,1,.499f,1,1));
    }

    @Test public void countsOnlyContiguousSpeech() throws Exception {
        assertFalse(frames(9*FRAME,1,1,1,1,0,1,1,1,1));
        assertTrue(frames(9*FRAME,1,1,0,0,1,1,1,1,1));
        // No need to score the long silence following an accepted utterance.
        assertTrue(frames(16000,1,1,1,1,1));
        // No trailing silence is required.
        assertTrue(frames(7*FRAME,0,0,1,1,1,1,1));
        assertFalse(frames(6*FRAME-1,0,1,1,1,1,1));
    }

    @Test public void normalizedSamplesHistoryAndTail() throws Exception {
        short[] pcm=new short[5*FRAME+1];
        Arrays.fill(pcm,(short)123);
        pcm[0]=Short.MIN_VALUE;
        pcm[1]=Short.MAX_VALUE;
        for(int i=0;i<64;i++)pcm[FRAME-64+i]=(short)(i-30);
        pcm[5*FRAME]=8192;
        short[] before=pcm.clone();
        int[] calls={0};
        assertFalse(SpeechGate.detect(pcm,w->{
            assertEquals(FRAME+64,w.length);
            int frame=calls[0]++;
            if(frame==0){
                for(int i=0;i<64;i++)assertEquals(0f,w[i],0f);
                assertEquals(-1f,w[64],0);
                assertEquals(32767f/32768,w[65],0);
            }else if(frame==1){
                for(int i=0;i<64;i++)assertEquals((i-30)/32768f,w[i],0);
            }else if(frame==5){
                assertEquals(.25f,w[64],0);
                for(int i=65;i<w.length;i++)assertEquals(0f,w[i],0);
            }
            return 0;
        }));
        assertEquals(6,calls[0]);
        assertArrayEquals(before,pcm);
    }

    @Test public void freshStateAfterShortBurstAndException() throws Exception {
        short[] samples=new short[5*FRAME];
        Arrays.fill(samples,(short)30000);
        assertFalse(SpeechGate.detect(samples,w->w[0]==0?0:1));
        assertThrows(IllegalStateException.class,()->SpeechGate.detect(samples,w->Float.NaN));
        assertThrows(IllegalStateException.class,()->SpeechGate.detect(samples,w->Float.POSITIVE_INFINITY));
        assertThrows(IllegalStateException.class,()->SpeechGate.detect(samples,w->-.001f));
        assertFalse(frames(samples.length,1,0,0,0,0));
        assertTrue(SpeechGate.detect(samples,w->1));
        assertFalse(SpeechGate.detect(samples,w->w[0]==0?0:1));
    }

    @Test public void cancellationStopsBeforeNextFrame() throws Exception {
        try{
            assertThrows(InterruptedException.class,()->SpeechGate.detect(new short[5*FRAME],w->{
                Thread.currentThread().interrupt();
                return 1;
            }));
            assertTrue(Thread.currentThread().isInterrupted());
        }finally{Thread.interrupted();}
    }
}
