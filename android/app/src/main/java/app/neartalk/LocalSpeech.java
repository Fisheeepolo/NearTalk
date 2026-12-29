package app.neartalk;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Serialized audio capture and recognition. All model lifetime operations stay on the worker. */
final class LocalSpeech {
    interface Callback {
        void ready();
        void limit();
        void complete(String text,String error);
    }
    private final Context app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"NearTalk-voice"));
    private final Runnable idle=this::trim;
    private SpeechGate gate;
    private SenseVoice recognizer;
    private VoiceRecorder active;
    private boolean closed;
    private volatile boolean working;

    LocalSpeech(Context context){app=context.getApplicationContext();}

    void start(File dir,String language,Callback callback){
        // A canceled native inference may be finishing. Never queue a new recording
        // behind it, or the microphone could open well after the user's press.
        if(closed || working){callback.complete(null,"busy");return;}
        cancel();
        working=true;
        main.removeCallbacks(idle);
        VoiceRecorder request=new VoiceRecorder();
        active=request;
        worker.execute(()->{
            short[] audio=null;
            String error="mic",text=null;
            try{
                audio=request.read(app,
                    ()->main.post(()->{if(active==request)callback.ready();}),
                    ()->main.post(()->{if(active==request)callback.limit();}));
                if(request.cancelled())return;
                error="engine";
                if(audio.length<VoiceFlow.RATE/6)error="empty";
                else{
                    if(gate==null)gate=new SpeechGate(new File(dir,"silero_vad.onnx"));
                    if(!gate.hasSpeech(audio))error="empty";
                    else if(!request.cancelled()){
                        if(recognizer==null){
                            ActivityManager am=app.getSystemService(ActivityManager.class);
                            ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
                            if(am!=null)am.getMemoryInfo(info);
                            if(info.lowMemory || (info.availMem>0 && info.availMem<info.threshold+280L*1024*1024)){
                                error="memory";
                            }else{
                                int threads=Math.max(1,Math.min(4,Runtime.getRuntime().availableProcessors()));
                                SenseVoice.Workspace output=android.os.Build.VERSION.SDK_INT>=27?
                                        new SpeechMemory():new SenseVoice.Workspace();
                                recognizer=new SenseVoice(dir,threads,output);
                            }
                        }
                        if(!request.cancelled() && recognizer!=null){
                            text=recognizer.recognize(audio,language);
                            error=Wire.blank(text)?"empty":null;
                        }
                    }
                }
            }catch(SecurityException denied){error="permission";}
            catch(OutOfMemoryError memory){release();error="memory";}
            catch(Exception | LinkageError failure){release();}
            finally{
                if(audio!=null)Arrays.fill(audio,(short)0);
                working=false;
            }
            String result=text,reason=error;
            main.post(()->{
                if(active!=request || closed)return;
                active=null;
                main.postDelayed(idle,45000);
                callback.complete(result,reason);
            });
        });
    }
    void finish(){if(active!=null)active.finish();}
    void cancel(){
        if(active!=null){
            active.cancel();active=null;
            main.removeCallbacks(idle);
            if(!closed)main.postDelayed(idle,45000);
        }
    }
    void trim(){
        main.removeCallbacks(idle);
        if(!closed)worker.execute(this::release);
    }
    private void release(){
        if(recognizer!=null){
            try{recognizer.close();}catch(Exception | LinkageError ignored){}
            recognizer=null;
        }
        if(gate!=null){
            try{gate.close();}catch(Exception | LinkageError ignored){}
            gate=null;
        }
    }
    void close(){
        if(closed)return;
        closed=true;cancel();main.removeCallbacksAndMessages(null);
        worker.execute(this::release);
        worker.shutdown();
    }
}
