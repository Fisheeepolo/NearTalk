package app.neartalk;

import java.util.ArrayDeque;

/** Main-thread only. The next SDK Task starts after the previous one completes,
 * even across two directions or an Activity restart. Never block an SDK worker. */
final class TranslationQueue {
    interface Request { void start(Runnable done); }
    private static final class Entry {
        final Object owner;
        final Request job;
        Entry(Object owner,Request job){this.owner=owner;this.job=job;}
    }
    static final int LIMIT=12;
    private final ArrayDeque<Entry> waiting=new ArrayDeque<>();
    private Entry current;

    boolean submit(Object owner,Request job) {
        if(waiting.size()>=LIMIT)return false;
        waiting.addLast(new Entry(owner,job));
        next();
        return true;
    }

    void abandon(Object owner){
        // An in-flight native call is not cancelable. Keep its slot until the real callback.
        waiting.removeIf(entry->entry.owner==owner);
    }

    private void next(){
        if(current!=null || waiting.isEmpty())return;
        Entry entry=current=waiting.removeFirst();
        Runnable done=()->{
            if(current!=entry)return;
            current=null;
            next();
        };
        try{entry.job.start(done);}
        catch(RuntimeException | LinkageError failure){done.run();throw failure;}
    }
}
