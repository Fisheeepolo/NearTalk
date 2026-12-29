package app.neartalk;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PackQueueTest {
    @Test public void temporaryPairDoesNotChangeTripConsent(){
        PackQueue queue=new PackQueue();
        queue.request("de",false);queue.request("th",false);
        queue.request("zh",true);
        assertNull(queue.next(false,false));
        assertEquals("zh",queue.next(false,true));
        queue.remove("zh");
        assertNull(queue.next(false,true));
        assertEquals("de",queue.next(true,true));
        queue.remove("de");
        assertEquals("th",queue.next(true,true));
    }
    @Test public void repeatedLanguagesAreMergedOnlyUntilConsumed(){
        PackQueue queue=new PackQueue();
        queue.request("ja",false);queue.request("ja",true);queue.request("ja",false);
        assertTrue(queue.allowsCellular("ja"));
        queue.remove("ja");
        assertTrue(queue.isEmpty());
        queue.request("ja",false);
        assertFalse(queue.allowsCellular("ja"));
    }
    @Test public void excludesInstalledLanguagesAndClearsFailures(){
        PackQueue queue=new PackQueue();
        queue.request("zh",true);queue.request("es",false);
        queue.removeAll(Collections.singleton("zh"));
        assertFalse(queue.contains("zh"));
        Set<String> failed=new HashSet<>();
        queue.failAll(failed);
        assertEquals(Collections.singleton("es"),failed);
        assertTrue(queue.isEmpty());
        assertFalse(queue.allowsCellular("es"));
    }
}
