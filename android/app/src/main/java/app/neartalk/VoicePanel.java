package app.neartalk;

import android.Manifest;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.*;
import android.text.InputType;
import android.util.TypedValue;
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
    static final int GREEN=0xff00695d, INK=0xff102e2a, SUB=0xff516862, WARN=0xff9f3521;
    private final ComponentActivity app;
    private final boolean zh;
    private final Runnable trimTranslation;
    private final ActivityResultLauncher<String> permission;
    private final VoiceCapture capture;
    private final VoiceSettings settings;
    private final ModelPack pack;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final List<VoiceButton> keys=new ArrayList<>();
    private VoiceButton current;
    private boolean foreground,closing,sliding,decoding,handsFree,requesting,stripPulsing;
    private long since,screen,permissionScreen=-1;
    private AlertDialog overlay;
    private TextView strip;
    private EditText field;
    private Toast toast;
    private Runnable onAvailability;

    VoicePanel(ComponentActivity app,boolean zh,Runnable trimTranslation){
        this.app=app;this.zh=zh;this.trimTranslation=trimTranslation;
        pack=ModelPack.get(app,ModelFiles.Type.VOICE);
        capture=new VoiceCapture(app,pack);
        settings=new VoiceSettings(app,zh,pack,capture);
        permission=app.registerForActivityResult(new ActivityResultContracts.RequestPermission(),ok->{
            requesting=false;
            if(closing || screen!=permissionScreen)return;
            // Granting permission never starts the microphone. A fresh touch is required.
            toast(ok?t("请重新按住说话","Hold again to speak"):
                    t("麦克风未授权，可打字或在设置中允许","Microphone blocked. Type or allow access in settings."));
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
    View settingsCard(){return settings.card();}
    View options(){
        FrameLayout row=new FrameLayout(app);
        row.addView(new Artwork(app,Artwork.WAVE,app.getColor(R.color.nt_brand)),new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.CENTER));
        Surfaces.apply(row,Surfaces.Kind.ICON,0x00000000,24,0);
        row.setContentDescription(settings.name());
        row.setTooltipText(settings.name());
        row.setFocusable(true);
        row.setOnClickListener(v->{Motion.haptic(v,Motion.TAP);cancel();settings.show();});
        return row;
    }
    // Construct controls without registering a live editor or microphone gesture target.
    // Only bind() after the old screen has been detached.
    final class Controls {
        final EditText editor;
        final FrameLayout frame=new FrameLayout(app);
        final TextView strip;
        final List<VoiceButton> buttons=new ArrayList<>();

        Controls(EditText editor){
            this.editor=editor;
            // Keep the composer's height stable while recording.
            frame.addView(editor,MATCH_PARENT,WRAP_CONTENT);
            strip=new TextView(app);strip.setTypeface(Typeface.DEFAULT_BOLD);
            strip.setGravity(Gravity.CENTER);strip.setPadding(dp(4),dp(2),dp(4),dp(2));
            strip.setMaxLines(2);
            strip.setAutoSizeTextTypeUniformWithConfiguration(11,14,1,TypedValue.COMPLEX_UNIT_SP);
            strip.setFocusable(true);
            strip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            strip.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            strip.setOnClickListener(v->cancel());
            strip.setVisibility(View.GONE);
            frame.addView(strip,MATCH_PARENT,MATCH_PARENT);
        }

        View key(boolean shared,boolean primary,Supplier<String> tag,BooleanSupplier allowed,Predicate<String> confirm){
            VoiceButton button=new VoiceButton(app,zh,shared,primary,VoicePanel.this,tag,allowed,confirm);
            buttons.add(button);
            return button;
        }
    }
    void refresh(){for(VoiceButton b:keys)b.refresh();}
    void bind(Controls controls,Runnable onAvailability){
        this.onAvailability=onAvailability;
        field=controls.editor;
        strip=controls.strip;
        keys.clear();
        keys.addAll(controls.buttons);
    }
    private void show(String text,boolean warn){
        show(text,text,warn,true);
    }
    private void show(String text,String description,boolean warn,boolean announce){
        if(strip==null)return;
        strip.setAccessibilityLiveRegion(announce?View.ACCESSIBILITY_LIVE_REGION_POLITE:View.ACCESSIBILITY_LIVE_REGION_NONE);
        strip.setTextColor(warn ? app.getColor(R.color.nt_rust) : app.getColor(R.color.nt_brand));
        strip.setBackground(Sheet.round(dp(18), warn ? app.getColor(R.color.nt_rose) : app.getColor(R.color.nt_rail)));
        strip.setText(text);
        strip.setContentDescription(description+" · "+t("点按取消","Tap to cancel"));
        if(strip.getVisibility()!=View.VISIBLE)Motion.show(strip,true);
    }
    private void pulseStrip(boolean on){
        if(strip==null || stripPulsing==on)return;
        stripPulsing=on;
        if(on)Motion.pulse(strip);else Motion.stopPulse(strip);
    }
    private void hideStrip(){
        pulseStrip(false);
        if(strip!=null && strip.getVisibility()!=View.GONE)Motion.show(strip,false);
    }
    private void tick(){
        timer.removeCallbacksAndMessages(null);
        if(current==null || sliding || decoding || since==0)return;
        long elapsed=SystemClock.elapsedRealtime()-since;
        int left=Math.max(0,VoiceFlow.SECONDS-(int)(elapsed/1000));
        String hint=handsFree?t("点麦克风结束","Tap mic to stop"):t("上滑取消","Slide up");
        String guidance=handsFree?t("再点麦克风结束","Tap the microphone again to finish"):
                t("松开校对，上滑取消","Release to review or slide up to cancel");
        // Announce the gesture and the last warning, not every second of the countdown.
        show(left+"s · "+hint,left+"s · "+guidance,left<=3,left==VoiceFlow.SECONDS || left==3);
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
        if(limitedMemory())trimTranslation.run();
        current=key;sliding=false;decoding=false;since=0;handsFree=tap;
        if(field!=null){
            field.setEnabled(false);
            // Do not hide a visible keyboard until release. Relayout during the gesture
            // moves the key under the pointer and can cause a false cancellation.
        }
        key.showHeld(true,false);
        if(tap)Motion.haptic(key,Motion.TAP);
        if(onAvailability!=null)onAvailability.run();
        show(t("准备中…","Starting…"),false);
        capture.begin(key.tag(),settings.cantonese(),settings.preferPack(),new VoiceCapture.Events(){
            @Override public void ready(){since=SystemClock.elapsedRealtime();tick();}
            @Override public void decoding(){
                decoding=true;
                if(!sliding){
                    show(t("识别中…","Transcribing…"),false);
                    pulseStrip(true);
                }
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
        if(cancel){
            pulseStrip(false);
            show(t("松开取消","Release to cancel"),true);
        }else if(decoding){
            show(t("识别中…","Transcribing…"),false);
            pulseStrip(true);
        }
        else if(since!=0)tick();
        else show(t("准备中…","Starting…"),false);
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
        hideStrip();
        if(current!=null)current.showHeld(false,false);
        current=null;
        if(field!=null && !field.isEnabled())field.setEnabled(true);
        if(onAvailability!=null)onAvailability.run();
    }
    private void failed(String error){
        if(!foreground)return;
        if("pack".equals(error) || "language".equals(error)){
            if(pack.busy()){toast(t("语音包准备中，请稍后重试","Speech pack not ready yet. Try again shortly."));return;}
            boolean canInstall="pack".equals(error);
            AlertDialog.Builder prompt=new AlertDialog.Builder(app)
                    .setTitle(canInstall?t("需要离线语音包","Speech pack needed"):t("此语言暂不支持听写","Dictation unavailable"))
                    .setMessage(canInstall?t("可在语音设置中启用，或直接打字。","Set up a speech pack or type instead."):
                            t("请在系统设置中安装对应语言的离线听写，或直接打字。",
                                    "Install this language in your phone’s offline dictation settings or type instead."))
                    .setNegativeButton(t("继续打字","Keep typing"),null);
            if(canInstall)prompt.setPositiveButton(settings.name(),(d,w)->settings.show());
            showDialog(prompt.create());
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
    private void showDialog(AlertDialog dialog){
        if(overlay!=null)overlay.dismiss();
        overlay=dialog;
        dialog.setOnDismissListener(d->{if(overlay==dialog)overlay=null;});
        dialog.show();
    }

    /** Both voice dialogs scroll as a unit on short displays and with enlarged text. */
    static final class Sheet {
        private final Context context;
        final AlertDialog dialog;
        final LinearLayout content,header;

        Sheet(Context context,String title){
            this.context=context;
            ScrollView area=new ScrollView(context);
            content=new LinearLayout(context);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setClipChildren(false);content.setClipToPadding(false);
            content.setPadding(dp(20),dp(16),dp(20),dp(18));
            area.addView(content,MATCH_PARENT,WRAP_CONTENT);
            dialog=new AlertDialog.Builder(context).setView(area).create();
            Window window=dialog.getWindow();
            if(window!=null)window.setBackgroundDrawable(new InsetDrawable(round(dp(24),context.getColor(R.color.nt_surface)),dp(10)));
            header=row();
            TextView heading=label(title,19,context.getColor(R.color.nt_ink),true);
            heading.setMinHeight(dp(42));heading.setGravity(Gravity.CENTER_VERTICAL);
            header.addView(heading,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
            add(header,0);
        }
        private int dp(int n){return Math.round(context.getResources().getDisplayMetrics().density*n);}
        static GradientDrawable round(int radius,int color){
            GradientDrawable drawable=new GradientDrawable();
            drawable.setCornerRadius(radius);drawable.setColor(color);
            return drawable;
        }
        static RippleDrawable ripple(Context context,int radius,int color){
            return new RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.nt_ripple)),round(radius,color),round(radius,0xffffffff));
        }
        void add(View view,int margin){
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
            params.topMargin=dp(margin);content.addView(view,params);
        }
        LinearLayout row(){
            LinearLayout layout=new LinearLayout(context);
            layout.setBaselineAligned(false);layout.setGravity(Gravity.CENTER_VERTICAL);
            layout.setClipChildren(false);layout.setClipToPadding(false);
            return layout;
        }
        TextView label(String text,int size,int color,boolean bold){
            TextView v=new TextView(context);v.setText(text);v.setTextColor(color);v.setTextSize(size);
            if(bold)v.setTypeface(Typeface.DEFAULT_BOLD);
            return v;
        }
        Button button(String caption,int ink,int fill,Runnable click){
            Button button=new Button(context,null,android.R.attr.borderlessButtonStyle);
            button.setAllCaps(false);button.setText(caption);button.setTextColor(ink);button.setTextSize(14);
            button.setSingleLine(false);button.setTypeface(Typeface.DEFAULT_BOLD);
            Surfaces.Kind kind=fill==context.getColor(R.color.nt_primary)?Surfaces.Kind.PRIMARY
                    :fill==0?Surfaces.Kind.GHOST:Surfaces.Kind.SECONDARY;
            int border=kind==Surfaces.Kind.SECONDARY?context.getColor(R.color.nt_line):0;
            // Surfaces.apply replaces the background and state list animator, so do not preset either.
            Surfaces.apply(button,kind,fill,15,border);
            button.setPadding(dp(9),dp(9),dp(9),dp(9));
            button.setMinHeight(dp(48));button.setMinWidth(dp(48));
            button.setOnClickListener(v->{
                Motion.haptic(v,kind==Surfaces.Kind.PRIMARY?Motion.CONFIRM:Motion.TAP);
                click.run();
            });
            return button;
        }
        LinearLayout actions(Button first,Button second){
            LinearLayout row=row();
            row.setClipChildren(false);row.setClipToPadding(false);
            row.addView(first,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1.2f);
            params.setMarginStart(dp(10));row.addView(second,params);
            return row;
        }
    }

    private void draft(VoiceButton key,String original){
        long owner=screen;
        String tag=key.tag();
        boolean shared=keys.size()==2;
        Sheet sheet=new Sheet(app,t("校对原文","Review text"));
        TextView lang=sheet.label(Wire.display(tag),13,app.getColor(R.color.nt_brand),true);
        lang.setMaxWidth(dp(116));lang.setGravity(Gravity.END);
        lang.setPadding(dp(8),0,0,0);
        sheet.header.addView(lang,WRAP_CONTENT,WRAP_CONTENT);
        EditText text=new EditText(app);
        text.setTextSize(18);text.setTextColor(app.getColor(R.color.nt_ink));
        text.setBackground(Sheet.round(dp(16),app.getColor(R.color.nt_surface_variant)));text.setPadding(dp(14),dp(12),dp(14),dp(12));
        text.setHint(t("输入原文","Enter text"));text.setHintTextColor(app.getColor(R.color.nt_soft));
        text.setGravity(Gravity.TOP|Gravity.START);
        text.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        text.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        text.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_NONE);
        text.setMinLines(2);text.setMaxLines(5);text.setText(original);text.setSelection(text.length());
        text.setContentDescription(t("校对听写原文","Review transcript"));
        sheet.add(text,10);
        AlertDialog dialog=sheet.dialog;
        Button dismiss=sheet.button(t("取消","Cancel"),app.getColor(R.color.nt_brand),app.getColor(R.color.nt_rail),dialog::dismiss);
        Button confirm=sheet.button(shared?t("确认翻译","Translate"):t("确认发送","Send"),app.getColor(R.color.nt_primary_on),app.getColor(R.color.nt_primary),()->{
            if(owner!=screen || !foreground || !keys.contains(key) || !tag.equals(key.tag())){dialog.dismiss();return;}
            String message=text.getText().toString().trim();
            if(Wire.blank(message)){text.setError(t("请填写文字","Enter text"));return;}
            if(Wire.bytes(message).length>Wire.MAX_TEXT){text.setError(t("超过 600 字节，请缩短","Shorten to 600 UTF-8 bytes"));return;}
            if(!key.confirm.test(message)){
                toast(t("暂时无法提交，原文已保留。","Not ready. Your draft is still here."));return;
            }
            // Haptic feedback after the draft is accepted and the sheet is about to close.
            Motion.haptic(app.getWindow().getDecorView(),Motion.CONFIRM);
            app.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(text.getWindowToken(),0);
            dialog.dismiss();
        });
        sheet.add(sheet.actions(dismiss,confirm),16);
        Window window=dialog.getWindow();
        if(window!=null)window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN |
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        showDialog(dialog);
    }
    void resume(){
        foreground=true;capture.recheck();
    }
    void pause(){
        foreground=false;cancel();capture.trim();
    }
    void detach(){
        screen++;onAvailability=null;cancel();capture.trim();
        if(overlay!=null){overlay.dismiss();overlay=null;}
        field=null;strip=null;keys.clear();settings.detach();
    }
    void trim(){capture.trim();}
    void close(){
        closing=true;detach();
        if(toast!=null)toast.cancel();
        capture.close();settings.close();
    }
}
