package app.neartalk;

import android.Manifest;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import static android.view.ViewGroup.LayoutParams.*;

/** Foreground only. Both modes share permissions, editable drafts and offline speech. */
final class VoicePanel implements VoiceButton.Listener {
    private static final int GREEN=0xff076257, SUB=0xff516862, WARN=0xff9f3521;
    private final ComponentActivity app;
    private final boolean zh;
    private final Runnable trimTranslation;
    private final ActivityResultLauncher<String> permission;
    private final VoiceCapture capture;
    private final VoiceReader reader;
    private final VoiceSettings settings;
    private final ModelPack pack;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final List<VoiceButton> keys=new ArrayList<>();
    private VoiceButton current;
    private boolean foreground,closing,sliding,decoding,handsFree,requesting;
    private long since,screen,permissionScreen=-1,playback;
    private AlertDialog overlay;
    private TextView strip;
    private EditText field;
    private Toast toast;
    private Runnable onAvailability;

    VoicePanel(ComponentActivity app,boolean zh,Runnable trimTranslation){
        this.app=app;this.zh=zh;this.trimTranslation=trimTranslation;
        pack=ModelPack.get(app,ModelFiles.Type.VOICE);
        capture=new VoiceCapture(app,pack);
        reader=new VoiceReader(app,this::readingError);
        settings=new VoiceSettings(app,zh,pack,capture,reader);
        permission=app.registerForActivityResult(new ActivityResultContracts.RequestPermission(),ok->{
            requesting=false;
            if(closing || screen!=permissionScreen)return;
            // Granting permission never starts the microphone. A fresh touch is required.
            toast(ok?t("麦克风已允许，请重新按住说话。","Microphone allowed. Hold again to speak."):
                    t("没有麦克风权限，仍可打字。可在应用设置中授权。","Microphone denied. You can still type or allow it in app settings."));
        });
    }

