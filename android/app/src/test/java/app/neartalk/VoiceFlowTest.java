package app.neartalk;

import org.junit.Test;
import static org.junit.Assert.*;
import static app.neartalk.VoiceFlow.Engine.*;

public class VoiceFlowTest {
    @Test public void noNetworkFallback(){
        assertEquals(NO_PACK,VoiceFlow.choose("en",false,false,false,false));
        assertEquals(UNSUPPORTED,VoiceFlow.choose("fr",false,true,true,false));
        assertEquals(SYSTEM,VoiceFlow.choose("fr",false,true,true,true));
        assertEquals(SYSTEM,VoiceFlow.choose("zh-Hant",false,false,true,true));
        assertEquals(LOCAL,VoiceFlow.choose("zh-Hans",false,true,true,true));
        assertEquals(LOCAL,VoiceFlow.choose("ko",false,false,true,false));
    }
    @Test public void voiceLanguagesAndDialect(){
        for(String tag:Wire.LANGS){
            String local=VoiceFlow.localTag(tag,false);
            if(tag.startsWith("zh-")){
                assertEquals("zh",local);
                assertEquals("yue",VoiceFlow.localTag(tag,true));
                assertEquals(LOCAL,VoiceFlow.choose(tag,true,false,true,true));
            }else if(tag.equals("en") || tag.equals("ja") || tag.equals("ko")){
                assertEquals(tag,local);
                assertEquals(local,VoiceFlow.localTag(tag,true));
            }else assertNull(local);
        }
    }
    @Test public void noEchoOrAutoReadOnWarnings(){
        assertFalse(VoiceFlow.canAutoRead(false,true,false));
        assertTrue(VoiceFlow.canAutoRead(false,false,false));
        for(boolean fromLeft:new boolean[]{false,true}){
            assertTrue(VoiceFlow.canAutoRead(true,fromLeft,false));
            assertFalse(VoiceFlow.canAutoRead(true,fromLeft,true));
            assertFalse(VoiceFlow.canAutoRead(false,fromLeft,true));
        }
    }
    @Test public void earlyResultsWaitUntilRelease(){
        VoiceFlow.Turn t=new VoiceFlow.Turn();
        t.result("First");t.result("Duplicate");
        assertNull(t.take());assertTrue(t.lift());assertFalse(t.lift());
        assertEquals("First",t.take());assertNull(t.take());
    }
    @Test public void callbacksAfterCancelCannotBeDelivered(){
        for(int order=0;order<3;order++){
            VoiceFlow.Turn t=new VoiceFlow.Turn();
            if(order==1)t.lift();if(order==2)t.result("discard");
            t.discard();t.result("late");
            assertFalse(t.lift());assertNull(t.take());
        }
    }
    @Test public void lateResultsAreShownOnce(){
        VoiceFlow.Turn t=new VoiceFlow.Turn();
        assertTrue(t.lift());assertNull(t.take());
        t.result("你好");assertEquals("你好",t.take());
        t.result("late");assertNull(t.take());
    }
}
