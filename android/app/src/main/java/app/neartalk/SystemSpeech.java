package app.neartalk;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import androidx.annotation.RequiresApi;
import java.util.List;
import java.util.Locale;

/** Deliberately no generic or network-capable recognition fallback. Main-thread calls only. */
@RequiresApi(31)
final class SystemSpeech implements RecognitionListener {
    interface Events {
        void ready();
        void ended();
        void result(String text,String error);
    }
    private final Context app;
    private final SpeechRecognizer speech;
    private final Events events;
    private boolean closed,started,ended;

    static boolean available(Context context){
        try{return SpeechRecognizer.isOnDeviceRecognitionAvailable(context);}
        catch(RuntimeException | LinkageError unsupported){return false;}
    }
    SystemSpeech(Context context,Events events){
        app=context.getApplicationContext();
        this.events=events;
        speech=SpeechRecognizer.createOnDeviceSpeechRecognizer(app);
    }

    void start(Locale locale){
        Intent request=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,locale.toLanguageTag())
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,false);
        speech.setRecognitionListener(this);
        if(Build.VERSION.SDK_INT>=33)check(locale,request);
        else listen(request);
    }

    @RequiresApi(33)
    private void check(Locale locale,Intent request){
        speech.checkRecognitionSupport(request,app.getMainExecutor(),new RecognitionSupportCallback(){
            @Override public void onSupportResult(RecognitionSupport support){
                if(closed)return;
                List<String> installed=support.getInstalledOnDeviceLanguages();
                if(installed.isEmpty()){listen(request);return;}
                Locale selected=SpeechLocale.installed(locale,installed);
                if(selected==null){events.result(null,"language");return;}
                listen(request.putExtra(RecognizerIntent.EXTRA_LANGUAGE,selected.toLanguageTag()));
            }
            @Override public void onError(int error){
                // Some offline services cannot report a language list. The recognizer itself
                // is explicitly on-device. It can still reject the requested locale.
                if(closed)return;
                if(error==SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT)listen(request);
                else SystemSpeech.this.onError(error);
            }
        });
    }

    private void listen(Intent request){
        if(closed || started)return;
        started=true;
        try{speech.startListening(request);}
        catch(SecurityException denied){events.result(null,"permission");}
        catch(RuntimeException | LinkageError problem){events.result(null,"system");}
    }
    void finish(){
        if(closed || ended)return;
        if(!started){events.result(null,"short");return;}
        ended=true;
        try{speech.stopListening();}
        catch(SecurityException denied){events.result(null,"permission");}
        catch(RuntimeException e){events.result(null,"system");}
    }
    void close(){
        if(closed)return;
        closed=true;
        try{if(started)speech.cancel();}catch(RuntimeException ignored){}
        try{speech.destroy();}catch(RuntimeException ignored){}
    }
    @Override public void onReadyForSpeech(Bundle params){if(!closed)events.ready();}
    @Override public void onBeginningOfSpeech(){if(!closed)events.ready();}
    @Override public void onEndOfSpeech(){if(!closed){ended=true;events.ended();}}
    @Override public void onError(int code){
        if(closed)return;
        events.result(null,switch(code){
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "permission";
            case SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "empty";
            case SpeechRecognizer.ERROR_AUDIO -> "mic";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY,SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "busy";
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "language";
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "timeout";
            case SpeechRecognizer.ERROR_NETWORK,SpeechRecognizer.ERROR_SERVER,
                    SpeechRecognizer.ERROR_SERVER_DISCONNECTED,SpeechRecognizer.ERROR_CLIENT,
                    SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT,
                    SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS -> "system";
            default -> "system";
        });
    }
    @Override public void onResults(Bundle bundle){
        if(closed)return;
        List<String> words=bundle==null?null:bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        String value=words==null||words.isEmpty()?null:words.get(0);
        events.result(value,Wire.blank(value)?"empty":null);
    }
    @Override public void onPartialResults(Bundle bundle){}
    @Override public void onBufferReceived(byte[] buffer){}
    @Override public void onRmsChanged(float rms){}
    @Override public void onEvent(int type,Bundle params){}
}
