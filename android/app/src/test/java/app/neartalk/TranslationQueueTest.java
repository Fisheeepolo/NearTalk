package app.neartalk;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public final class TranslationQueueTest {
    @Test public void oppositeDirectionsWaitForActualCompletion(){
        TranslationQueue queue=new TranslationQueue();
        List<Runnable> pending=new ArrayList<>();
        List<String> order=new ArrayList<>();
        Object owner=new Object();
        assertTrue(queue.submit(owner,done->{order.add("zh-ja");pending.add(done);}));
        assertTrue(queue.submit(owner,done->{order.add("ja-zh");pending.add(done);}));
        assertTrue(queue.submit(new Object(),done->{order.add("delete");done.run();}));
        assertEquals(List.of("zh-ja"),order);
        pending.get(0).run();
        pending.get(0).run();
        assertEquals(List.of("zh-ja","ja-zh"),order);
        pending.get(1).run();
        assertEquals(List.of("zh-ja","ja-zh","delete"),order);
    }
    @Test public void detachAndReopenDoesNotOverlap(){
        TranslationQueue queue=new TranslationQueue();
        Object old=new Object(),fresh=new Object();
        List<Runnable> busy=new ArrayList<>();
        queue.submit(old,busy::add);
        queue.submit(old,done->fail("stale job"));
        queue.abandon(old);
        queue.submit(fresh,busy::add);
        assertEquals(1,busy.size());
        busy.get(0).run();
        assertEquals(2,busy.size());
        busy.get(1).run();
    }
    @Test public void queueIsBoundedAndSurvivesSynchronousFailure(){
        TranslationQueue queue=new TranslationQueue();
        assertThrows(LinkageError.class,()->queue.submit(this,done->{throw new LinkageError();}));
        List<Runnable> first=new ArrayList<>();
        assertTrue(queue.submit(this,first::add));
        List<Integer> results=new ArrayList<>();
        for(int i=0;i<TranslationQueue.LIMIT;i++){
            int n=i;
            assertTrue(queue.submit(this,done->{results.add(n);done.run();}));
        }
        assertFalse(queue.submit(this,done->fail()));
        first.get(0).run();
        assertEquals(TranslationQueue.LIMIT,results.size());
        assertTrue(queue.submit(this,Runnable::run));
    }
}
