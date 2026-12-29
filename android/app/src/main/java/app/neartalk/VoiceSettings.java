package app.neartalk;

import android.app.AlertDialog;
import android.content.*;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.function.Supplier;
import static android.view.ViewGroup.LayoutParams.*;

/** The speech pack and translation packs are independent. Nothing downloads on a mic press. */
final class VoiceSettings {
    private final Context context;
    private final boolean zh;
    private final SharedPreferences prefs;
    private final ModelPack pack;
    private final VoiceCapture capture;
    private final VoiceReader reader;
    private final Runnable observer=this::update;
    private AlertDialog panel,child;
    private TextView card,summary;
    private Button manage,remove;
    private ProgressBar progress;
    private static final int GREEN=0xff076257,INK=0xff102e2a,SUB=0xff516862;

    VoiceSettings(Context context,boolean chinese,ModelPack pack,VoiceCapture capture,VoiceReader reader){
        this.context=context;zh=chinese;this.pack=pack;this.capture=capture;this.reader=reader;
        prefs=context.getSharedPreferences("speech-settings",Context.MODE_PRIVATE);
        pack.watch(observer);
    }
    private String t(String cn,String en){return zh?cn:en;}
    private int dp(float v){return Math.round(context.getResources().getDisplayMetrics().density*v);}
    boolean auto(){return prefs.getBoolean("auto",false);}
    boolean preferPack(){return prefs.getBoolean("local",true);}
    boolean cantonese(){return prefs.getBoolean("cantonese",false);}
    String playbackTag(String tag){return cantonese() && tag.startsWith("zh-")?"yue":tag;}
    String name(){return t("语音与朗读","Voice & playback");}

