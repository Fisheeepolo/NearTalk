package app.neartalk;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** One press at a time. Callbacks from canceled engines are ignored even after a new recording starts. */
final class VoiceCapture {
    interface Events {
        void ready();
        void decoding();
        void review(String text);
        void failed(String error);
    }
    private final Context app;
    private final ModelPack pack;
    private final LocalSpeech local;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Set<String> unsupported=new HashSet<>();
    private String retryLocally;
    private Press press;
    private boolean closed;

    VoiceCapture(Context context,ModelPack pack){
        app=context.getApplicationContext();this.pack=pack;local=new LocalSpeech(context);
    }
    static boolean hasSystem(Context context){
        return Build.VERSION.SDK_INT>=31 && SystemSpeech.available(context);
    }
    boolean active(){return press!=null;}
    void begin(String tag,boolean cantonese,boolean preferLocal,Events events){
        if(closed || active())return;
        Press next=new Press(tag,cantonese,events);
        press=next;
        String requested=next.locale.toLanguageTag();
        boolean retry=requested.equals(retryLocally) && pack.ready();
        if(retry)retryLocally=null;
        boolean system=!retry && !unsupported.contains(requested) && hasSystem(app);
        switch(VoiceFlow.choose(tag,cantonese,preferLocal,pack.ready(),system)){
            case SYSTEM -> next.system();
            case LOCAL -> next.local();
            case UNSUPPORTED -> next.fail("language");
            case NO_PACK -> next.fail("pack");
        }
    }
    void finish(){if(press!=null)press.lift();}
    void cancel(){
        Press last=press;
        if(last==null)return;
        press=null;timer.removeCallbacksAndMessages(null);
        last.turn.discard();last.disposeSystem();local.cancel();
    }
    void trim(){local.trim();}
    void close(){closed=true;cancel();local.close();}
    void recheck(){unsupported.clear();retryLocally=null;}

    private final class Press {
        final String localTag;
        final Locale locale;
        final Events events;
        final VoiceFlow.Turn turn=new VoiceFlow.Turn();
        SystemSpeech speech;
        boolean isSystem,started,decoding;
        final Runnable startTimeout=()->systemError("timeout");
        Press(String tag,boolean cantonese,Events events){
            localTag=VoiceFlow.localTag(tag,cantonese);
            locale="yue".equals(localTag)?Locale.forLanguageTag("yue-Hant-HK"):SpeechLocale.forTag(tag);
            this.events=events;
        }
        boolean current(){return !closed && press==this;}
        void local(){
            isSystem=false;
            timer.removeCallbacksAndMessages(null);
            timer.postDelayed(()->fail("mic"),5000);
            local.start(pack.dir(),localTag,new LocalSpeech.Callback(){
                public void ready(){started();}
                public void limit(){lift();}
                public void complete(String text,String reason){
                    if(!current())return;
                    if(reason!=null)fail(reason);else result(text);
                }
            });
        }
        void system(){
            if(Build.VERSION.SDK_INT<31){systemError("system");return;}
            isSystem=true;
            timer.postDelayed(startTimeout,4500);
            try{
                speech=new SystemSpeech(app,new SystemSpeech.Events(){
                    public void ready(){if(isSystem)started();}
                    public void ended(){if(isSystem && current())decoding();}
                    public void result(String value,String reason){
                        if(!isSystem || !current())return;
                        if(reason!=null)systemError(reason);else Press.this.result(value);
                    }
                });
                speech.start(locale);
            }catch(SecurityException denied){fail("permission");}
            catch(RuntimeException | LinkageError error){systemError("system");}
        }
        void systemError(String error){
            if(!current() || turn.finished())return;
            boolean missing="language".equals(error);
            if(missing)unsupported.add(locale.toLanguageTag());
            if(localTag!=null && (missing || "system".equals(error) || "timeout".equals(error))){
                if(pack.ready()){
                    disposeSystem();
                    // Do not start another recording after release or after capturing any speech.
                    if(!started && !turn.lifted() && !decoding){local();return;}
                    retryLocally=locale.toLanguageTag();
                    fail("retry");return;
                }
                if(missing){fail("pack");return;}
            }
            fail(error);
        }
        void started(){
            if(!current() || started || turn.lifted() || decoding)return;
            started=true;
            timer.removeCallbacksAndMessages(null);
            timer.postDelayed(this::lift,VoiceFlow.SECONDS*1000L);
            events.ready();
        }
        void lift(){
            if(!current() || !turn.lift())return;
            if(turn.finished()){deliver();return;}
            if(!started && !decoding){fail("short");return;}
            decoding();
            if(isSystem){
                if(Build.VERSION.SDK_INT>=31 && speech!=null)speech.finish();
            }else local.finish();
        }
        void decoding(){
            if(!current() || decoding)return;
            decoding=true;
            // Some on-device services return a final result without a ready callback.
            // Cancel only their startup deadline, keeping a bound on time until release.
            timer.removeCallbacks(startTimeout);
            if(turn.lifted())timer.removeCallbacksAndMessages(null);
            else if(!started)timer.postDelayed(this::lift,VoiceFlow.SECONDS*1000L);
            timer.postDelayed(()->fail("timeout"),25000);
            events.decoding();
        }
        void result(String text){
            if(!current() || turn.finished())return;
            if(Wire.blank(text)){fail("empty");return;}
            turn.result(text.trim());
            decoding();
            if(turn.lifted())deliver();
        }
        void deliver(){
            String draft=turn.take();
            if(draft==null)return;
            cancel();
            events.review(draft);
        }
        void fail(String reason){
            if(!current())return;
            cancel();
            events.failed(reason);
        }
        void disposeSystem(){
            isSystem=false;
            if(Build.VERSION.SDK_INT>=31 && speech!=null){speech.close();speech=null;}
        }
    }
}
