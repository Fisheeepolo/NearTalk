package app.neartalk;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import java.util.*;

/** Downloading is explicit. An actual translation never calls downloadModelIfNeeded(). */
final class OfflinePacks {
    enum Status { BUILTIN, READY, FETCHING, QUEUED, WAITING, MISSING, FAILED, REMOVING }
    interface Result { void complete(String translated); }
    // ML Kit's native initialization is process-wide. Cold translators for opposite
    // directions must never race, including across a destroyed and recreated Activity.
    // The executor is owned by the process and does not retain an Activity.
    private static final java.util.concurrent.Executor TRANSLATION_WORKER=
            java.util.concurrent.Executors.newSingleThreadExecutor(
                    task->new Thread(task,"NearTalk-MLKit"));
    static Translator newTranslator(String from,String to){
        return Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(from).setTargetLanguage(to)
                .setExecutor(TRANSLATION_WORKER).build());
    }
    private final RemoteModelManager manager;
    private static RemoteModelManager managerIfAvailable(){
        try{return RemoteModelManager.getInstance();}
        catch(RuntimeException | LinkageError unavailable){return null;}
    }
    private final ConnectivityManager network;
    private final Set<String> installed=new HashSet<>(), failed=new HashSet<>(), erasing=new HashSet<>();
    private final PackQueue queue=new PackQueue();
    private String active;
    private int revision;
    private Runnable listener;
    // Each direction owns a translator for the active chat. A reply can arrive before
    // an earlier task finishes, so swapping a single Translator would close it mid-flight.
    private final Map<String,Translator> translators=new HashMap<>();
    private static final TranslationQueue JOBS=new TranslationQueue();
    private Translator running;
    private boolean registered;
    private final android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
    private final ConnectivityManager.NetworkCallback onNetwork=new ConnectivityManager.NetworkCallback() {
        @Override public void onLost(Network network){main.post(OfflinePacks.this::changed);}
        @Override public void onAvailable(Network network){main.post(OfflinePacks.this::next);}
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps){main.post(OfflinePacks.this::next);}
    };
    OfflinePacks(Context context) {
        manager=managerIfAvailable();
        network=context.getApplicationContext().getSystemService(ConnectivityManager.class);
        if(network!=null) {
            try {network.registerDefaultNetworkCallback(onNetwork);registered=true;}catch(RuntimeException ignored){}
        }
    }
    void observe(Runnable listener){this.listener=listener;}
    private void changed(){if(listener!=null)listener.run();}
    private TranslateRemoteModel remote(String code){return new TranslateRemoteModel.Builder(code).build();}
    void refresh(Runnable after) {
        int seen=revision;
        if(manager==null){finishRefresh(after);return;}
        try{
            manager.getDownloadedModels(TranslateRemoteModel.class).addOnCompleteListener(task->{
                if(task.isSuccessful() && seen==revision){
                    installed.clear();
                    for(TranslateRemoteModel model:task.getResult()) installed.add(model.getLanguage());
                    failed.removeAll(installed);
                    queue.removeAll(installed);
                }
                finishRefresh(after);
            });
        }catch(RuntimeException | LinkageError unavailable){finishRefresh(after);}
    }
    private void finishRefresh(Runnable after){
        if(listener==null)return;
        after.run();
        changed();
        next();
    }
    boolean ready(String tag) {
        String code=Wire.model(tag);
        return code.equals("en") || (installed.contains(code) && !erasing.contains(code));
    }
    boolean canTranslate(String source,String target){
        return ready(source) && ready(target) && !Wire.model(source).equals(Wire.model(target));
    }
    boolean waitsForWifi(String tag){ return !queue.allowsCellular(Wire.model(tag)); }
    private NetworkCapabilities capabilities() {
        try { return network==null?null:network.getNetworkCapabilities(network.getActiveNetwork()); }
        catch(SecurityException e) {return null;}
    }
    boolean onWifi() {
        NetworkCapabilities c=capabilities();
        return c!=null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
    }
    boolean online(){
        NetworkCapabilities c=capabilities();
        return c!=null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }
    Status status(String tag){
        String code=Wire.model(tag);
        if(code.equals("en"))return Status.BUILTIN;
        if(manager==null)return Status.FAILED;
        if(erasing.contains(code))return Status.REMOVING;
        if(ready(tag))return Status.READY;
        if(code.equals(active))return Status.FETCHING;
        if(queue.contains(code))return (queue.allowsCellular(code)?online():onWifi())?Status.QUEUED:Status.WAITING;
        if(failed.contains(code))return Status.FAILED;
        return Status.MISSING;
    }
    List<String> localTags() {
        List<String> all=new ArrayList<>();
        for(String tag:Wire.LANGS) if(!tag.equals("en") && !tag.equals("zh-Hant") && installed.contains(Wire.model(tag)))all.add(tag);
        return all;
    }
    void prepare(Collection<String> tags,boolean useCellular,boolean retry) {
        queue.clear();
        enqueue(tags,useCellular,retry);
    }
    /** Preparing an additional pair in the current conversation must not replace a trip. */
    void enqueue(Collection<String> tags,boolean useCellular,boolean retry) {
        for(String tag:tags) {
            String code=Wire.model(tag);
            if(retry) failed.remove(code);
            if(!ready(tag)&& !code.equals(active) && !failed.contains(code) && !erasing.contains(code))queue.request(code,useCellular);
        }
        next();
        changed();
    }
    private void next(){
        if(listener==null || active!=null || queue.isEmpty())return;
        if(manager==null){queue.failAll(failed);changed();return;}
        String code=queue.next(onWifi(),online());
        if(code==null){changed();return;}
        boolean cellular=queue.allowsCellular(code);
        queue.remove(code);
        if(ready(code) || erasing.contains(code)){next();return;}
        active=code;changed();
        try {
            DownloadConditions.Builder conditions=new DownloadConditions.Builder();
            if(!cellular)conditions.requireWifi();
            manager.download(remote(code),conditions.build()).addOnCompleteListener(task->{
                active=null;
                revision++;
                if(task.isSuccessful()){installed.add(code);failed.remove(code);}
                else failed.add(code);
                changed();next();
            });
        }catch(RuntimeException | LinkageError ex){active=null;failed.add(code);changed();next();}
    }
    void delete(String tag, Runnable success,Runnable error) {
        String code=Wire.model(tag);
        if(!installed.contains(code) || !erasing.add(code))return;
        releaseTranslator();
        changed();
        // A confirmed deletion survives a page change but cannot overtake active inference.
        boolean accepted=JOBS.submit(new Object(),done->{
            try{
                manager.deleteDownloadedModel(remote(code)).addOnCompleteListener(result->{
                    try{
                        revision++;
                        erasing.remove(code);
                        if(result.isSuccessful())installed.remove(code);
                        if(listener==null)return;
                        if(result.isSuccessful())success.run();else error.run();
                        changed();
                    }finally{done.run();}
                });
            }catch(RuntimeException | LinkageError unavailable){
                try{erasing.remove(code);if(listener!=null)error.run();changed();}
                finally{done.run();}
            }
        });
        if(!accepted){erasing.remove(code);error.run();changed();}
    }
    void translate(String source,String target,String original,Result result) {
        if(!canTranslate(source,target)){result.complete(null);return;}
        long submitted=android.os.SystemClock.elapsedRealtime();
        boolean accepted=JOBS.submit(this,done->{
            if(listener==null || !canTranslate(source,target) ||
                    android.os.SystemClock.elapsedRealtime()-submitted>=25000){
                try{if(listener!=null)result.complete(null);}
                finally{done.run();}
                return;
            }
            String src=Wire.model(source),dst=Wire.model(target);
            String pair=src+"-"+dst;
            try {
                Translator existing=translators.get(pair);
                if(existing==null){
                    String from=TranslateLanguage.fromLanguageTag(src),to=TranslateLanguage.fromLanguageTag(dst);
                    if(from==null || to==null)throw new IllegalArgumentException("Unsupported language");
                    existing=newTranslator(from,to);
                    translators.put(pair,existing);
                }
                Translator current=running=existing;
                current.translate(original).addOnCompleteListener(task->{
                    running=null;
                    try{
                        if(translators.get(pair)!=current){closeModel(current);return;}
                        if(listener==null)return;
                        String translated=task.isSuccessful()?task.getResult():null;
                        result.complete(Wire.blank(translated)?null:translated.trim());
                    }finally{done.run();}
                });
            }catch(RuntimeException | LinkageError ex){
                running=null;
                try{if(listener!=null)result.complete(null);}
                finally{done.run();}
            }
        });
        if(!accepted)result.complete(null);
    }
    private static void closeModel(Translator translator){
        try{translator.close();}catch(RuntimeException | LinkageError ignored){}
    }
    void releaseTranslator(){
        JOBS.abandon(this);
        for(Translator model:translators.values())if(model!=running)closeModel(model);
        translators.clear();
    }
    void close() {
        listener=null;
        queue.clear();
        releaseTranslator();
        if(registered){network.unregisterNetworkCallback(onNetwork);registered=false;}
        main.removeCallbacksAndMessages(null);
    }
}
