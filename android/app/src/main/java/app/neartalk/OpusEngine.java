package app.neartalk;

import android.app.ActivityManager;
import android.content.Context;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** All calls are submitted on the main thread. Only the single worker touches native sessions. */
final class OpusEngine {
    private final ModelPack pack;
    private final ActivityManager memory;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor pool=new ThreadPoolExecutor(1,1,0L,TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),r->{Thread t=new Thread(r,"NearTalk-OPUS");t.setPriority(4);return t;});
    private final Map<String,MobileOpus> engines=new HashMap<>();
    private volatile long generation;
    private volatile boolean closed;
    OpusEngine(Context context,ModelPack pack) {
        this.pack=pack;
        memory=context.getApplicationContext().getSystemService(ActivityManager.class);
    }
    private static final int MAX_QUEUE=6;
    private MobileOpus get(String source) throws Exception {
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        if(memory!=null)memory.getMemoryInfo(info);
        if(info.lowMemory){
            closeAll();
            throw new IllegalStateException("Not enough free RAM");
        }
        MobileOpus engine=engines.get(source);
        if(engine!=null)return engine;
        if(memory==null || memory.isLowRamDevice() ||
                info.totalMem<3500L*1024*1024 || info.availMem<info.threshold+600L*1024*1024)
            closeAll();
        int threads=Math.max(1,Math.min(4,Runtime.getRuntime().availableProcessors()));
        engine=new MobileOpus(pack.dir(),source,threads);
        engines.put(source,engine);
        return engine;
    }
    private void closeAll(){
        for(MobileOpus engine:engines.values()){
            try{engine.close();}catch(Exception | LinkageError ignored){}
        }
        engines.clear();
    }
    void translate(String from,String to,String text,OfflinePacks.Result callback) {
        if(closed || !pack.ready() || !Conversation.opusPair(from,to) || pool.getQueue().size()>=MAX_QUEUE) {
            callback.complete(null);
            return;
        }
        long session=generation;
        long deadline=SystemClock.elapsedRealtime()+19000;
        BooleanSupplier abort=()->closed || generation!=session || SystemClock.elapsedRealtime()>=deadline;
        pool.execute(()->{
            if(closed || generation!=session)return;
            String value=null;
            try {
                if(!abort.getAsBoolean()) {
                    MobileOpus model=get(Wire.model(from));
                    value=model.translate(text,abort);
                }
            } catch(IllegalArgumentException unsupported) {
                // Very long inputs or unsupported tokenization can still use a standard pack.
            } catch(Exception | LinkageError | OutOfMemoryError failure) {
                closeAll();
            }
            String result=abort.getAsBoolean() || Wire.blank(value) ||
                    Wire.bytes(value).length>Wire.MAX_TRANSLATION?null:value;
            main.post(()->{if(!closed && session==generation)callback.complete(result);});
        });
    }
    /** Release only after the current native inference step returns. Never close a session mid-call. */
    void release(){
        if(closed)return;
        generation++;
        pool.getQueue().clear();
        main.removeCallbacksAndMessages(null);
        if(pool.getPoolSize()!=0)pool.execute(this::closeAll);
    }
    void trim(){
        if(!closed && pool.getPoolSize()!=0)pool.execute(this::closeAll);
    }
    void close(){
        if(closed)return;
        release();closed=true;
        pool.shutdown();
    }
}