    private TextView label(String text,int size,int color,boolean bold){
        TextView row=new TextView(context);
        row.setText(text);row.setTextSize(size);row.setTextColor(color);
        if(bold)row.setTypeface(Typeface.DEFAULT_BOLD);
        row.setPadding(0,dp(5),0,dp(5));
        return row;
    }
    View card(Supplier<String> language){
        card=label("",14,GREEN,true);
        card.setMinHeight(dp(50));card.setGravity(Gravity.CENTER_VERTICAL);
        card.setOnClickListener(v->show(new String[]{language.get()}));
        update();
        return card;
    }
    private String status(){
        return switch(pack.state()){
            case READY->t("语音包已就绪","Speech pack ready");
            case CHECKING->t("校验语音包…","Checking speech pack…");
            case PREPARING->(pack.bundled()?t("准备语音包 ","Preparing speech "):t("下载语音包 ","Downloading speech "))+pack.progress()+"%";
            case DISABLED->t("语音包已停用","Speech pack off");
            case SPACE->t("空间不足，至少留出 265 MiB","Free up at least 265 MiB");
            case FAILED->t("语音包准备失败，请重试","Could not prepare speech pack. Retry.");
            case REMOVING->t("正在移除…","Removing…");
            case CANCELLED->t("已取消准备","Canceled");
            case OFFLINE->t("请联网后重试","Connect to download");
            case ABSENT->pack.bundled()?t("可离线恢复","Restore offline"):t("可选语音包 · 242 MB","Optional pack · 242 MB");
        };
    }
    private void update(){
        if(card!=null){
            String title=name()+"   ·   "+status()+"  ›";
            card.setText(title);
        }
        if(summary==null)return;
        summary.setText(status());
        progress.setVisibility(pack.state()==ModelPack.State.PREPARING?View.VISIBLE:View.GONE);
        progress.setProgress(pack.progress());
        manage.setEnabled(!pack.busy() || pack.state()==ModelPack.State.PREPARING);
        manage.setText(switch(pack.state()){
            case PREPARING->t("取消准备","Cancel");
            case READY->t("停用语音包","Turn off pack");
            case DISABLED->t("启用语音包","Turn on pack");
            case CHECKING,REMOVING->t("请稍候","Please wait");
            default->pack.bundled()?t("从安装包恢复","Restore from APK"):t("下载语音包","Download pack");
        });
        remove.setVisibility(!pack.busy() && pack.hasFiles()?View.VISIBLE:View.GONE);
    }
    private void toggle(LinearLayout group,String text,String key,boolean checked,Consumer<Boolean> changed){
        CheckBox check=new CheckBox(context);
        check.setText(text);check.setTextSize(15);check.setTextColor(INK);
        check.setMinHeight(dp(46));check.setChecked(checked);
        check.setOnCheckedChangeListener((v,on)->{
            prefs.edit().putBoolean(key,on).apply();
            changed.accept(on);
        });
        group.addView(check,MATCH_PARENT,WRAP_CONTENT);
    }
    private Button button(String caption,Runnable click){
        Button button=new Button(context, null,android.R.attr.borderlessButtonStyle);
        button.setAllCaps(false);button.setText(caption);button.setTextColor(GREEN);
        button.setTextSize(14);button.setMinHeight(dp(48));
        button.setOnClickListener(v->click.run());
        return button;
    }
    private void split(LinearLayout row,View v){row.addView(v,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1f));}

    boolean visible(){return panel!=null;}
    void show(String[] languages){
        if(visible())return;
        capture.cancel();reader.stop();
        ScrollView scroll=new ScrollView(context);
        LinearLayout group=new LinearLayout(context);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setPadding(dp(21),dp(10),dp(21),dp(5));
        scroll.addView(group,MATCH_PARENT,WRAP_CONTENT);
        group.addView(label(t("按住说话，松开校对，上滑取消。每次最多 15 秒。确认后只处理文字，原声不发送、不保存。",
                "Hold to speak for up to 15 seconds. Slide up to cancel. Review first. Audio is not saved or sent."),14,SUB,false));
        group.addView(label(t("离线听写","Offline dictation"),16,INK,true));
        group.addView(label(VoiceCapture.hasSystem(context)?
                t("系统也提供离线听写，可用语言取决于设备。","Device dictation is also available. Installed languages vary."):
                t("未检测到系统离线识别，可使用语音包。","No on-device recognizer detected. Use the speech pack."),13,SUB,false));
        summary=label("",14,GREEN,true);group.addView(summary);
        progress=new ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal);
        group.addView(progress,MATCH_PARENT,dp(6));
        group.addView(label(t("SenseVoiceSmall 支持普通话、粤语、英语、日语和韩语。与翻译包分开，占用约 231 MiB。",
                "SenseVoiceSmall supports Mandarin, Cantonese, English, Japanese and Korean. Separate from translation, about 231 MiB."),13,SUB,false));
        LinearLayout packActions=new LinearLayout(context);
        manage=button("",this::manage);
        remove=button(t("移除文件","Remove files"),this::remove);
        split(packActions,manage);split(packActions,remove);group.addView(packActions);
        toggle(group,t("可用时优先用语音包","Prefer speech pack when ready"),"local",preferPack(),v->capture.recheck());
        toggle(group,t("中文用粤语听写和朗读","Use Cantonese for Chinese speech"),"cantonese",cantonese(),v->{capture.recheck();reader.stop();});
        group.addView(label(t("译文朗读","Translation playback"),16,INK,true));
        toggle(group,t("自动朗读译文","Read translations aloud"),"auto",auto(),on->{if(!on)reader.stop();});
        group.addView(label(t("文字交给系统已安装的离线声音朗读。双机只自动读收到的译文。核对提醒出现时请手动点播。",
                "Uses installed offline system voices. In a chat only incoming translations play automatically. Tap to play flagged translations."),13,SUB,false));
        LinearLayout samples=new LinearLayout(context);
        for(String lang:languages){
            String caption=t("试听 ","Play ")+Wire.display(lang);
            split(samples,button(caption,()->reader.speak(playbackTag(lang),Wire.example(lang),false)));
        }
        group.addView(samples);
        group.addView(button(t("系统朗读设置","System voice settings"),this::openVoices),MATCH_PARENT,WRAP_CONTENT);
        group.addView(button(t("语音模型来源与许可","Model credits & licenses"),this::credits),MATCH_PARENT,WRAP_CONTENT);
        update();
        panel=new AlertDialog.Builder(context).setTitle(name()).setView(scroll)
                .setPositiveButton(t("完成","Done"),null).create();
        panel.setOnDismissListener(d->{
            reader.stop();
            panel=null;summary=null;progress=null;remove=null;manage=null;
        });
        panel.show();
    }
    private void openVoices(){
        reader.stop();
        try{context.startActivity(new Intent("com.android.settings.TTS_SETTINGS"));}
        catch(ActivityNotFoundException | SecurityException unsupported){
            try{context.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));}
            catch(ActivityNotFoundException | SecurityException ignored){
                Toast.makeText(context,t("请在系统设置中查找「文字转语音」。","Search settings for Text-to-speech."),Toast.LENGTH_LONG).show();
            }
        }
    }
    private void manage(){
        capture.cancel();capture.trim();capture.recheck();
        if(pack.busy()){pack.stop();return;}
        if(pack.ready() || pack.state()==ModelPack.State.DISABLED){pack.enable(!pack.ready());return;}
        if(pack.bundled()){pack.prepare(false);return;}
        ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
        boolean metered=cm==null || cm.isActiveNetworkMetered();
        child=new AlertDialog.Builder(context).setTitle(t("下载离线语音包？","Download offline speech?"))
                .setMessage(t("从 Hugging Face 和 GitHub 下载约 242 MB。只下载模型和词表。下载后即可断网听写。",
                        "Download about 242 MB from Hugging Face and GitHub for offline dictation. Only model files and vocabulary are downloaded."))
                .setPositiveButton(metered?t("允许本次流量下载","Allow mobile data"):t("下载","Download"),(d,w)->pack.prepare(metered))
                .setNegativeButton(t("取消","Cancel"),null).show();
    }
    private void remove(){
        child=new AlertDialog.Builder(context).setTitle(t("移除离线语音包？","Remove speech pack?"))
                .setMessage(t("不会移除翻译包或系统声音。","Translation packs and system voices will stay."))
                .setPositiveButton(t("移除","Remove"),(d,w)->{capture.cancel();capture.trim();pack.erase();})
                .setNegativeButton(t("取消","Cancel"),null).show();
    }
    private void credits(){
        StringBuilder text=new StringBuilder();
        for(String file:new String[]{"NOTICE.txt","SenseVoiceSmall-MODEL_LICENSE.md","silero-LICENSE.txt","sherpa-LICENSE.txt"}){
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(context.getAssets().open("voice-licenses/"+file),StandardCharsets.UTF_8))){
                text.append(file).append("\n\n");
                String line;
                while((line=reader.readLine())!=null)text.append(line).append('\n');
                text.append('\n');
            }catch(IOException unavailable){text.append(file).append('\n');}
        }
        TextView body=label(text.toString(),13,INK,false);body.setTextIsSelectable(true);
        body.setAutoLinkMask(android.text.util.Linkify.WEB_URLS);body.setText(text);
        body.setPadding(dp(21),dp(10),dp(21),dp(10));
        ScrollView area=new ScrollView(context);area.addView(body);
        child=new AlertDialog.Builder(context).setTitle(t("语音模型来源与许可","Speech credits"))
                .setView(area).setPositiveButton(t("关闭","Close"),null).show();
    }
    void detach(){
        if(child!=null){child.dismiss();child=null;}
        if(panel!=null)panel.dismiss();
        card=null;
    }
    void close(){pack.unwatch(observer);detach();}
}
