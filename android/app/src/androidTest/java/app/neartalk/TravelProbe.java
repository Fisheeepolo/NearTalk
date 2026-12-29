package app.neartalk;

import android.app.Instrumentation;
import android.content.Context;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.os.SystemClock;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.translate.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Optional test APK. Only consumes hand-written test cases in the debug profile.
 * Download and evaluation are deliberately separate. The evaluation refuses an active network. */
final class TravelProbe {
    private final Instrumentation test;
    private final Context context;
    private final RemoteModelManager manager=RemoteModelManager.getInstance();
    TravelProbe(Instrumentation test){
        this.test=test;
        context=test.getTargetContext();
    }
    private synchronized void status(String value){
        Bundle b=new Bundle();
        b.putString("travel",value);test.sendStatus(1,b);
    }
    private boolean prepare(String code,boolean download){
        try{
            if(code.equals("en"))return true;
            TranslateRemoteModel model=new TranslateRemoteModel.Builder(code).build();
            boolean loaded=Tasks.await(manager.isModelDownloaded(model),15,TimeUnit.SECONDS);
            if(!loaded && download){
                Tasks.await(manager.download(model,new DownloadConditions.Builder().requireWifi().build()),
                        135,TimeUnit.SECONDS);
                loaded=Tasks.await(manager.isModelDownloaded(model),15,TimeUnit.SECONDS);
            }
            status(code+" "+(loaded?"ready":"missing"));
            return loaded;
        }catch(Exception failure){
            status(code+" "+(failure.getCause()!=null?failure.getCause():failure).getClass().getSimpleName());
            return false;
        }
    }
    // Invoke the real production path, including its model lookup and completion listeners.
    // One instrumentation launch must start a fresh, offline process for each cold trial.
    private void simultaneous(String code,Bundle result) throws Exception {
        ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
        if(cm==null || cm.getActiveNetwork()!=null)throw new IllegalStateException("Needs offline device");
        if(!Arrays.asList(Wire.LANGS).contains(code) || Wire.model(code).equals("zh"))
            throw new IllegalArgumentException("Pick a non-Chinese target");
        java.util.concurrent.atomic.AtomicReference<OfflinePacks> owner=new java.util.concurrent.atomic.AtomicReference<>();
        CountDownLatch ready=new CountDownLatch(1);
        test.runOnMainSync(()->{
            OfflinePacks packs=new OfflinePacks(context);owner.set(packs);
            packs.observe(()->{});
            packs.refresh(ready::countDown);
        });
        try{
            if(!ready.await(15,TimeUnit.SECONDS))throw new IOException("Model lookup timeout");
            final int count=8;
            String[] replies=new String[count];
            CountDownLatch done=new CountDownLatch(count);
            test.runOnMainSync(()->{
                for(int i=0;i<count;i++){
                    int index=i;
                    String from=i%2==0?"zh-Hans":code;
                    String to=i%2==0?code:"zh-Hans";
                    owner.get().translate(from,to,Wire.example(from),v->{replies[index]=v;done.countDown();});
                }
            });
            if(!done.await(35,TimeUnit.SECONDS))throw new IOException("Cold response timeout");
            for(int i=0;i<count;i++) {
                String from=i%2==0?"zh-Hans":code;
                if(Wire.blank(replies[i]) || Wire.example(from).equals(replies[i]) ||
                        !replies[i].equals(replies[i%2]))throw new IOException("Missing or mismatched response");
            }
            if(cm.getActiveNetwork()!=null)throw new IllegalStateException("Unexpected network");
            result.putInt("simultaneous",count);
            result.putBoolean("offline",true);
        }finally{test.runOnMainSync(()->owner.get().close());}
    }
    void run(String action,String list,boolean download,Bundle result) throws Exception {
        if(action.equals("simultaneous") && !download){simultaneous(list,result);return;}
        if(action.equals("prepare")){
            LinkedHashSet<String> codes=new LinkedHashSet<>();
            for(String lang:list.split(",")){
                String code=Wire.model(lang);
                if(!TranslateLanguage.getAllLanguages().contains(code))throw new IllegalArgumentException("Unknown language");
                codes.add(code);
            }
            ExecutorService pool=Executors.newFixedThreadPool(3);
            Map<String,Future<Boolean>> jobs=new LinkedHashMap<>();
            try{
                for(String c:codes)jobs.put(c,pool.submit(()->prepare(c,download)));
                List<String> missing=new ArrayList<>();
                for(String c:codes)if(!jobs.get(c).get())missing.add(c);
                result.putString("missing",missing.toString());
                result.putInt("ready",codes.size()-missing.size());
            }finally{pool.shutdownNow();}
            return;
        }
        if(!action.equals("run") || download)throw new IllegalArgumentException("Unknown test mode");
        ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
        if(cm==null || cm.getActiveNetwork()!=null)throw new IllegalStateException("Disable networking for this test");
        Set<String> codes=new HashSet<>();
        for(TranslateRemoteModel model:Tasks.await(manager.getDownloadedModels(TranslateRemoteModel.class),20,TimeUnit.SECONDS))
            codes.add(model.getLanguage());
        codes.add("en");
        int count=0,failed=0;
        String previous="";
        Translator active=null;
        try(BufferedReader in=new BufferedReader(new InputStreamReader(context.openFileInput("travel-in.tsv"),StandardCharsets.UTF_8));
            PrintWriter out=new PrintWriter(new OutputStreamWriter(
                    context.openFileOutput("travel-out.tsv",Context.MODE_PRIVATE),StandardCharsets.UTF_8),true)){
            String row;
            while((row=in.readLine())!=null) {
                String[] f=row.split("\t",4);
                if(f.length!=4 || !f[0].matches("[A-Za-z0-9_\\-]+"))throw new IOException("Fixture format");
                String a=Wire.model(f[1]),b=Wire.model(f[2]),pair=a+"-"+b;
                if(a.equals(b))throw new IllegalArgumentException("Identical models");
                if(!pair.equals(previous)){
                    if(cm.getActiveNetwork()!=null)throw new IllegalStateException("Unexpected network");
                    if(active!=null){active.close();active=null;}
                    previous=pair;
                    status("pair "+pair);
                    if(codes.contains(a) && codes.contains(b)){
                        active=OfflinePacks.newTranslator(a,b);
                    }
                }
                String text="",state="missing";
                long start=SystemClock.elapsedRealtimeNanos();
                if(active!=null)try{
                    text=Tasks.await(active.translate(f[3]),25,TimeUnit.SECONDS).trim().replaceAll("[\\t\\r\\n]"," ");
                    state=text.isEmpty()?"empty":"ok";
                }catch(Exception failure){state=failure.getClass().getSimpleName();}
                if(!state.equals("ok"))failed++;
                double ms=(SystemClock.elapsedRealtimeNanos()-start)/1e6;
                out.println(f[0]+"\t"+state+"\t"+ms+"\t"+text);
                count++;
            }
            if(out.checkError())throw new IOException("Output failure");
        }finally{if(active!=null)active.close();}
        if(cm.getActiveNetwork()!=null)throw new IllegalStateException("Unexpected network");
        result.putInt("processed",count);
        result.putInt("failed",failed);
        result.putBoolean("offline",true);
    }
}
