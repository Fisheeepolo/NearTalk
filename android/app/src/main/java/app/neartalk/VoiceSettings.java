package app.neartalk;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import static android.view.ViewGroup.LayoutParams.*;
import static app.neartalk.VoicePanel.*;

/** The speech pack and translation packs are independent. Nothing downloads on a mic press. */
final class VoiceSettings {
    private final Context context;
    private final boolean zh;
    private final SharedPreferences prefs;
    private final ModelPack pack;
    private final VoiceCapture capture;
    private final Runnable observer=this::update;
    private AlertDialog panel,child;
    private TextView card,summary;
    private Button manage,remove;
    private ProgressBar progress;
    private LinearLayout group;

    VoiceSettings(Context context,boolean chinese,ModelPack pack,VoiceCapture capture){
        this.context=context;zh=chinese;this.pack=pack;this.capture=capture;
        prefs=context.getSharedPreferences("speech-settings",Context.MODE_PRIVATE);
        pack.watch(observer);
    }
    private String t(String cn,String en){return zh?cn:en;}
    private int dp(float v){return Math.round(context.getResources().getDisplayMetrics().density*v);}
    boolean preferPack(){return prefs.getBoolean("local",true);}
    boolean cantonese(){return prefs.getBoolean("cantonese",false);}
    String name(){return t("语音设置","Voice settings");}