    private String t(String cn,String en){return zh?cn:en;}
    private int dp(float v){return Math.round(app.getResources().getDisplayMetrics().density*v);}
    private void toast(String text){
        if(closing || app.isFinishing())return;
        if(toast!=null)toast.cancel();
        toast=Toast.makeText(app,text,Toast.LENGTH_LONG);
        toast.show();
    }
    private void readingError(String error){
        if(!foreground)return;
        toast(switch(error){
            case "language"->t("缺少该语言的离线声音，请在「语音与朗读」中打开系统朗读设置。","Offline voice missing. Open Voice & playback → System voice settings.");
            case "unavailable"->t("系统没有可用的朗读服务，仍可查看文字。","No speech engine available. You can still read the text.");
            case "busy"->t("正在朗读多条消息，请稍后点播。","Playback busy. Tap a translation later.");
            default->t("未能朗读，请检查系统声音。","Playback failed. Check system voices.");
        });
    }
    View settingsCard(Supplier<String> language){return settings.card(language);}
    View options(Supplier<String[]> languages){
        LinearLayout row=new LinearLayout(app);row.setGravity(Gravity.CENTER);
        row.addView(new Artwork(app,Artwork.WAVE,GREEN),dp(19),dp(19));
        TextView caption=new TextView(app);caption.setText(t("语音","Voice"));caption.setTextSize(13);
        caption.setPadding(dp(4),0,0,0);caption.setTextColor(GREEN);caption.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(caption,WRAP_CONTENT,WRAP_CONTENT);
        row.setContentDescription(settings.name());
        row.setOnClickListener(v->{cancel();settings.show(languages.get());});
        return row;
    }
    View key(boolean shared,boolean primary,Supplier<String> tag,BooleanSupplier allowed,Predicate<String> confirm){
        VoiceButton b=new VoiceButton(app,zh,shared,primary,this,tag,allowed,confirm);
        keys.add(b);return b;
    }
    void refresh(){for(VoiceButton b:keys)b.refresh();}
    void bind(EditText editor,Runnable onAvailability){
        this.onAvailability=onAvailability;
        field=editor;
    }
    // Keep the composer's height unchanged while recording so the key stays under the finger.
    View wrap(EditText editor){
        FrameLayout frame=new FrameLayout(app);
        frame.addView(editor,MATCH_PARENT,WRAP_CONTENT);
        strip=new TextView(app);strip.setTextSize(14);strip.setTypeface(Typeface.DEFAULT_BOLD);
        strip.setGravity(Gravity.CENTER);strip.setPadding(dp(7),dp(3),dp(7),dp(3));
        strip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        strip.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        strip.setOnClickListener(v->cancel());
        strip.setVisibility(View.GONE);
        frame.addView(strip,MATCH_PARENT,MATCH_PARENT);
        return frame;
    }
    private void show(String text,boolean warn){
        if(strip==null)return;
        GradientDrawable g=new GradientDrawable();
        g.setCornerRadius(dp(18));g.setColor(warn?0xffffe6df:0xffe1f4e9);
        strip.setTextColor(warn?WARN:GREEN);strip.setBackground(g);
        strip.setText(text);
        strip.setContentDescription(text+" · "+t("点按取消","Tap to cancel"));
        strip.setVisibility(View.VISIBLE);
    }
    private void tick(){
        timer.removeCallbacksAndMessages(null);
        if(current==null || sliding || decoding || since==0)return;
        long elapsed=SystemClock.elapsedRealtime()-since;
        int left=Math.max(0,VoiceFlow.SECONDS-(int)(elapsed/1000));
        String hint=handsFree?t("再点一次完成","Tap again to finish"):t("松开校对 · 上滑取消","Release to review · Slide up to cancel");
        show(left+"s  "+hint,left<=3);
        timer.postDelayed(this::tick,1000-elapsed%1000);
    }
    private boolean limitedMemory(){
        ActivityManager am=app.getSystemService(ActivityManager.class);
        if(am==null || am.isLowRamDevice())return true;
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        am.getMemoryInfo(info);
        return info.totalMem<3500L*1024*1024 || info.lowMemory || info.availMem<info.threshold+900L*1024*1024;
    }
    boolean active(){return current!=null;}
    @Override public void down(VoiceButton key){begin(key,false);}
    @Override public void click(VoiceButton key){
        if(current==key)up(key,false);else begin(key,true);
    }
    private void begin(VoiceButton key,boolean tap){
        if(!foreground || current!=null || !keys.contains(key) || requesting || overlay!=null || settings.visible())return;
        if(!key.allowed.getAsBoolean())return;
        if(app.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            permissionScreen=screen;requesting=true;
            try{permission.launch(Manifest.permission.RECORD_AUDIO);}
            catch(RuntimeException ex){requesting=false;failed("permission");}
            return;
        }
        if(toast!=null)toast.cancel();
        reader.silence();
        if(limitedMemory())trimTranslation.run();
        current=key;sliding=false;decoding=false;since=0;handsFree=tap;
        if(field!=null){
            field.setEnabled(false);
            // Do not hide a visible keyboard until release. Relayout during the gesture
            // moves the key under the pointer and can cause a false cancellation.
        }
        key.showHeld(true,false);
        if(onAvailability!=null)onAvailability.run();
        show(t("正在打开麦克风…","Starting microphone…"),false);
        capture.begin(key.tag(),settings.cantonese(),settings.preferPack(),new VoiceCapture.Events(){
            @Override public void ready(){since=SystemClock.elapsedRealtime();tick();}
            @Override public void decoding(){
                decoding=true;
                if(!sliding)show(t("正在听写 · 点此取消","Transcribing · Tap to cancel"),false);
            }
            @Override public void review(String text){
                boolean canceled=sliding;
                reset();
                if(limitedMemory())capture.trim();
                if(!canceled && foreground && keys.contains(key))draft(key,text);
            }
            @Override public void failed(String reason){reset();VoicePanel.this.failed(reason);}
        });
    }
    @Override public void slide(VoiceButton key,boolean cancel){
        if(current!=key)return;
        sliding=cancel;
        key.showHeld(true,cancel);
        if(cancel)show(t("松开取消","Release to cancel"),true);
        else if(decoding)show(t("正在听写 · 点此取消","Transcribing · Tap to cancel"),false);
        else if(since!=0)tick();
        else show(t("正在打开麦克风…","Starting microphone…"),false);
    }
    @Override public void up(VoiceButton key,boolean discard){
        if(current!=key)return;
        if(discard || sliding){cancel();return;}
        key.showHeld(false,false);
        capture.finish();
    }
    void cancel(){
        capture.cancel();reset();
    }
    private void reset(){
        timer.removeCallbacksAndMessages(null);
        if(strip!=null)strip.setVisibility(View.GONE);
        if(current!=null)current.showHeld(false,false);
        current=null;
        if(field!=null && !field.isEnabled())field.setEnabled(true);
        if(onAvailability!=null)onAvailability.run();
    }
    private void failed(String error){
        if(!foreground)return;
        if("pack".equals(error) || "language".equals(error)){
            if(pack.busy()){toast(t("正在准备语音包，完成后再试。","Preparing speech pack. Try again when ready."));return;}
            showDialog(new AlertDialog.Builder(app).setTitle(t("这门语言暂时无法离线听写","Offline dictation unavailable"))
                    .setMessage("pack".equals(error)?t("可以在「语音与朗读」中准备语音包，或继续打字。","Prepare the speech pack or keep typing."):
                            t("此机缺少相应的系统离线识别能力。可在系统中安装该语言的离线听写，或继续打字。",
                                    "This device has no offline recognizer for this language. Install it in system settings or keep typing."))
                    .setPositiveButton(settings.name(),(d,w)->settings.show(languages()))
                    .setNegativeButton(t("继续打字","Keep typing"),null).create());
            return;
        }
        toast(switch(error){
            case "permission"->t("请在应用设置中允许麦克风，或继续打字。","Allow microphone access in app settings or type.");
            case "retry"->t("系统听写暂不可用，再按一次使用离线语音包。","System dictation unavailable. Hold again for the offline pack.");
            case "system"->t("系统听写暂时失败，请重试或打字。","System dictation failed. Try again or type.");
            case "busy"->t("听写仍在处理中，请稍后再按。","Dictation is busy. Hold again in a moment.");
            case "short"->t("按住说完一句再松开。","Hold while you speak, then release.");
            case "empty"->t("没听清，请靠近麦克风再说一次。","No speech detected. Hold to try again.");
            case "timeout"->t("听写超时，请重试或打字。","Dictation timed out. Try again or type.");
            case "memory"->t("可用内存不足，请关闭其他应用或打字。","Not enough memory. Close other apps or type.");
            case "mic"->t("麦克风不可用，请检查是否被占用或已关闭。","Microphone unavailable. Check access or other apps.");
            default->t("离线听写失败，请检查语音包或打字。","Offline dictation failed. Check your pack or type.");
        });
    }
    private String[] languages(){
        String[] tags=new String[keys.size()];
        for(int i=0;i<tags.length;i++)tags[i]=keys.get(i).tag();
        return tags;
    }
    private void showDialog(AlertDialog dialog){
        if(overlay!=null)overlay.dismiss();
        overlay=dialog;
        dialog.setOnDismissListener(d->{if(overlay==dialog)overlay=null;});
        dialog.show();
    }
    private void draft(VoiceButton key,String original){
        long owner=screen;
        String tag=key.tag();
        boolean shared=keys.size()==2;
        EditText text=new EditText(app);
        text.setTextSize(18);text.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        text.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        text.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_NONE);
        text.setMinLines(2);text.setMaxLines(5);text.setText(original);text.setSelection(text.length());
        text.setContentDescription(t("校对听写原文","Review transcript"));
        FrameLayout frame=new FrameLayout(app);frame.setPadding(dp(19),dp(5),dp(19),0);frame.addView(text,MATCH_PARENT,WRAP_CONTENT);
        AlertDialog dialog=new AlertDialog.Builder(app)
                .setTitle(t("校对原文 · ","Review · ")+Wire.display(tag))
                .setMessage(t("可直接修改。请确认数字、地名和否定词。","Edit before confirming. Check numbers, names and negatives."))
                .setView(frame).setNegativeButton(t("取消","Cancel"),null)
                .setPositiveButton(shared?t("确认翻译","Translate"):t("确认发送","Send"),null).create();
        showDialog(dialog);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN |
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(owner!=screen || !foreground || !keys.contains(key) || !tag.equals(key.tag())){dialog.dismiss();return;}
            String message=text.getText().toString().trim();
            if(Wire.blank(message)){text.setError(t("请填写文字","Enter text"));return;}
            if(Wire.bytes(message).length>Wire.MAX_TEXT){text.setError(t("超过 600 字节，请缩短","Shorten to 600 UTF-8 bytes"));return;}
            if(!key.confirm.test(message)){
                toast(t("暂时无法提交，原文已保留。","Not ready. Your draft is still here."));return;
            }
            app.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(text.getWindowToken(),0);
            dialog.dismiss();
        });
    }
    long playbackId(){return playback;}
    private boolean mayRead(){
        return foreground && !active() && !settings.visible() && overlay==null && app.hasWindowFocus();
    }
    void read(String language,String text){
        if(mayRead())reader.speak(settings.playbackTag(language),text,false);
    }
    void translation(long owner,String language,String text,boolean shared,boolean outgoing,boolean flagged){
        if(owner==playback && settings.auto() && mayRead() && VoiceFlow.canAutoRead(shared,outgoing,flagged))
            reader.speak(settings.playbackTag(language),text,true);
    }
    void stopAudio(){
        playback++;cancel();reader.stop();
    }
    void resume(){
        foreground=true;capture.recheck();
    }
    void pause(){
        foreground=false;stopAudio();capture.trim();
    }
    void detach(){
        screen++;onAvailability=null;stopAudio();capture.trim();
        if(overlay!=null){overlay.dismiss();overlay=null;}
        field=null;strip=null;keys.clear();settings.detach();
    }
    void trim(){capture.trim();}
    void close(){
        closing=true;detach();
        if(toast!=null)toast.cancel();
        capture.close();reader.close();settings.close();
    }
}
