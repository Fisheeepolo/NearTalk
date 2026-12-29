package app.neartalk;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.translate.*;
import android.os.Build;
import android.os.SystemClock;
import android.speech.SpeechRecognizer;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Optional emulator check. Downloads only when launched with -e download yes. */
public final class ModelProbe extends Instrumentation {
    private boolean download, opus, speech, batch;
    private String code,travel;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        download="yes".equals(args.getString("download"));
        code=args.getString("language","zh");
        travel=args.getString("travel","");
        opus="yes".equals(args.getString("opus"));
        batch="yes".equals(args.getString("batch"));
        speech="yes".equals(args.getString("speech"));
        start();
    }
    @Override public void onStart() {
        Bundle output=new Bundle();
        try {
            if(!travel.isEmpty()){
                new TravelProbe(this).run(travel,code,download,output);
                finish(Activity.RESULT_OK,output);
                return;
            }
            if(speech){
                output.putBoolean("recognizer",SpeechRecognizer.isRecognitionAvailable(getTargetContext()));
                output.putBoolean("onDevice", Build.VERSION.SDK_INT>=31 &&
                        SpeechRecognizer.isOnDeviceRecognitionAvailable(getTargetContext()));
                finish(Activity.RESULT_OK,output);
                return;
            }
            if(opus){
                testOpus(output);
                finish(Activity.RESULT_OK,output);
                return;
            }
            RemoteModelManager manager=RemoteModelManager.getInstance();
            TranslateRemoteModel target=new TranslateRemoteModel.Builder(code).build();
            output.putString("supported",TranslateLanguage.getAllLanguages().toString());
            output.putBoolean("presentBefore", Tasks.await(manager.isModelDownloaded(target),10,TimeUnit.SECONDS));
            if(download) {
                sendStatus(1,output);
                Tasks.await(manager.download(target,new DownloadConditions.Builder().build()),180,TimeUnit.SECONDS);
            }
            output.putBoolean("presentAfter",Tasks.await(manager.isModelDownloaded(target),10,TimeUnit.SECONDS));
            for(String src:new String[]{"en",code}) {
                String dst=src.equals("en")?code:"en";
                Translator t=Translation.getClient(new TranslatorOptions.Builder()
                        .setSourceLanguage(src).setTargetLanguage(dst).build());
                try {
                    String sample=src.equals("en")?"Where is the train station?":"请问，火车站在哪里？";
                    String answer=Tasks.await(t.translate(sample),30,TimeUnit.SECONDS);
                    output.putString(src+"-"+dst,answer);
                }finally{t.close();}
            }
            finish(Activity.RESULT_OK,output);
        } catch(Exception error) {
            output.putString("error",error.getClass().getSimpleName());
            if(error.getCause()!=null) output.putString("reason",error.getCause().toString());
            finish(Activity.RESULT_CANCELED,output);
        }
    }
    // Only in the test APK. No network, live chats, or microphone.
    private void testOpus(Bundle result) throws Exception {
        AtomicReference<OpusPack> ref=new AtomicReference<>();
        runOnMainSync(()->ref.set(OpusPack.get(getTargetContext())));
        OpusPack pack=ref.get();
        long deadline=SystemClock.elapsedRealtime()+90000;
        AtomicReference<OpusPack.State> current=new AtomicReference<>();
        do {
            runOnMainSync(()->current.set(pack.state()));
            if(current.get()==OpusPack.State.READY)break;
            if(current.get()!=OpusPack.State.CHECKING && current.get()!=OpusPack.State.PREPARING)break;
            SystemClock.sleep(100);
        }while(SystemClock.elapsedRealtime()<deadline);
        result.putString("pack",current.get().name());
        if(current.get()!=OpusPack.State.READY)throw new IOException("Pack not ready");
        result.putBoolean("bundled",pack.bundled());
        int count=0;
        File dir=getTargetContext().getFilesDir();
        for(String lang:new String[]{"en","zh"}) {
            try(MobileOpus translator=new MobileOpus(pack.dir(),lang,4)){
                String src=lang.equals("en")?"Where is the train station?":"请问，火车站在哪里？";
                if(translator.translate(src,()->true)!=null)throw new AssertionError("Abort");
                String dst=translator.translate(src,()->false);
                if(dst==null || dst.trim().isEmpty() || dst.equals(src))throw new AssertionError("Translation missing");
                result.putString(lang,dst);
                if(!batch)continue;
                // Optional test fixture in private storage: id, source language, one short line of text.
                try(BufferedReader lines=new BufferedReader(new InputStreamReader(
                            new FileInputStream(new File(dir,"opus-test.tsv")),StandardCharsets.UTF_8));
                        PrintWriter out=new PrintWriter(new OutputStreamWriter(new FileOutputStream(
                            new File(dir,"opus-"+lang+".tsv")),StandardCharsets.UTF_8),true)) {
                    String row;
                    while((row=lines.readLine())!=null) {
                        String[] v=row.split("\t",3);
                        if(v.length!=3 || !v[1].equals(lang))continue;
                        long start=SystemClock.elapsedRealtime();
                        String t=translator.translate(v[2],()->SystemClock.elapsedRealtime()-start>=19000);
                        out.println(v[0]+"\t"+(SystemClock.elapsedRealtime()-start)+"\t"+
                                (t==null?"":t.replaceAll("[\\t\\r\\n]"," ")));
                        count++;
                    }
                    if(out.checkError())throw new IOException("Fixture write");
                }
            }
        }
        result.putInt("samples",count);
    }
}
