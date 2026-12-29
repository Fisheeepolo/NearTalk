package app.neartalk;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.net.URL;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.HttpsURLConnection;

/** Application-scoped pack preparation. This class never accepts chat text. */
final class ModelPack {
    enum State { ABSENT, CHECKING, PREPARING, READY, DISABLED, CANCELLED, FAILED, SPACE, OFFLINE, REMOVING }
    private static final EnumMap<ModelFiles.Type,ModelPack> PACKS=new EnumMap<>(ModelFiles.Type.class);
    static synchronized ModelPack get(Context context,ModelFiles.Type type) {
        ModelPack pack=PACKS.get(type);
        if(pack==null){
            pack=new ModelPack(context.getApplicationContext(),type);
            PACKS.put(type,pack);
        }
        return pack;
    }
    private final ModelFiles.Type type;
    private final Context app;
    private final SharedPreferences prefs;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Set<Runnable> observers=new HashSet<>();
    private final ModelFiles models;
    private final boolean bundled;
    private volatile boolean cancel;
    private volatile boolean allowMetered;
    private State state=State.ABSENT;
    private int percent;
    private int lastPercent;
    private ModelPack(Context app,ModelFiles.Type type) {
        this.app=app;this.type=type;
        prefs=app.getSharedPreferences(type.prefs,Context.MODE_PRIVATE);
        ModelFiles parsed=null;
        boolean embedded=false;
        try {
            File dir=new File(app.getNoBackupFilesDir(),type.directory);
            parsed=new ModelFiles(dir,app.getAssets().open(type.assets+"/manifest.txt"),type);
            String[] contents=app.getAssets().list(type.assets);
            embedded=contents!=null && Arrays.asList(contents).contains(type.marker);
        } catch(IOException ignored) {}
        models=parsed;
        bundled=embedded;
        if(models==null){state=State.FAILED;return;}
        if(models.complete()){
            state=State.CHECKING;
            worker.execute(()->{
                boolean ok=true;
                try {
                    for(ModelFiles.Entry e:models.entries)if(!models.valid(e)){ok=false;break;}
                } catch(IOException ex){ok=false;}
                State verified=ok?(prefs.getBoolean("enabled",true)?State.READY:State.DISABLED):State.FAILED;
                main.post(()->update(verified));
            });
        } else if(bundled && prefs.getBoolean("auto",true)) {
            prepare(false);
        }
    }
    void watch(Runnable observer){observers.add(observer);}
    void unwatch(Runnable observer){observers.remove(observer);}
    boolean bundled(){return bundled;}
    boolean ready(){return state==State.READY;}
    boolean hasFiles(){return models!=null && models.hasFiles();}
    State state(){return state;}
    int progress(){return percent;}
    File dir(){return models.folder();}
    boolean busy(){return state==State.PREPARING || state==State.CHECKING || state==State.REMOVING;}
    private void update(State next) {
        state=next;
        for(Runnable observer:new ArrayList<>(observers))observer.run();
    }
    void enable(boolean yes) {
        if(state!=State.DISABLED && state!=State.READY)return;
        prefs.edit().putBoolean("enabled",yes).apply();
        update(yes?State.READY:State.DISABLED);
    }
    void stop() {
        if(state==State.PREPARING) {
            cancel=true;
            prefs.edit().putBoolean("auto",false).apply();
        }
    }
    void erase() {
        if(models==null || busy())return;
        prefs.edit().putBoolean("auto",false).putBoolean("enabled",false).apply();
        update(State.REMOVING);
        worker.execute(()->{
            boolean ok=models.erase();
            main.post(()->update(ok?State.ABSENT:State.FAILED));
        });
    }
    void prepare(boolean cellular) {
        if(busy() || models==null || ready())return;
        cancel=false;allowMetered=cellular;
        prefs.edit().putBoolean("auto",bundled).apply();
        percent=0;lastPercent=0;
        update(State.PREPARING);
        worker.execute(()->{
            State result=install();
            main.post(()->{
                if(result==State.READY)prefs.edit().putBoolean("enabled",true).apply();
                update(result);
            });
        });
    }
    private boolean permitted() {
        if(bundled)return true;
        ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);
        if(cm==null)return false;
        NetworkCapabilities n=cm.getNetworkCapabilities(cm.getActiveNetwork());
        return n!=null && n.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && (allowMetered || n.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
    }
    private void progressed(long done) {
        int now=(int)Math.min(99,done*100/models.total);
        if(now<=lastPercent)return;
        lastPercent=now;
        main.post(()->{if(state==State.PREPARING){percent=now;update(state);}});
    }
    private void download(ModelFiles.Entry e,long offset) throws IOException {
        URL from=new URL(e.source());
        for(int hop=0;hop<6;hop++) {
            if(!"https".equalsIgnoreCase(from.getProtocol()))throw new IOException("HTTPS required");
            if(cancel || !permitted())throw new InterruptedIOException();
            HttpsURLConnection c=(HttpsURLConnection)from.openConnection();
            try {
                c.setConnectTimeout(18000);c.setReadTimeout(25000);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("Accept-Encoding","identity");
                int status=c.getResponseCode();
                if(status>=300 && status<400 && c.getHeaderField("Location")!=null) {
                    from=new URL(from,c.getHeaderField("Location"));continue;
                }
                if(status!=200)throw new IOException("HTTP "+status);
                try(InputStream in=c.getInputStream()){
                    long[] checkpoint={0};
                    models.install(e,in,n->{
                        progressed(offset+n);
                        if(n-checkpoint[0]>=262144) {
                            checkpoint[0]=n;
                            if(!permitted())throw new NetworkChanged();
                        }
                    },()->cancel);
                }
                return;
            } finally {c.disconnect();}
        }
        throw new IOException("Too many redirects");
    }
    private static final class NetworkChanged extends RuntimeException {}
    private State install() {
        try {
            if(app.getNoBackupFilesDir().getUsableSpace()<models.missing()+32L*1024*1024)return State.SPACE;
            long received=0;
            for(ModelFiles.Entry entry:models.entries) {
                if(cancel)return State.CANCELLED;
                long offset=received;
                if(!models.valid(entry)){
                    if(bundled || entry.source().equals("-")) {
                        try(InputStream in=app.getAssets().open(type.assets+"/"+entry.name())){
                            models.install(entry,in,n->progressed(offset+n),()->cancel);
                        }
                    } else {
                        if(!permitted())return State.OFFLINE;
                        download(entry,offset);
                    }
                }
                received+=entry.bytes();
                progressed(received);
            }
            return cancel?State.CANCELLED:State.READY;
        } catch(NetworkChanged e){return State.OFFLINE;}
        catch(IOException | RuntimeException e){return cancel?State.CANCELLED:State.FAILED;}
    }
}
