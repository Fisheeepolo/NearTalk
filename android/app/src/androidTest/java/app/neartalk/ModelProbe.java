package app.neartalk;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.translate.*;
import java.util.concurrent.TimeUnit;

/** Optional emulator check. Downloads only when launched with -e download yes. */
public final class ModelProbe extends Instrumentation {
    private boolean download;
    private String code;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        download="yes".equals(args.getString("download"));
        code=args.getString("language","zh");
        start();
    }
    @Override public void onStart() {
        Bundle output=new Bundle();
        try {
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
}
