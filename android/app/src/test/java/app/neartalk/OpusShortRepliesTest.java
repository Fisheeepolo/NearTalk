package app.neartalk;

import org.junit.Test;
import static org.junit.Assert.*;

public final class OpusShortRepliesTest {
    @Test public void shortGreetingsWithOrWithoutPunctuation(){
        assertEquals("早上好",lookup("Good morning"));
        assertEquals("早上好",lookup("  good\u00a0 MORNING  "));
        assertEquals("早上好。",lookup("Good Morning."));
        assertEquals("早上好！",lookup("GOOD MORNING！"));
        assertEquals("下午好",lookup("Good afternoon"));
        assertEquals("晚上好",lookup("good evening"));
        assertEquals("晚安",lookup("good night"));
        assertEquals("你好",lookup("Hi"));
        assertEquals("你好",lookup("hi there"));
        assertEquals("你好！",lookup("Hello!"));
        assertEquals("欢迎",lookup("Welcome"));
    }
    @Test public void standaloneRepliesPreservePolarity(){
        assertEquals("不",lookup("No"));
        assertEquals("是的",lookup("Yes"));
        assertEquals("不用了，谢谢",lookup("no thanks"));
        assertEquals("不用了，谢谢。",lookup("No thank you."));
        assertEquals("谢谢",lookup("thanks"));
        assertEquals("谢谢！",lookup("Thank you !"));
        assertEquals("对不起",lookup("Sorry"));
        assertEquals("再见",lookup("Bye"));
        assertEquals("再见。",lookup("Goodbye。"));
    }
    @Test public void noPartialOrAmbiguousMatches(){
        for(String s:new String[]{"Good morning Sarah","Good morning, everyone","No. 5","No tickets",
                "Good morning?","Hello?!","Yes？","Thank you\nplease wait","Good\nmorning",
                "Bye bye","No no no","Excuse me?","fine","hello 🙂","Hi, thanks","", "你好"}) {
            assertNull(s,lookup(s));
        }
        assertNull(OpusShortReplies.lookup("zh","Good morning"));
        assertNull(OpusShortReplies.lookup("it","No"));
    }
    @Test public void screenShortHanLoopsWithoutChangingActualRepetitions(){
        assertTrue(MessageChecks.loops("Good morning","早早早早早"));
        assertTrue(MessageChecks.loops("Good morning","早早早"));
        assertTrue(MessageChecks.loops("Yes","是 是 是"));
        assertTrue(MessageChecks.loops("Bye!","拜拜拜!"));
        assertFalse(MessageChecks.loops("Thank you","谢谢"));
        assertFalse(MessageChecks.loops("No no no","不不不"));
        assertFalse(MessageChecks.loops("Ha ha ha","哈哈哈哈"));
        assertFalse(MessageChecks.loops("Ha","哈哈哈"));
        assertFalse(MessageChecks.loops("Room 333","333"));
        assertFalse(MessageChecks.loops("Why","???"));
        assertFalse(MessageChecks.loops("Tomorrow","明天见"));
    }
    private static String lookup(String s){return OpusShortReplies.lookup("en",s);}
}