    private TextView label(String text,int size,int color,boolean bold){
        TextView row=new TextView(context);
        row.setText(text);row.setTextSize(size);row.setTextColor(color);
        if(bold)row.setTypeface(Typeface.DEFAULT_BOLD);
        row.setPadding(0,dp(5),0,dp(5));
        return row;
    }
    private int col(int res){return context.getColor(res);}
    View card(){
        LinearLayout row=new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);row.setBaselineAligned(false);
        row.setMinimumHeight(dp(56));row.setPadding(dp(14),dp(7),dp(12),dp(7));
        Surfaces.apply(row,Surfaces.Kind.SECONDARY,col(R.color.nt_surface),18,col(R.color.nt_line));
        row.setClipChildren(false);row.setClipToPadding(false);
        row.addView(new Artwork(context,Artwork.WAVE,col(R.color.nt_brand)),dp(21),dp(21));
        TextView title=label(t("语音输入","Voice input"),15,col(R.color.nt_ink),true);
        title.setPadding(dp(10),0,dp(4),0);
        row.addView(title,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        card=label("",13,col(R.color.nt_brand),false);card.setGravity(Gravity.END);
        card.setPadding(0,0,dp(6),0);
        row.addView(card,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        row.addView(new Artwork(context,Artwork.NEXT,col(R.color.nt_soft)),dp(17),dp(17));
        row.setFocusable(true);row.setOnClickListener(v->{Motion.haptic(v,Motion.TAP);show();});
        update();
        return row;
    }
    private String status(){
        return switch(pack.state()){
            case READY->t("已启用","Ready");
            case CHECKING->t("校验中…","Checking…");
            case PREPARING->(pack.bundled()?t("准备中 ","Preparing "):t("下载中 ","Downloading "))+pack.progress()+"%";
            case DISABLED->t("已停用","Off");
            case SPACE->t("请留出 265 MiB","Free up 265 MiB");
            case FAILED->t("准备失败","Setup failed");
            case REMOVING->t("移除中…","Removing…");
            case CANCELLED->t("已取消","Canceled");
            case OFFLINE->t("请联网重试","Connect to retry");
            case ABSENT->pack.bundled()?t("可恢复","Not installed"):t("可选 · 242 MB","Optional · 242 MB");
        };
    }
    private void update(){
        int color=switch(pack.state()){
            case FAILED,OFFLINE,SPACE->col(R.color.nt_rust);
            case READY,PREPARING,CHECKING->col(R.color.nt_brand);
            default->col(R.color.nt_soft);
        };
        String status=status();
        boolean preparing=pack.state()==ModelPack.State.PREPARING;
        if(card!=null){
            card.setTextColor(color);
            // Download percentage changes every tick; only state changes cross-fade.
            if(preparing)card.setText(status);else Motion.crossfadeText(card,status);
        }
        if(summary==null)return;
        summary.setTextColor(color);
        if(preparing)summary.setText(status);else Motion.crossfadeText(summary,status);
        int progressVisibility=preparing?View.VISIBLE:View.GONE;
        if(progress.getVisibility()!=progressVisibility){
            Motion.beginLayout(group);
            progress.setVisibility(progressVisibility);
        }
        Motion.progress(progress,pack.progress());
        Surfaces.setEnabled(manage,!pack.busy() || preparing);
        manage.setText(switch(pack.state()){
            case PREPARING->t("取消","Cancel");
            case READY->t("停用","Turn off");
            case DISABLED->t("启用","Turn on");
            case CHECKING,REMOVING->t("请稍候","Please wait");
            default->pack.bundled()?t("离线恢复","Restore offline"):t("下载语音包","Download pack");
        });
        boolean primary=!pack.busy() && !pack.ready();
        // Text and surface are applied every tick and again after Surfaces.setEnabled, which
        // resets alpha; neither depends on the button's enabled state.
        manage.setTextColor(primary?col(R.color.nt_primary_on):col(R.color.nt_brand));
        Surfaces.apply(manage,primary?Surfaces.Kind.PRIMARY:Surfaces.Kind.SECONDARY,
                primary?col(R.color.nt_primary):col(R.color.nt_rail),15,
                primary?0:col(R.color.nt_line));
        manage.setActivated(primary);
        boolean enabled=!pack.busy() || preparing;
        if(manage.isEnabled()!=enabled)Surfaces.setEnabled(manage,enabled);
        else manage.setAlpha(enabled?1f:Surfaces.DISABLED_ALPHA);
        int removeVisibility=!pack.busy() && pack.hasFiles()?View.VISIBLE:View.GONE;
        if(remove.getVisibility()!=removeVisibility){
            Motion.beginLayout(group);
            remove.setVisibility(removeVisibility);
        }
    }
    private void toggle(Sheet sheet,String text,String key,boolean checked){
        LinearLayout row=sheet.row();
        row.setMinimumHeight(dp(52));
        row.setPadding(dp(4),dp(8),dp(4),dp(8));
        TextView title=sheet.label(text,15,col(R.color.nt_ink),false);
        row.addView(title,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        ToggleSwitch check=new ToggleSwitch(context,checked);
        check.setContentDescription(text);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(50),dp(28));
        lp.setMarginStart(dp(12));
        row.addView(check,lp);
        Surfaces.apply(row,Surfaces.Kind.GHOST,0x00000000,14,0);
        row.setFocusable(true);row.setClickable(true);
        row.setOnClickListener(v->{
            Motion.haptic(v,Motion.TAP);
            boolean on=!check.isChecked();
            check.setChecked(on,true);
            prefs.edit().putBoolean(key,on).apply();
            capture.recheck();
        });
        sheet.add(row,4);
    }

    boolean visible(){return panel!=null;}
    void show(){
        if(visible())return;
        capture.cancel();
        Sheet sheet=new Sheet(context,name());
        sheet.header.addView(sheet.button(t("完成","Done"),col(R.color.nt_brand),0x00000000,sheet.dialog::dismiss),
                WRAP_CONTENT,WRAP_CONTENT);
        group=new LinearLayout(context);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setClipChildren(false);group.setClipToPadding(false);
        group.setPadding(dp(14),dp(14),dp(14),dp(14));
        group.setBackground(Sheet.round(dp(18),col(R.color.nt_surface_variant)));
        LinearLayout head=sheet.row();
        head.addView(sheet.label(t("离线语音包","Speech pack"),15,col(R.color.nt_ink),true),new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        summary=sheet.label("",13,col(R.color.nt_brand),true);summary.setGravity(Gravity.END);summary.setMaxWidth(dp(108));
        summary.setPadding(dp(5),0,0,0);head.addView(summary,WRAP_CONTENT,WRAP_CONTENT);
        group.addView(head,MATCH_PARENT,WRAP_CONTENT);
        progress=new ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal);
        group.addView(progress,MATCH_PARENT,dp(6));
        TextView languages=label(t("普通话、粤语、英语、日语、韩语",
                "Mandarin, Cantonese, English, Japanese and Korean"),13,col(R.color.nt_soft),false);
        languages.setPadding(0,dp(7),0,dp(14));group.addView(languages);
        manage=sheet.button("",col(R.color.nt_brand),col(R.color.nt_rail),this::manage);
        remove=sheet.button(t("移除","Remove"),col(R.color.nt_rust),col(R.color.nt_surface),this::remove);
        group.addView(sheet.actions(manage,remove),MATCH_PARENT,WRAP_CONTENT);
        sheet.add(group,10);
        if(VoiceCapture.hasSystem(context)){
            toggle(sheet,t("优先用语音包","Prefer speech pack"),"local",preferPack());
        }
        toggle(sheet,t("中文用粤语听写","Cantonese for Chinese"),"cantonese",cantonese());
        sheet.add(sheet.button(t("模型来源与许可","Credits & licenses"),col(R.color.nt_brand),0x00000000,this::credits),0);
        update();
        panel=sheet.dialog;
        panel.setOnDismissListener(d->{
            panel=null;summary=null;progress=null;remove=null;manage=null;group=null;
        });
        panel.show();
    }
    private void manage(){
        capture.cancel();capture.trim();capture.recheck();
        if(pack.busy()){pack.stop();return;}
        if(pack.ready() || pack.state()==ModelPack.State.DISABLED){pack.enable(!pack.ready());return;}
        if(pack.bundled()){pack.prepare(false);return;}
        ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
        boolean metered=cm==null || cm.isActiveNetworkMetered();
        child=new AlertDialog.Builder(context).setTitle(t("下载离线语音包？","Download offline speech?"))
                .setMessage(t("从 Hugging Face 和 GitHub 下载约 242 MB 的模型和词表。",
                        "Download about 242 MB of model and vocabulary files from Hugging Face and GitHub."))
                .setPositiveButton(metered?t("允许本次流量下载","Allow mobile data"):t("下载","Download"),(d,w)->pack.prepare(metered))
                .setNegativeButton(t("取消","Cancel"),null).show();
    }
    private void remove(){
        child=new AlertDialog.Builder(context).setTitle(t("移除离线语音包？","Remove speech pack?"))
                .setMessage(t("已安装的翻译包会保留。","Your translation packs will stay installed."))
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
        TextView body=label(text.toString(),13,col(R.color.nt_ink),false);body.setTextIsSelectable(true);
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
