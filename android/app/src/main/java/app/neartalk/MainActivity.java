package app.neartalk;

import android.Manifest;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.location.LocationManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.activity.*;
import androidx.activity.result.*;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.view.PreviewView;
import androidx.core.graphics.Insets;
import androidx.core.view.*;
import java.util.*;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public final class MainActivity extends ComponentActivity implements BleLink.Screen {
    private static final int PAPER=0xfff6f8f4, INK=0xff102e2a, SUB=0xff516862, TEAL=0xff076257,
            FOREST=0xff07574e, LIGHT=0xffe1f4e9, LINE=0xffd6e3dc, WHITE=Color.WHITE, WARN=0xffa53a28;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<Integer,TextView> receipts=new HashMap<>();
    private final Map<Integer,Long> times=new HashMap<>();
    private FrameLayout root;
    private boolean zh,host,inside,chatting,asking;
    private String language;
    private BleLink link;
    private QrCamera camera;
    private TextView scanHint,heading,detail;
    private LinearLayout thread;
    private ScrollView chatScroll;
    private EditText input;
    private VoicePanel voice;
    private View send,probe;
    private AlertDialog dialog;
    private long page;
    private long lastForeign;
    private ActivityResultLauncher<String[]> permissions;
    private ActivityResultLauncher<Intent> enable;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Locale locale=getResources().getConfiguration().getLocales().get(0);
        zh="zh".equals(locale.getLanguage());
        String code=locale.getLanguage();
        if(zh) code=("Hant".equals(locale.getScript())||"TW".equals(locale.getCountry())||"HK".equals(locale.getCountry()))?"zh-Hant":"zh-Hans";
        if("in".equals(code)) code="id";
        language=getPreferences(MODE_PRIVATE).getString("language",Arrays.asList(Wire.LANGS).contains(code)?code:"en");
        if(!Arrays.asList(Wire.LANGS).contains(language)) language="en";
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        root=new FrameLayout(this);
        root.setBackgroundColor(PAPER);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setContentView(root);
        WindowInsetsControllerCompat controller=WindowCompat.getInsetsController(getWindow(),root);
        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{
            Insets edges=insets.getInsets(WindowInsetsCompat.Type.systemBars()|
                    WindowInsetsCompat.Type.displayCutout()|WindowInsetsCompat.Type.ime());
            v.setPadding(edges.left,edges.top,edges.right,edges.bottom);
            return insets;
        });
        permissions=registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),result->{
            asking=false;
            for(String perm:required()) if(checkSelfPermission(perm)!=PackageManager.PERMISSION_GRANTED) {
                ended(BleLink.Problem.PERMISSION,0);return;
            }
            prepare();
        });
        enable=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),result->{
            asking=false;
            if(result.getResultCode()==RESULT_OK) prepare();
            else ended(BleLink.Problem.OFF,0);
        });
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){ back(); }
        });
        voice=new VoicePanel(this,zh,()->{if(opusEngine!=null)opusEngine.trim();});
        loadSettings();
    }
    private String t(String cn,String en){return zh?cn:en;}
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int color,int radius,int border) {
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));
        if(border!=0) g.setStroke(dp(1),border);
        return g;
    }
    private void clickable(View v,int bg,int radius,int border,Runnable r) {
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x24069478),
                shape(bg,radius,border),null));
        v.setOnClickListener(x->r.run());
        v.setFocusable(true);
        v.setClickable(true);
    }
    private TextView label(String s,int size,int color,boolean bold){
        TextView l=new TextView(this);l.setText(s);l.setTextColor(color);
        l.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP,size);
        l.setIncludeFontPadding(false);
        l.setLineSpacing(dp(2),1f);
        return l;
    }
    private LinearLayout stack(boolean row) {
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        l.setGravity(row?Gravity.CENTER_VERTICAL:Gravity.CENTER_HORIZONTAL);
        l.setBaselineAligned(false);
        return l;
    }
    private <T extends View> T add(LinearLayout l,T v,int w,int h,int top){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,h);p.topMargin=dp(top);l.addView(v,p);return v;
    }
    private void flex(LinearLayout l,View v) {
        boolean row=l.getOrientation()==LinearLayout.HORIZONTAL;
        l.addView(v,new LinearLayout.LayoutParams(row?0:MATCH_PARENT,row?WRAP_CONTENT:0,1));
    }
    private void space(LinearLayout l,int size){
        if(l.getOrientation()==LinearLayout.HORIZONTAL) add(l,new Space(this),dp(size),1,0);
        else add(l,new Space(this),1,dp(size),0);
    }
    private TextView line(LinearLayout l,String s,int size,int color,boolean bold,int top){
        TextView v=label(s,size,color,bold);v.setGravity(Gravity.CENTER);
        return add(l,v,MATCH_PARENT,WRAP_CONTENT,top);
    }
    private Artwork art(int type,int color){return new Artwork(this,type,color);}
    private View action(String text,int icon,boolean primary,Runnable click) {
        LinearLayout b=stack(true);b.setGravity(Gravity.CENTER);
        b.setPadding(dp(12),dp(14),dp(12),dp(14));b.setMinimumHeight(dp(56));
        clickable(b,primary?TEAL:WHITE,18,primary?0:LINE,click);
        int fg=primary?WHITE:FOREST;
        if(icon>=0){add(b,art(icon,fg),dp(22),dp(22),0);space(b,11);}
        add(b,label(text,17,fg,true),WRAP_CONTENT,WRAP_CONTENT,0);
        b.setContentDescription(text);
        return b;
    }
    private View iconButton(int kind,String desc,Runnable click) {
        FrameLayout b=new FrameLayout(this);
        b.addView(art(kind,INK),new FrameLayout.LayoutParams(dp(23),dp(23),Gravity.CENTER));
        b.setContentDescription(desc);clickable(b,Color.TRANSPARENT,24,0,click);return b;
    }
    private void stopCamera(){
        if(camera!=null) camera.close();
        camera=null;
    }
    private void clear(){
        voice.detach();
        page++; stopCamera();shared=null;
        if(dialog!=null){dialog.dismiss();dialog=null;}
        if(input!=null) getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
        receipts.clear(); times.clear(); outgoing.clear();incoming.clear();
        timeouts.removeCallbacksAndMessages(null);
        if(packs!=null)packs.releaseTranslator();
        if(opusEngine!=null)opusEngine.release();
        opusStatus=null;opusAction=null;opusProgress=null;
        packLabels.clear();packSummary=null;settingsStatus=null;
        thread=null; input=null; send=null; probe=null; chatScroll=null;
        scanHint=null; heading=null; detail=null;
        root.removeAllViews();
        root.setKeepScreenOn(inside);
    }
    private LinearLayout page(boolean scrollable){
        clear();
        LinearLayout content=stack(false);
        int width=Math.min(dp(530),getResources().getDisplayMetrics().widthPixels);
        FrameLayout.LayoutParams frame=new FrameLayout.LayoutParams(width,MATCH_PARENT,Gravity.CENTER_HORIZONTAL);
        if(scrollable) {
            ScrollView scroll=new ScrollView(this);
            scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(content,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));root.addView(scroll,frame);
        } else root.addView(content,frame);
        content.setPadding(dp(22),dp(10),dp(22),dp(16));
        return content;
    }
    private void top(LinearLayout l,String title) {
        LinearLayout r=stack(true);
        add(r,iconButton(Artwork.BACK,t("返回","Back"),this::back),dp(48),dp(48),0);
        TextView v=label(title,17,INK,true);v.setGravity(Gravity.CENTER);flex(r,v);
        space(r,48);
        add(l,r,MATCH_PARENT,WRAP_CONTENT,0);
    }
    private void foot(LinearLayout l,String copy,int margin){
        LinearLayout f=stack(true);f.setGravity(Gravity.CENTER);
        add(f,art(Artwork.LOCK,SUB),dp(15),dp(15),0);space(f,6);
        TextView v=label(copy,12,SUB,false);v.setGravity(Gravity.CENTER);
        add(f,v,WRAP_CONTENT,WRAP_CONTENT,0);add(l,f,MATCH_PARENT,WRAP_CONTENT,margin);
    }
    private void home() {
        if(link!=null) link.close();
        link=null;inside=false;chatting=false;settings=false;guestInvite=false;
        LinearLayout l=page(true);
        LinearLayout row=stack(true);
        ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.mark);
        mark.setBackground(shape(FOREST,12,0));
        add(row,mark,dp(37),dp(37),0);space(row,9);
        flex(row,label("NearTalk",21,INK,true));
        LinearLayout pill=stack(true);pill.setBackground(shape(LIGHT,20,0));pill.setPadding(dp(10),dp(6),dp(10),dp(6));
        View dot=new View(this);dot.setBackground(shape(TEAL,8,0));
        add(pill,dot,dp(7),dp(7),0);space(pill,6);add(pill,label(t("离线直连","Offline"),12,FOREST,true),WRAP_CONTENT,WRAP_CONTENT,0);
        add(row,pill,WRAP_CONTENT,WRAP_CONTENT,0);add(l,row,MATCH_PARENT,WRAP_CONTENT,9);
        flex(l,new Space(this));
        Artwork hero=art(Artwork.HERO,WHITE);hero.setBackground(shape(FOREST,26,0));hero.setClipToOutline(true);
        add(l,hero,MATCH_PARENT,dp(139),18);
        line(l,t("面对面聊天","Chat face to face"),27,INK,true,17);
        line(l,t("一人出示连接码，另一人用 NearTalk 扫码。","One person shows a code. The other scans it in NearTalk."),15,SUB,false,9);
        flex(l,new Space(this));
        LinearLayout langs=stack(true);
        langs.setPadding(dp(15),dp(14),dp(12),dp(14));
        add(langs,art(Artwork.LANGUAGE,SUB),dp(21),dp(21),0);space(langs,10);
        LinearLayout info=stack(false);info.setGravity(Gravity.START);
        add(info,label(t("语言与离线包","Languages & packs"),15,INK,true),MATCH_PARENT,WRAP_CONTENT,0);
        packSummary=add(info,label("",12,TEAL,false),MATCH_PARENT,WRAP_CONTENT,4);
        flex(langs,info);packStatus();
        TextView name=label(Wire.display(language),15,TEAL,true);name.setMaxWidth(dp(147));
        add(langs,name,WRAP_CONTENT,WRAP_CONTENT,0);space(langs,6);
        add(langs,art(Artwork.NEXT,TEAL),dp(17),dp(17),0);
        clickable(langs,WHITE,16,LINE,this::openSettings);add(l,langs,MATCH_PARENT,WRAP_CONTENT,16);
        add(l,action(t("出示连接码","Show my code"),Artwork.QR,true,()->start(true)),MATCH_PARENT,WRAP_CONTENT,18);
        add(l,action(t("扫一扫","Scan a code"),Artwork.SCAN,false,()->start(false)),MATCH_PARENT,WRAP_CONTENT,11);
        LinearLayout shortcuts=stack(true);
        flex(shortcuts,shortcut(t("同机互译","One phone"),Artwork.LANGUAGE,this::sharedPage));
        space(shortcuts,10);
        flex(shortcuts,shortcut(t("邀请访客","Invite guest"),Artwork.QR,this::visitors));
        add(l,shortcuts,MATCH_PARENT,WRAP_CONTENT,11);
        flex(l,new Space(this));
        foot(l,t("蓝牙直连 · 不保存聊天记录","Bluetooth chat · No saved history"),14);
        space(l,6);
    }
    private boolean guestInvite;
    private View shortcut(String caption,int icon,Runnable run) {
        LinearLayout row=stack(true);
        row.setMinimumHeight(dp(49));row.setGravity(Gravity.CENTER);
        row.setPadding(dp(6),dp(8),dp(6),dp(8));
        clickable(row,LIGHT,16,0,run);
        add(row,art(icon,TEAL),dp(19),dp(19),0);space(row,7);
        TextView title=label(caption,14,FOREST,true);title.setGravity(Gravity.CENTER);
        add(row,title,WRAP_CONTENT,WRAP_CONTENT,0);
        row.setContentDescription(caption);
        return row;
    }
    private void visitors(){
        inside=true;
        LinearLayout l=page(true);top(l,t("邀请访客","Invite a guest"));
        root.setKeepScreenOn(false);
        flex(l,new Space(this));
        ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.mark);
        mark.setBackground(shape(FOREST,18,0));add(l,mark,dp(66),dp(66),22);
        line(l,t("对方还没有 NearTalk？","No app on the other phone?"),23,INK,true,19);
        line(l,t("用相机或常用扫码工具打开网址。首次打开网页和下载安装包需要网络。",
                "Use the camera or a QR scanner. Opening the site or downloading the app needs internet."),14,SUB,false,12);
        add(l,action(t("免安装网页聊天","Chat in a browser"),Artwork.QR,true,()->start(true,true)),MATCH_PARENT,WRAP_CONTENT,27);
        line(l,t("访客用支持网页蓝牙的安卓浏览器连接并打字。本机可语音输入，负责双向翻译。",
                "Guests type in an Android browser with Web Bluetooth. This phone can dictate and translates both ways."),13,SUB,false,9);
        add(l,action(t("出示下载码","Show download code"),Artwork.QR,false,this::downloadCode),MATCH_PARENT,WRAP_CONTENT,25);
        line(l,t("分享安卓安装页。下载码不包含聊天密钥，可重复使用。",
                "A reusable Android download page. No chat key is included."),13,SUB,false,9);
        flex(l,new Space(this));
        add(l,shortcut(t("没有网络？用同机互译","Offline? Share this phone"),Artwork.LANGUAGE,this::sharedPage),MATCH_PARENT,WRAP_CONTENT,22);
    }
    private ImageView codeView(String value,String description) throws Exception {
        ImageView qr=new ImageView(this);
        qr.setContentDescription(description);
        qr.setBackground(shape(WHITE,24,LINE));
        qr.setPadding(dp(9),dp(9),dp(9),dp(9));qr.setAdjustViewBounds(true);
        qr.setImageBitmap(QrCamera.draw(value));
        return qr;
    }
    private void downloadCode(){
        LinearLayout l=page(true);top(l,t("下载 NearTalk","Download NearTalk"));flex(l,new Space(this));
        line(l,t("扫码获取安卓版","Get the Android app"),23,INK,true,14);
        line(l,t("用相机或扫码工具打开下载页，按提示选择安装包。","Scan with the camera or a QR reader, then choose an APK."),14,SUB,false,10);
        int size=Math.min(dp(306),getResources().getDisplayMetrics().widthPixels-dp(46));
        try {add(l,codeView(GuestLink.DOWNLOAD,t("安卓下载码","Android download code")),size,size,18);}
        catch(Exception e){line(l,t("二维码生成失败，可分享下方网址。","Use the link below."),15,WARN,true,10);}
        TextView address=line(l,GuestLink.DOWNLOAD,13,TEAL,false,14);
        address.setTextIsSelectable(true);
        line(l,t("两台安卓手机都能装同一个语音完整版。翻译包只需一台备齐，听写在各自手机上完成。","Use the same Voice APK on both phones. One can translate for both. Each phone handles its own dictation."),13,SUB,false,10);
        flex(l,new Space(this));
        add(l,action(t("分享下载链接","Share download link"),-1,true,()->{
            Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT,"NearTalk · Android\n"+GuestLink.DOWNLOAD);
            try{startActivity(Intent.createChooser(share,t("分享下载链接","Share download link")));}
            catch(ActivityNotFoundException e){Toast.makeText(this,t("可长按地址复制","Long press the URL to copy"),Toast.LENGTH_SHORT).show();}
        }),MATCH_PARENT,WRAP_CONTENT,20);
    }

    private final LinkedHashSet<String> trips=new LinkedHashSet<>();
    private final LinkedHashSet<String> editingTrips=new LinkedHashSet<>();
    private final LinkedHashMap<String,String[]> countries=new LinkedHashMap<>();
    private final Map<String,TextView> packLabels=new LinkedHashMap<>();
    private String editingLanguage;
    private OfflinePacks packs;
    private ModelPack opus;
    private OpusEngine opusEngine;
    private ProgressBar opusProgress;
    private TextView opusStatus,opusAction;
    private final Runnable opusListener=this::packStatus;
    private TextView packSummary, settingsStatus;
    private boolean settings,saveRequested,modelsChecked;
    private void loadSettings(){
        SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        Set<String> savedTrips=prefs.getStringSet("trips",Collections.emptySet());
        for(String tag:Wire.LANGS) if(savedTrips.contains(tag) && !Wire.model(tag).equals(Wire.model(language))) trips.add(tag);
        saveRequested=prefs.getBoolean("prepare",false);
        try(java.io.BufferedReader r=new java.io.BufferedReader(new java.io.InputStreamReader(getAssets().open("destinations.txt"),java.nio.charset.StandardCharsets.UTF_8))) {
            String row;
            while((row=r.readLine())!=null){
                String[] fields=row.split(" ");
                countries.put(fields[0],Arrays.copyOfRange(fields,1,fields.length));
            }
        } catch(java.io.IOException ignored){}
        opus=ModelPack.get(this,ModelFiles.Type.OPUS);
        opusEngine=new OpusEngine(this,opus);
        opus.watch(opusListener);
        packs=new OfflinePacks(this);
        packs.observe(this::packStatus);
        if(!prefs.getBoolean("configured",false)) openSettings();
        else home();
        packs.refresh(()->{
            modelsChecked=true;
            if(saveRequested)packs.prepare(selected(language,trips),false,false);
        });
    }
    private static LinkedHashSet<String> selected(String main,Collection<String> chosen) {
        LinkedHashSet<String> result=new LinkedHashSet<>();
        result.add(main);result.addAll(chosen);
        return result;
    }
    private String modelName(String tag){
        if(tag.equals("zh-Hans"))return t("简体中文","Chinese (简体)");
        if(tag.equals("zh-Hant"))return t("繁体中文","Chinese (繁體)");
        String localized=Locale.forLanguageTag(tag).getDisplayLanguage(zh?Locale.SIMPLIFIED_CHINESE:Locale.ENGLISH);
        String nativeName=Wire.display(tag);
        return localized.equalsIgnoreCase(nativeName)?nativeName:localized+" · "+nativeName;
    }
    private String stateText(String tag){
        return switch(packs.status(tag)){
            case BUILTIN->t("已内置","Built in");
            case READY->t("离线可用","Ready");
            case FETCHING->t("下载中…","Downloading…");
            case QUEUED->t("排队中","Queued");
            case WAITING->packs.waitsForWifi()?t("等待 Wi-Fi","Waiting for Wi-Fi"):t("等待网络","Waiting for network");
            case REMOVING->t("删除中…","Deleting…");
            case FAILED->t("失败，请重试","Retry needed");
            case MISSING->t("未下载","Not installed");
        };
    }
    private void opusCard(LinearLayout panel) {
        LinearLayout box=stack(true);
        box.setPadding(dp(14),dp(13),dp(12),dp(13));
        LinearLayout copy=stack(false);
        copy.setGravity(Gravity.START);
        add(copy,label(t("中英高质量翻译 · OPUS-MT","English–Chinese · OPUS-MT"),15,FOREST,true),MATCH_PARENT,WRAP_CONTENT,0);
        opusStatus=add(copy,label("",13,SUB,false),MATCH_PARENT,WRAP_CONTENT,6);
        opusProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        opusProgress.setMax(100);
        add(copy,opusProgress,MATCH_PARENT,dp(6),7);
        flex(box,copy);space(box,10);
        opusAction=label("",14,TEAL,true);
        add(box,opusAction,WRAP_CONTENT,WRAP_CONTENT,0);
        clickable(box,LIGHT,17,0,this::manageOpus);
        add(panel,box,MATCH_PARENT,WRAP_CONTENT,15);
    }
    private String opusInfo(){
        return switch(opus.state()) {
            case CHECKING->t("正在校验中英离线包…","Checking the offline pack…");
            case PREPARING->(opus.bundled()?t("正在从安装包准备 ","Preparing offline "):t("正在下载 ","Downloading "))+opus.progress()+"%";
            case READY->t("已启用 · 简体中文与英语双向离线可用","On · Offline both ways with Simplified Chinese");
            case DISABLED->t("已安装 · 优先使用标准翻译","Installed · Using standard translation");
            case REMOVING->t("正在清理离线包…","Removing files…");
            case ABSENT->opus.bundled()?t("可离线恢复 · 约 218 MiB","Restore offline · 218 MiB"):t("选装 · 仅一台需要下载约 226 MB","Optional · 226 MB on just one phone");
            case SPACE->t("空间不足，建议预留 300 MB","Free at least 300 MB and retry");
            case OFFLINE->t("网络已变化，联网后重试","Network changed. Reconnect and retry.");
            case CANCELLED->t("已暂停 · 保留已验证文件","Paused · Verified files kept");
            case FAILED->t("未就绪，检查网络和空间后重试","Not ready. Check connection and storage.");
        };
    }
    private void manageOpus(){
        if(opus.busy()){
            if(opus.state()==ModelPack.State.PREPARING)opus.stop();
            return;
        }
        boolean installed=opus.ready() || opus.state()==ModelPack.State.DISABLED;
        boolean metered=!opus.bundled() && !packs.onWifi();
        String description=t("支持简体中文与英语。四候选解码会多占一些内存和时间。只需一台启用，对话仍通过蓝牙传输。译文可能出错，请核对金额和原文。",
                "English and Simplified Chinese. Four-candidate decoding needs more memory and time. Only one phone needs the pack. Messages still use Bluetooth. Check amounts and originals.");
        AlertDialog.Builder sheet=new AlertDialog.Builder(this).setTitle(t("中英高质量翻译","OPUS-MT offline translation"));
        if(installed){
            sheet.setPositiveButton(opus.ready()?t("停用","Turn off"):t("启用","Turn on"),(d,w)->opus.enable(!opus.ready()));
        }else{
            if(opus.bundled()) description+="\n\n"+t("从安装包离线解压，约占 218 MiB。","Restore 218 MiB from this APK without internet.");
            else description+="\n\n"+t("从 Hugging Face 下载约 226 MB。保留应用在前台。下载成功后自动启用。",
                    "Download about 226 MB from Hugging Face. Keep the app open. Enables automatically after verification.");
            if(!installed && metered)description+="\n"+t("当前网络可能计费。","Your network might be metered.");
            sheet.setPositiveButton(opus.bundled()?t("恢复","Restore"):(metered?t("允许流量下载","Use mobile data"):t("下载并启用","Download")),
                    (d,w)->opus.prepare(metered));
        }
        if(opus.hasFiles())sheet.setNeutralButton(t("删除文件","Remove files"),(d,w)->
                dialog=new AlertDialog.Builder(this).setTitle(t("删除 OPUS-MT 离线包？","Remove the OPUS-MT files?"))
                    .setMessage(t("标准语言包不受影响。","Standard language packs are unaffected."))
                    .setPositiveButton(t("删除","Remove"),(q,v)->{opusEngine.release();opus.erase();})
                    .setNegativeButton(t("取消","Cancel"),null).show());
        dialog=sheet.setMessage(description).setNegativeButton(t("关闭","Close"),null).show();
    }
    private void updateOpusCard(){
        if(opusStatus==null)return;
        opusStatus.setText(opusInfo());
        opusAction.setText(switch(opus.state()){
            case PREPARING->t("暂停","Pause");
            case CHECKING, REMOVING->"";
            case READY->t("管理","Manage");
            case DISABLED->t("启用","Turn on");
            default->opus.bundled()?t("恢复","Restore"):t("下载","Download");
        });
        opusProgress.setVisibility(opus.state()==ModelPack.State.PREPARING?View.VISIBLE:View.GONE);
        opusProgress.setProgress(opus.progress());
    }
    private void packStatus(){
        updateOpusCard();
        if(shared!=null)shared.refresh();
        if(packSummary!=null){
            int ready=0,total=0;
            boolean failed=false, waiting=false;
            Set<String> counted=new HashSet<>();
            for(String tag:selected(language,trips)){
                if(!counted.add(Wire.model(tag)))continue;
                total++;if(packs.ready(tag))ready++;
                if(packs.status(tag)==OfflinePacks.Status.FAILED)failed=true;
                if(packs.status(tag)==OfflinePacks.Status.WAITING)waiting=true;
            }
            String copy;
            if(!modelsChecked)copy=t("正在检查离线包…","Checking packs…");
            else if(ready==total && total==1 && language.equals("en")) copy=t("英语已内置 · 添加语言","English built in · Add packs");
            else if(ready==total && total==1)copy=t("本机语言和英语已就绪","Your language + English ready");
            else if(ready==total)copy=t("离线可用 · "+ready+" 种语言",ready+" ready for offline use");
            else if(failed)copy=t("下载失败 · 查看详情","Download failed · Details");
            else if(waiting)copy=(packs.waitsForWifi()?t("等待 Wi-Fi","Waiting for Wi-Fi"):t("等待网络","Waiting for network"))+" · "+ready+"/"+total;
            else if(saveRequested)copy=t("下载中 · "+ready+"/"+total,"Downloading · "+ready+"/"+total);
            else copy=t("设置离线翻译","Set up offline translation");
            if(opus.ready() && (language.equals("en") || language.equals("zh-Hans"))){
                String active=t("中英 OPUS-MT 已启用","OPUS-MT · EN–ZH ready");
                copy=trips.stream().allMatch(tag->Conversation.opusPair(language,tag))?active:active+"\n"+copy;
            }else if(opus.busy() || opus.state()==ModelPack.State.FAILED) copy="OPUS-MT · "+opusInfo();
            packSummary.setText(copy);
            packSummary.setTextColor(failed?WARN:TEAL);
        }
        for(Map.Entry<String,TextView> row:packLabels.entrySet()) {
            row.getValue().setText(stateText(row.getKey()));
            row.getValue().setTextColor(packs.status(row.getKey())==OfflinePacks.Status.FAILED?WARN:TEAL);
        }
        if(settingsStatus!=null) {
            int n=missing();
            String estimate=t("待下载 "+n+" 个标准包，约 "+(n*30)+" MB。默认用 Wi-Fi。","Standard · "+(n*30)+" MB for "+n+(n==1?" pack.":" packs.")+" Wi-Fi by default.");
            boolean failure=false;
            for(String tag:selected(editingLanguage,editingTrips)) if(packs.status(tag)==OfflinePacks.Status.FAILED)failure=true;
            if(failure) estimate=t("下载失败。请检查网络和存储空间后，点下方按钮重试。","Check internet access and storage, then tap below to retry.");
            if(opus.ready() && n>0 && (editingLanguage.equals("en") || editingLanguage.equals("zh-Hans"))
                    && editingTrips.stream().allMatch(tag->Conversation.opusPair(editingLanguage,tag))) {
                estimate=t("中英 OPUS-MT 已就绪。只用它可选“保存语言，暂不下载”。",
                        "OPUS-MT is ready. You can skip the optional standard packs.");
                failure=false;
            }
            settingsStatus.setTextColor(failure?WARN:SUB);
            settingsStatus.setText(!modelsChecked?t("检查离线包…","Checking packs…"):n>0?estimate:t("所选标准语言包已就绪。","Standard packs ready."));
        }
    }
    private int missing(){
        Set<String> needed=new HashSet<>();
        for(String tag:selected(editingLanguage,editingTrips))if(!packs.ready(tag))needed.add(Wire.model(tag));
        return needed.size();
    }
    private void openSettings() {
        editingLanguage=language;editingTrips.clear();editingTrips.addAll(trips);
        languagePage();
    }
    private LinearLayout languageRow(String tag,boolean preferred){
        LinearLayout row=stack(true);
        row.setPadding(dp(14),dp(9),dp(6),dp(9));row.setMinimumHeight(dp(60));
        LinearLayout text=stack(false);text.setGravity(Gravity.START);
        add(text,label(modelName(tag),16,INK,true),MATCH_PARENT,WRAP_CONTENT,0);
        TextView state=label(stateText(tag),12,TEAL,false);
        packLabels.put(tag,state);add(text,state,MATCH_PARENT,WRAP_CONTENT,4);flex(row,text);
        if(preferred){
            add(row,art(Artwork.NEXT,TEAL),dp(21),dp(21),0);space(row,10);
            clickable(row,WHITE,16,LINE,()->pick(false));
        }else{
            add(row,iconButton(Artwork.CLOSE,t("取消选择 ","Remove ")+Wire.display(tag),()->{
                editingTrips.remove(tag);languagePage();
            }),dp(44),dp(44),0);
            row.setBackground(shape(WHITE,16,LINE));
        }
        return row;
    }
    private void languagePage(){
        settings=true;inside=true;
        LinearLayout l=page(false);root.setKeepScreenOn(false);
        top(l,t("语言与离线包","Languages & packs"));
        ScrollView list=new ScrollView(this);
        LinearLayout panel=stack(false);panel.setPadding(0,0,0,dp(8));
        list.addView(panel,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));flex(l,list);
        add(panel,label(t("我的惯用语言","My language"),18,INK,true),MATCH_PARENT,WRAP_CONTENT,15);
        add(panel,languageRow(editingLanguage,true),MATCH_PARENT,WRAP_CONTENT,9);
        opusCard(panel);
        add(panel,voice.settingsCard(()->editingLanguage),MATCH_PARENT,WRAP_CONTENT,5);
        add(panel,label(t("出行时可能用到","Travel languages"),18,INK,true),MATCH_PARENT,WRAP_CONTENT,20);
        add(panel,label(t("可多选。翻译包只需一台备齐。语音输入由每台手机各自处理。","One phone can translate for both. Each phone handles its own dictation."),13,SUB,false),MATCH_PARENT,WRAP_CONTENT,7);
        for(String tag:editingTrips)add(panel,languageRow(tag,false),MATCH_PARENT,WRAP_CONTENT,9);
        add(panel,action(t("按目的地推荐","Choose a destination"),Artwork.LANGUAGE,false,()->pick(true)),MATCH_PARENT,WRAP_CONTENT,12);
        TextView extra=line(panel,t("＋  直接选择语言","＋  Choose languages"),15,TEAL,true,4);
        extra.setMinimumHeight(dp(45));extra.setOnClickListener(v->multi(t("出行语言","Travel languages"),Wire.LANGS,false));
        TextView notes=label(t("标准翻译的中文繁简共用模型，译文可能使用简体。翻译在设备上完成，下载与 SDK 统计需要联网。","Standard packs share a Chinese model. Chinese output may be simplified. Translation is local. Downloads and SDK metrics use the network."),12,SUB,false);
        add(panel,notes,MATCH_PARENT,WRAP_CONTENT,7);
        LinearLayout tools=stack(true);
        TextView local=label(t("管理已下载","Manage packs"),13,TEAL,true);
        TextView about=label(t("翻译说明","About translation"),13,TEAL,true);
        local.setMinHeight(dp(44));about.setMinHeight(dp(44));local.setGravity(Gravity.CENTER);about.setGravity(Gravity.CENTER);
        local.setOnClickListener(v->installed());about.setOnClickListener(v->aboutTranslation());
        flex(tools,local);flex(tools,about);add(panel,tools,MATCH_PARENT,WRAP_CONTENT,4);
        settingsStatus=line(l,"",13,SUB,false,9);
        add(l,action(t("保存并准备标准包","Save & prepare standard packs"),Artwork.CHECK,true,this::saveLanguages),MATCH_PARENT,WRAP_CONTENT,10);
        TextView skip=line(l,t("保存语言，暂不下载","Continue without downloading"),14,TEAL,false,3);
        skip.setMinimumHeight(dp(42));skip.setOnClickListener(v->persist(false,false));
        packStatus();
    }
    private void saveLanguages(){
        if(missing()>0 && !packs.onWifi() && packs.online()){
            dialog=new AlertDialog.Builder(this).setTitle(t("当前网络可能计费","No unmetered Wi-Fi"))
                    .setMessage(t("本次下载约使用 "+30*missing()+" MB 流量。","These packs may use about "+30*missing()+" MB of data."))
                    .setPositiveButton(t("允许本次使用流量","Use mobile data"),(d,w)->persist(true,true))
                    .setNegativeButton(t("等 Wi-Fi","Wait for Wi-Fi"),(d,w)->persist(true,false)).show();
        }else persist(true,false);
    }
    private void persist(boolean download,boolean cellular){
        language=editingLanguage;trips.clear();trips.addAll(editingTrips);
        saveRequested=download;
        getPreferences(MODE_PRIVATE).edit().putString("language",language).putStringSet("trips",new LinkedHashSet<>(trips))
                .putBoolean("configured",true).putBoolean("prepare",download).apply();
        home();
        packs.prepare(download?selected(language,trips):Collections.emptyList(),cellular,true);
    }
    private void pick(boolean byCountry){pick(byCountry,-1);}
    private void pick(boolean byCountry,int side){
        List<String> options=new ArrayList<>();
        if(byCountry)options.addAll(countries.keySet());else options.addAll(Arrays.asList(Wire.LANGS));
        Map<String,String> display=new LinkedHashMap<>(),search=new HashMap<>();
        for(String key:options) {
            Locale region=byCountry?new Locale("",key):Locale.forLanguageTag(key);
            String name=byCountry?region.getDisplayCountry(zh?Locale.SIMPLIFIED_CHINESE:Locale.ENGLISH):modelName(key);
            display.put(key,name);
            search.put(key,(key+" "+name+" "+(byCountry?region.getDisplayCountry(Locale.ENGLISH)+" "+region.getDisplayCountry(Locale.SIMPLIFIED_CHINESE):region.getDisplayLanguage(Locale.ENGLISH)+" "+region.getDisplayLanguage(Locale.SIMPLIFIED_CHINESE))).toLowerCase(Locale.ROOT));
        }
        if(byCountry){
            java.text.Collator order=java.text.Collator.getInstance(zh?Locale.SIMPLIFIED_CHINESE:Locale.ENGLISH);
            options.sort((x,y)->order.compare(display.get(x),display.get(y)));
        }
        List<String> shown=new ArrayList<>(options);
        LinearLayout container=stack(false);
        EditText field=new EditText(this);field.setHint(byCountry?t("搜索国家或地区","Find a country or region"):t("搜索语言","Search languages"));
        field.setSingleLine();field.setTextSize(16);field.setPadding(dp(22),dp(12),dp(22),dp(12));
        add(container,field,MATCH_PARENT,WRAP_CONTENT,10);
        ListView list=new ListView(this);
        ArrayAdapter<String> items=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,new ArrayList<>());
        for(String key:shown)items.add(display.get(key));
        list.setAdapter(items);add(container,list,MATCH_PARENT,dp(330),0);
        field.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void afterTextChanged(android.text.Editable text){}
            public void onTextChanged(CharSequence value,int start,int before,int count){
                String query=value.toString().toLowerCase(Locale.ROOT).trim();
                shown.clear();items.setNotifyOnChange(false);items.clear();
                for(String key:options) if(search.get(key).contains(query)){shown.add(key);items.add(display.get(key));}
                items.notifyDataSetChanged();
            }
        });
        dialog=new AlertDialog.Builder(this).setTitle(byCountry?t("选择目的地","Destination"):side<0?t("我的惯用语言","My language"):t("选择语言","Choose a language"))
                .setView(container).setNegativeButton(t("取消","Cancel"),null).show();
        list.setOnItemClickListener((v,row,index,id)->{
            String key=shown.get(index);dialog.dismiss();
            if(side>=0 && shared!=null)shared.choose(side,key);
            else if(byCountry) destination(key,display.get(key));
            else{editingLanguage=key;editingTrips.removeIf(tag->Wire.model(tag).equals(Wire.model(key)));languagePage();}
        });
    }
    private TravelPhrases readBook() throws java.io.IOException {
        try(java.io.InputStream general=getAssets().open("travel.tsv");
            java.io.InputStream extra=getAssets().open("phrase-only.tsv")){
            return new TravelPhrases(general,extra);
        }
    }
    private void destination(String key,String name){
        String[] choices=countries.get(key);
        try{
            TravelPhrases book=readBook();
            String local=book.forRegion(key);
            if(local!=null){
                String display=Locale.forLanguageTag(local).getDisplayLanguage(zh?Locale.SIMPLIFIED_CHINESE:Locale.ENGLISH);
                dialog=new AlertDialog.Builder(this).setTitle(name)
                        .setMessage(display+" · "+book.name(local)+"\n"+t("本应用仅提供这门语言的固定短句，暂不支持自由输入翻译。",
                                "Fixed phrases are available for this language. Free text translation is unavailable."))
                        .setPositiveButton(t("查看短句","Phrases"),(d,w)->new PhraseSheet(book,editingLanguage,local).open())
                        .setNeutralButton(t("其他语言","Other languages"),(d,w)->{
                            if(choices.length==0)multi(t("出行语言","Travel languages"),Wire.LANGS,false);
                            else multi(name,choices,true);
                        }).setNegativeButton(t("取消","Cancel"),null).show();
                return;
            }
        }catch(java.io.IOException ignored){}
        multi(name,choices,true);
    }
    private void multi(String title,String[] candidates,boolean suggest){
        List<String> options=new ArrayList<>();
        if(candidates!=null)for(String tag:candidates)
            if(Arrays.asList(Wire.LANGS).contains(tag) && !Wire.model(tag).equals(Wire.model(editingLanguage)))options.add(tag);
        if(options.isEmpty()){
            dialog=new AlertDialog.Builder(this).setTitle(title).setMessage(t("没有额外的推荐语言。你可以直接从列表选择。","No additional suggestions. Choose languages manually."))
                    .setPositiveButton(t("选择语言","Languages"),(d,w)->multi(t("出行语言","Travel languages"),Wire.LANGS,false))
                    .setNegativeButton(t("取消","Cancel"),null).show();return;
        }
        String[] names=new String[options.size()];boolean[] checks=new boolean[names.length];
        for(int j=0;j<names.length;j++){String tag=options.get(j);names[j]=modelName(tag);checks[j]=suggest || editingTrips.contains(tag);}
        dialog=new AlertDialog.Builder(this).setTitle(title).setMultiChoiceItems(names,checks,(d,n,set)->checks[n]=set)
                .setPositiveButton(t("确定","Done"),(d,w)->{
                    for(int j=0;j<checks.length;j++){if(checks[j])editingTrips.add(options.get(j));else editingTrips.remove(options.get(j));}
                    languagePage();
                }).setNegativeButton(t("取消","Cancel"),null).show();
    }
    private void installed(){
        List<String> tags=packs.localTags();
        String[] names=new String[tags.size()];
        for(int i=0;i<tags.size();i++)names[i]=modelName(tags.get(i));
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(t("清理已下载的语言包","Remove downloaded packs"));
        if(tags.isEmpty())b.setMessage(t("暂无可删除的语言包。英语已内置。","No packs to remove. English is built in."));
        else b.setItems(names,(d,index)->{
            String tag=tags.get(index);
            dialog=new AlertDialog.Builder(this).setTitle(t("删除 ","Remove ")+names[index]+"?")
                    .setMessage(t("离线翻译将暂时不可用。再次保存所选语言可以重新下载。","This affects offline translation. Save your choices again to download another copy."))
                    .setNegativeButton(t("取消","Cancel"),null)
                    .setPositiveButton(t("删除","Remove"),(a,w)->packs.delete(tag,()->{
                        saveRequested=false;getPreferences(MODE_PRIVATE).edit().putBoolean("prepare",false).apply();
                        if(settings)languagePage();
                    },()->Toast.makeText(this,t("删除失败","Unable to delete"),Toast.LENGTH_SHORT).show())).show();
        });
        dialog=b.setNegativeButton(t("关闭","Close"),null).show();
    }
    private void aboutTranslation(){
        String copy=t("中英高质量翻译由 Helsinki-NLP 的 OPUS-MT 提供。标准翻译由 Google Translate 提供。译文可能出错，非英语语言之间的翻译可能经英语中转。请核对原文。聊天文字不会发送至翻译服务器。","English–Chinese translations can use Helsinki-NLP OPUS-MT. Standard translations by Google Translate can be incorrect. Translation between non-English languages may use English as an intermediate. Check the original. Chat text stays on the two phones.");
        String disclaimer=t("Google 不对译文的准确性、可靠性、适销性、特定用途适用性或不侵权作任何明示或默示保证。","Google makes no express or implied warranties of accuracy, reliability, merchantability, suitability, or non-infringement for translated text.");
        TextView content=label(copy+"\n\n"+disclaimer+"\n\nhttps://cloud.google.com/translate\n\nhttps://cloud.google.com/translate/attribution#disclaimer\n\nhttps://developers.google.com/ml-kit/terms",15,INK,false);
        try(java.io.BufferedReader source=new java.io.BufferedReader(new java.io.InputStreamReader(
                getAssets().open("OPUS-NOTICES.txt"),java.nio.charset.StandardCharsets.UTF_8))){
            StringBuilder details=new StringBuilder(content.getText());
            details.append("\n\n");
            String line;while((line=source.readLine())!=null)details.append(line).append('\n');
            content.setText(details.toString());
        }catch(java.io.IOException ignored){}
        content.setTextColor(new TextView(this).getCurrentTextColor());
        content.setPadding(dp(24),dp(16),dp(24),dp(10));
        android.text.util.Linkify.addLinks(content,android.text.util.Linkify.WEB_URLS);
        ScrollView scroll=new ScrollView(this);scroll.addView(content);
        dialog=new AlertDialog.Builder(this).setTitle(t("翻译说明","About translation"))
            .setView(scroll).setPositiveButton(t("知道了","OK"),null).show();
    }
    private String[] required(){
        List<String> p=new ArrayList<>();
        if(Build.VERSION.SDK_INT>=31) {
            p.add(Manifest.permission.BLUETOOTH_CONNECT);
            p.add(host?Manifest.permission.BLUETOOTH_ADVERTISE:Manifest.permission.BLUETOOTH_SCAN);
        } else if(!host) p.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if(!host) p.add(Manifest.permission.CAMERA);
        return p.toArray(new String[0]);
    }
    private void start(boolean asHost){start(asHost,false);}
    private void start(boolean asHost,boolean guest) {
        if(asking) return;
        guestInvite=asHost && guest;
        host=asHost;
        prepare();
    }
    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("MissingPermission")
    private void prepare() {
        ArrayList<String> missing=new ArrayList<>();
        for(String p:required()) if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED) missing.add(p);
        if(!missing.isEmpty()){
            asking=true;
            permissions.launch(missing.toArray(new String[0]));return;
        }
        BluetoothManager m=getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter=m==null?null:m.getAdapter();
        if(adapter==null){ended(BleLink.Problem.NO_BLE,0);return;}
        try {
            if(!adapter.isEnabled()) {
                asking=true;enable.launch(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));return;
            }
            if(!host && Build.VERSION.SDK_INT<31){
                LocationManager lm=getSystemService(LocationManager.class);
                if(lm!=null && !androidx.core.location.LocationManagerCompat.isLocationEnabled(lm)) {
                    ended(BleLink.Problem.LOCATION,0);return;
                }
            }
            inside=true;
            link=new BleLink(this,this,host,language);
            if(!host) scanning();
            if(link!=null)link.begin();
        }catch(SecurityException ex){asking=false;ended(BleLink.Problem.PERMISSION,0);}
        catch(ActivityNotFoundException ex){asking=false;ended(BleLink.Problem.OFF,0);}
    }
    @Override public void invite(String code){
        LinearLayout l=page(true);
        top(l,guestInvite?t("邀请访客","Invite a guest"):t("出示连接码","Show my code"));
        flex(l,new Space(this));
        line(l,guestInvite?t("用相机扫码打开网页","Scan with the camera"):t("请对方扫一扫","Ready to scan"),24,INK,true,15);
        line(l,guestInvite?t("用安卓浏览器打开链接，选择语言，再点连接并确认蓝牙设备。","Open in an Android browser. Choose a language, tap Connect and select the Bluetooth device."):
                t("让对方打开 NearTalk，点击「扫一扫」。","Ask the other person to tap Scan a code."),15,SUB,false,9);
        ImageView qr;
        try {qr=codeView(guestInvite?GuestLink.invitation(code):code,t("一次性连接码","One-time connection code"));}
        catch(Exception ex){ended(BleLink.Problem.GATT,0);return;}
        int size=Math.min(dp(312),getResources().getDisplayMetrics().widthPixels-dp(46));
        add(l,qr,size,size,24);
        TextView count=line(l,"",15,TEAL,true,19);
        long token=page,until=SystemClock.elapsedRealtime()+90000;
        main.post(new Runnable() {
            public void run() {
                if(page!=token) return;
                long seconds=Math.max(0,(until-SystemClock.elapsedRealtime()+999)/1000);
                count.setText(t("等待扫码  ·  "+seconds+" 秒","Waiting  ·  "+seconds+" s"));
                if(seconds>0) main.postDelayed(this,500);
            }
        });
        line(l,guestInvite?t("仅供当面使用。链接含临时密钥，请使用可信扫码工具，切勿转发。","The link contains a private key. Use a trusted scanner and never forward it."):
                t("只给眼前的人看，切勿转发二维码。","Keep this code private. Never forward it."),13,SUB,false,10);
        if(guestInvite)line(l,t("网页不支持蓝牙时，可返回首页用「同机互译」。","No Web Bluetooth? Use One phone on the home screen."),13,TEAL,true,9);
        flex(l,new Space(this));
        add(l,action(t("取消","Cancel"),-1,false,this::back),MATCH_PARENT,WRAP_CONTENT,22);
    }
    private void scanning(){
        LinearLayout l=page(true);top(l,t("扫一扫","Scan a code"));flex(l,new Space(this));
        line(l,t("对准对方的连接码","Scan their NearTalk code"),23,INK,true,18);
        FrameLayout card=new FrameLayout(this);
        card.setBackground(shape(INK,24,0));card.setClipToOutline(true);
        PreviewView preview=new PreviewView(this);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        card.addView(preview,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        card.addView(art(Artwork.GUIDE,0xffc5ff9d),new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        int size=Math.min(dp(350),getResources().getDisplayMetrics().widthPixels-dp(46));
        add(l,card,size,size,22);
        scanHint=line(l,t("正在寻找附近的连接码…","Looking for a nearby code…"),15,TEAL,true,19);
        line(l,t("轻点画面可以重新对焦。","Tap the preview to refocus."),13,SUB,false,10);
        flex(l,new Space(this));
        add(l,action(t("取消","Cancel"),-1,false,this::back),MATCH_PARENT,WRAP_CONTENT,22);
        camera=new QrCamera(this,this::decoded);
        try{camera.start(preview,()->ended(BleLink.Problem.CAMERA,0));}
        catch(RuntimeException ex){ended(BleLink.Problem.CAMERA,0);}
    }
    private void decoded(String raw) {
        if(camera==null || link==null) return;
        Wire.Invitation invitation=GuestLink.parse(raw);
        if(invitation==null) {
            long time=SystemClock.elapsedRealtime();
            if(time-lastForeign>2000 && scanHint!=null){
                lastForeign=time;scanHint.setText(raw.startsWith("NT1:")?
                        t("请两台手机都升级到 0.3.0。","Update both phones to 0.3.0."):t("请扫描 NearTalk 生成的连接码","Use a code created in NearTalk"));
            }
            return;
        }
        link.found(invitation);
    }
    @Override public void stage(BleLink.Stage s){
        if(heading==null){
            LinearLayout l=page(true);top(l,t("蓝牙直连","Bluetooth connection"));flex(l,new Space(this));
            ProgressBar spinner=new ProgressBar(this);add(l,spinner,dp(44),dp(44),28);
            heading=line(l,"",24,INK,true,25);
            detail=line(l,t("请保持两台手机靠近，停留在此页面。","Keep both phones close and NearTalk open."),15,SUB,false,12);
            flex(l,new Space(this));
            add(l,action(t("取消","Cancel"),-1,false,this::home),MATCH_PARENT,WRAP_CONTENT,24);
        }
        heading.setText(switch(s) {
            case START->t("正在生成连接码","Creating a code");
            case LOOK->t("正在寻找对方","Finding the other phone");
            case CONNECT->t("正在建立连接","Connecting");
            case DISCOVER ->t("正在查找服务","Finding the chat service");
            case SUBSCRIBE ->t("正在开启双向通信","Opening both directions");
            case VERIFY ->t("正在验证连接","Checking the connection");
            case CLOSING ->t("正在结束会话","Closing the chat");
            default ->t("请稍候","Please wait");
        });
        long token=page;
        main.postDelayed(()->{
            if(token==page && detail!=null) detail.setText(t("等待时间较长。若连接失败，请重新出码，或交换扫码角色。","Taking longer than usual. Try a new code or swap roles if this fails."));
        },5000);
    }
    @Override public void ready(String peer,long ms,boolean asHost) {
        chatting=true;peerLanguage=peer;
        matchingLanguages=Wire.model(language).equals(Wire.model(peer));
        LinearLayout l=page(false);
        LinearLayout h=stack(true);
        View dot=new View(this);dot.setBackground(shape(0xff238451,12,0));add(h,dot,dp(9),dp(9),0);space(h,9);
        flex(h,label(t("已连接","Connected"),21,INK,true));
        add(h,voice.options(()->new String[]{language}),dp(75),dp(44),0);space(h,4);
        TextView leave=label(t("结束","End"),15,TEAL,true);leave.setGravity(Gravity.CENTER);
        clickable(leave,WHITE,16,LINE,this::back);
        add(h,leave,dp(72),dp(44),0);add(l,h,MATCH_PARENT,WRAP_CONTENT,3);
        LinearLayout status=stack(false);status.setBackground(shape(LIGHT,16,0));status.setPadding(dp(10),dp(11),dp(10),dp(11));
        line(status,t("我用 ","Me · ")+Wire.display(language)+t("   /   对方用 ","    /    Peer · ")+Wire.display(peer),15,FOREST,true,0);
        String speed=asHost?t("双向验证 ","Handshake "):t("扫码后连接 ","Scan to chat ");
        String role=switch(link.node()){
            case LOCAL->t("本机负责双向翻译","This phone translates both ways");
            case PEER->t("对方负责双向翻译","Peer translates both ways");
            case NONE->matchingLanguages?t("相同语言 · 直接聊天","Same language"):t("缺少离线包 · 仅传原文","Missing packs · Originals only");
        };
        if(link.prefersOpus())role+=" · OPUS-MT";
        else if(link.legacy())role+=t(" · 旧版连接"," · Legacy");
        line(status,role,14,link.node()==Conversation.Node.NONE&&!matchingLanguages?WARN:TEAL,true,5);
        line(status,speed+ms+" ms"+(link.hasBackup()?t(" · 有备用翻译"," · Backup ready"):""),12,SUB,false,4);
        add(l,status,MATCH_PARENT,WRAP_CONTENT,13);
        chatScroll=new ScrollView(this);chatScroll.setVerticalScrollBarEnabled(false);
        thread=stack(false);thread.setPadding(0,dp(6),0,dp(10));
        chatScroll.addView(thread,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        flex(l,chatScroll);
        foot(thread,t("端到端加密 · 退出后清空","Encrypted · Cleared on exit"),12);
        chatScroll.addOnLayoutChangeListener((v,a,b,c,d,e,f,g,old)->{if(d!=old) bottom();});
        LinearLayout actions=stack(true);
        flex(actions,voice.key(false,true,()->language,()->{
            if(link!=null && link.canSend())return true;
            Toast.makeText(this,t("请等待上一条消息送达。","Please wait for delivery."),Toast.LENGTH_SHORT).show();
            return false;
        },text->sendMessage(text,false)));
        space(actions,8);
        LinearLayout quick=stack(true);quick.setPadding(dp(7),dp(7),dp(7),dp(7));
        quick.setGravity(Gravity.CENTER);quick.setMinimumHeight(dp(50));
        add(quick,art(Artwork.CHECK,TEAL),dp(17),dp(17),0);space(quick,5);
        TextView test=label(t("发送测试消息","Send test message"),13,TEAL,true);
        test.setGravity(Gravity.CENTER);add(quick,test,WRAP_CONTENT,WRAP_CONTENT,0);
        clickable(quick,WHITE,17,LINE,()->sendMessage(Wire.example(language),false));
        probe=quick;flex(actions,probe);add(l,actions,MATCH_PARENT,WRAP_CONTENT,6);
        LinearLayout compose=stack(true);
        input=messageInput(t("输入消息","Message"));
        input.setOnEditorActionListener((v,action,e)->{if(action==EditorInfo.IME_ACTION_SEND){submit();return true;}return false;});
        voice.bind(input,this::updateControls);
        flex(compose,voice.wrap(input));space(compose,10);
        FrameLayout sendButton=new FrameLayout(this);
        sendButton.setContentDescription(t("发送","Send"));
        sendButton.addView(art(Artwork.SEND,WHITE),new FrameLayout.LayoutParams(dp(25),dp(25),Gravity.CENTER));
        clickable(sendButton,TEAL,25,0,this::submit);
        send=sendButton;add(compose,send,dp(50),dp(50),0);
        add(l,compose,MATCH_PARENT,WRAP_CONTENT,9);
        updateControls();
    }
    private EditText messageInput(String hint){
        EditText input=new EditText(this);
        input.setHint(hint);input.setHintTextColor(0xff647a71);
        input.setBackground(shape(WHITE,20,LINE));input.setTextColor(INK);input.setTextSize(16);
        input.setPadding(dp(15),dp(12),dp(12),dp(12));input.setMinHeight(dp(50));input.setMaxLines(3);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        return input;
    }
    /** A local display. Its language selectors, text and rotation never affect the conversation. */
    private final class PhraseSheet {
        final TravelPhrases book;
        final String[] pair;
        final LinearLayout body=stack(false), picker=stack(true), list=stack(false);
        final TextView[] buttons=new TextView[2];
        final ScrollView scroll=new ScrollView(MainActivity.this);
        int selected=-1,position;
        PhraseSheet(TravelPhrases book,String a,String b){
            this.book=book;
            pair=book.initial(a,b);
        }
        void open(){
            body.setBackgroundColor(PAPER);
            body.setPadding(dp(14),dp(14),dp(14),dp(4));
            body.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            line(body,t("旅行短句","Travel phrases"),20,INK,true,0);
            line(body,t("试用 · 点选放大 · 无需语言包 · 不会发送","Beta · Tap to enlarge · No packs or sending"),13,SUB,false,5);
            add(body,picker,MATCH_PARENT,WRAP_CONTENT,12);
            for(int i=0;i<2;i++){
                int side=i;
                TextView v=buttons[i]=chip("",()->choose(side));
                flex(picker,v);
                if(i==0){
                    TextView swap=chip("⇄",()->set(0,pair[1]));
                    swap.setContentDescription(t("交换语言","Swap languages"));
                    swap.setTextSize(21);swap.setBackgroundColor(Color.TRANSPARENT);
                    add(picker,swap,dp(44),WRAP_CONTENT,0);
                }
            }
            scroll.addView(list,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
            int size=Math.min(dp(412),Math.max(dp(128),root.getHeight()-dp(294)));
            add(body,scroll,MATCH_PARENT,size,9);
            showList();
            dialog=new AlertDialog.Builder(MainActivity.this)
                    .setView(body).setPositiveButton(t("关闭","Close"),null).create();
            dialog.setOnKeyListener((d,key,event)->{
                if(key!=KeyEvent.KEYCODE_BACK || selected<0)return false;
                if(event.getAction()==KeyEvent.ACTION_UP)showList();
                return true;
            });
            dialog.show();
        }
        TextView chip(String text,Runnable action){
            TextView v=label(text,15,FOREST,true);
            v.setGravity(Gravity.CENTER);v.setMinimumHeight(dp(46));v.setPadding(dp(5),dp(6),dp(5),dp(6));
            clickable(v,WHITE,15,LINE,action);
            return v;
        }
        void choose(int side){
            PopupMenu menu=new PopupMenu(MainActivity.this,buttons[side]);
            String[] tags=book.tags();
            for(int i=0;i<tags.length;i++)menu.getMenu().add(0,i,i,book.name(tags[i]));
            menu.setOnMenuItemClickListener(item->{set(side,tags[item.getItemId()]);return true;});
            menu.show();
        }
        void set(int side,String tag){
            if(pair[1-side].equals(tag))pair[1-side]=pair[side];
            pair[side]=tag;
            position=0;
            showList();
        }
        void showList(){
            selected=-1;
            picker.setVisibility(View.VISIBLE);
            list.removeAllViews();
            for(int i=0;i<2;i++){
                buttons[i].setText(book.name(pair[i]).concat("  ▾"));
                buttons[i].setContentDescription((i==0?t("我用 ","From "):t("出示为 ","Show in "))+book.name(pair[i]));
            }
            for(int index=0;index<TravelPhrases.COUNT;index++){
                int n=index;
                LinearLayout row=stack(false);
                row.setPadding(dp(14),dp(12),dp(14),dp(12));
                clickable(row,WHITE,14,LINE,()->{position=scroll.getScrollY();display(n);});
                for(int side=0;side<2;side++){
                    TextView value=line(row,book.line(pair[side],n),side==0?16:15,side==0?INK:FOREST,side==0,side*5);
                    value.setTextLocale(Locale.forLanguageTag(pair[side]));
                    value.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
                    value.setGravity(Gravity.START);
                    value.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
                }
                add(list,row,MATCH_PARENT,WRAP_CONTENT,index==0?0:8);
            }
            scroll.post(()->scroll.scrollTo(0,position));
        }
        void display(int n){
            selected=n;
            picker.setVisibility(View.GONE);
            list.removeAllViews();
            LinearLayout controls=stack(true);
            flex(controls,chip(t("全部短句","All phrases"),this::showList));
            space(controls,8);
            add(list,controls,MATCH_PARENT,WRAP_CONTENT,0);
            LinearLayout card=stack(false);card.setPadding(dp(12),dp(17),dp(12),dp(19));
            card.setBackground(shape(TEAL,18,0));
            line(card,book.name(pair[1]),14,LIGHT,true,0);
            TextView big=line(card,book.line(pair[1],n),27,WHITE,true,9);
            big.setTextLocale(Locale.forLanguageTag(pair[1]));
            add(list,card,MATCH_PARENT,WRAP_CONTENT,12);
            TextView source=line(list,book.line(pair[0],n),19,INK,false,18);
            source.setTextLocale(Locale.forLanguageTag(pair[0]));
            flex(controls,chip(t("旋转译文","Rotate"),()->card.setRotation(card.getRotation()==0?180f:0f)));
            scroll.post(()->scroll.scrollTo(0,0));
        }
    }
    private void showPhrases(String a,String b){
        if(input!=null)getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
        try{
            TravelPhrases book=readBook();
            new PhraseSheet(book,a,b).open();
        }catch(java.io.IOException e){
            Toast.makeText(this,t("无法读取旅行短句。","Could not load travel phrases."),Toast.LENGTH_SHORT).show();
        }
    }
    private SharedConversation shared;
    private void sharedPage(){
        inside=true;
        LinearLayout screen=page(false);
        shared=new SharedConversation();
        shared.create(screen);
    }

    /** One input and two language buttons. No pairing, camera or radio permissions. */
    private final class SharedConversation {
        final String[] tags={language,otherLanguage()};
        final TextView[] choices=new TextView[2],buttons=new TextView[2],samples=new TextView[2];
        TextView status;
        LinearLayout examples;
        int count;
        private String otherLanguage() {
            for(String tag:trips) if(canUseOpus(language,tag) || packs.canTranslate(language,tag))return tag;
            if("en".equals(language))return "zh-Hans";
            return "en";
        }
        void create(LinearLayout l){
            LinearLayout title=stack(true);
            add(title,iconButton(Artwork.BACK,t("返回","Back"),MainActivity.this::back),dp(46),dp(46),0);
            TextView name=label(t("同机互译","One phone"),18,INK,true);
            name.setGravity(Gravity.CENTER);flex(title,name);
            add(title,voice.options(()->tags.clone()),dp(75),dp(46),0);
            TextView clear=label(t("清空","Clear"),14,TEAL,true);clear.setGravity(Gravity.CENTER);
            clickable(clear,WHITE,16,LINE,()->{
                voice.stopAudio();
                if(count==0 && input.length()==0)return;
                dialog=new AlertDialog.Builder(MainActivity.this)
                        .setTitle(t("清空本次对话？","Clear this conversation?"))
                        .setPositiveButton(t("清空","Clear"),(d,w)->reset())
                        .setNegativeButton(t("取消","Cancel"),null).show();
            });
            add(title,clear,dp(58),dp(40),0);add(l,title,MATCH_PARENT,WRAP_CONTENT,0);
            LinearLayout languages=stack(true);
            for(int i=0;i<2;i++){
                int side=i;
                TextView choice=choices[i]=label("",15,FOREST,true);
                choice.setGravity(Gravity.CENTER);choice.setMinimumHeight(dp(46));choice.setPadding(dp(5),dp(6),dp(5),dp(6));
                clickable(choice,WHITE,15,LINE,()->{voice.stopAudio();pick(false,side);});
                flex(languages,choice);
                if(i==0){space(languages,9);add(languages,label("⇄",19,TEAL,true),WRAP_CONTENT,WRAP_CONTENT,0);space(languages,9);}
            }
            add(l,languages,MATCH_PARENT,WRAP_CONTENT,12);
            LinearLayout tools=stack(true);
            status=label("",13,TEAL,true);
            status.setGravity(Gravity.CENTER);status.setMinimumHeight(dp(44));flex(tools,status);
            TextView phrases=label(t("旅行短句","Phrases"),14,TEAL,true);
            phrases.setPadding(dp(12),dp(6),dp(12),dp(6));phrases.setGravity(Gravity.CENTER);
            clickable(phrases,LIGHT,15,0,()->{voice.stopAudio();showPhrases(tags[0],tags[1]);});
            add(tools,phrases,WRAP_CONTENT,dp(44),0);
            add(l,tools,MATCH_PARENT,WRAP_CONTENT,6);
            status.setPadding(dp(4),dp(7),dp(4),dp(7));
            status.setOnClickListener(v->{if(!available())offerPacks();});
            chatScroll=new ScrollView(MainActivity.this);chatScroll.setVerticalScrollBarEnabled(false);
            thread=stack(false);thread.setPadding(0,dp(4),0,dp(8));
            chatScroll.addView(thread,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));flex(l,chatScroll);
            chatScroll.addOnLayoutChangeListener((v,a,b,c,d,e,f,g,old)->{if(d!=old) bottom();});
            examples=stack(false);examples.setPadding(0,dp(13),0,dp(10));
            line(examples,t("按住自己的语言说话","Hold your language to speak"),19,INK,true,0);
            line(examples,t("松开校对，或在下方打字","Release to review, or type below."),14,SUB,false,6);
            line(examples,t("点一句试试","Try an example"),13,TEAL,true,23);
            for(int i=0;i<2;i++){
                int side=i;
                TextView sample=samples[i]=line(examples,"",15,FOREST,false,9);
                sample.setMinHeight(dp(48));sample.setPadding(dp(10),dp(9),dp(10),dp(9));
                clickable(sample,LIGHT,16,0,()->submitLocal(side,Wire.example(tags[side]),false));
            }
            foot(examples,t("无需连接 · 离开后清空","No connection · Cleared on exit"),19);
            add(thread,examples,MATCH_PARENT,WRAP_CONTENT,2);
            input=messageInput(t("输入原文 · Type here","Type here"));
            input.setImeOptions(EditorInfo.IME_ACTION_NONE|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            voice.bind(input,null);
            add(l,voice.wrap(input),MATCH_PARENT,WRAP_CONTENT,6);
            LinearLayout microphones=stack(true),actions=stack(true);
            for(int i=0;i<2;i++){
                int side=i;
                flex(microphones,voice.key(true,i==0,()->tags[side],()->{
                    if(!available()){offerPacks();return false;}
                    return shared==this;
                },text->submitLocal(side,text,false)));
                if(i==0)space(microphones,10);
            }
            add(l,microphones,MATCH_PARENT,WRAP_CONTENT,10);
            for(int i=0;i<2;i++){
                int side=i;
                TextView button=buttons[i]=label("",15,i==0?WHITE:FOREST,true);
                button.setGravity(Gravity.CENTER);button.setMinHeight(dp(50));button.setPadding(dp(6),dp(8),dp(6),dp(8));
                clickable(button,i==0?TEAL:WHITE,17,i==0?0:LINE,()->submitLocal(side,input.getText().toString().trim(),true));
                flex(actions,button);if(i==0)space(actions,10);
            }
            add(l,actions,MATCH_PARENT,WRAP_CONTENT,10);
            actions.setVisibility(View.GONE);
            input.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence value,int start,int count,int after){}
                public void onTextChanged(CharSequence value,int start,int before,int count){
                    boolean blank=Wire.blank(value.toString());
                    actions.setVisibility(blank?View.GONE:View.VISIBLE);
                    microphones.setVisibility(blank?View.VISIBLE:View.GONE);
                }
                public void afterTextChanged(android.text.Editable value){}
            });
            refresh();
        }
        private void reset(){
            voice.stopAudio();
            timeouts.removeCallbacksAndMessages(null);
            opusEngine.release();packs.releaseTranslator();
            thread.removeViews(1,thread.getChildCount()-1);
            examples.setVisibility(View.VISIBLE);input.setText("");count=0;
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
        }
        private boolean available(){
            return canUseOpus(tags[0],tags[1]) || packs.canTranslate(tags[0],tags[1]);
        }
        void choose(int side,String tag){
            if(Wire.model(tags[1-side]).equals(Wire.model(tag)))tags[1-side]=tags[side];
            tags[side]=tag;
            voice.refresh();refresh();
        }
        void refresh(){
            if(status==null)return;
            for(int side=0;side<2;side++){
                String name=Wire.display(tags[side]);
                choices[side].setText(name.concat("  ▾"));
                choices[side].setContentDescription(t("选择语言 · ","Choose language · ")+name);
                buttons[side].setText(name.concat("  ↑"));
                buttons[side].setContentDescription(name+" → "+Wire.display(tags[1-side]));
                samples[side].setText(Wire.example(tags[side]));
            }
            boolean loading=(!modelsChecked || (Conversation.opusPair(tags[0],tags[1]) && opus.busy())) && !available();
            String text=canUseOpus(tags[0],tags[1])?t("OPUS-MT · 本机离线翻译","OPUS-MT · Offline"):
                    available()?t("标准翻译 · 本机离线","Standard · Offline"):
                    loading?t("正在检查离线包…","Checking packs…"):
                    t("缺少离线包 · 点此准备","Missing packs · Tap to prepare");
            status.setText(text);status.setTextColor(loading || available()?TEAL:WARN);
            status.setEnabled(!loading && !available());
        }
        private void offerPacks(){
            if(!status.isEnabled())return;
            dialog=new AlertDialog.Builder(MainActivity.this)
                    .setTitle(t("准备离线翻译","Set up offline translation"))
                    .setMessage(t("前往「语言与离线包」准备所选语言。离开会清空本次对话。",
                            "Open Languages & packs to prepare these languages. This clears the current chat."))
                    .setPositiveButton(t("前往设置","Open settings"),(d,w)->{
                        editingLanguage=language;editingTrips.clear();editingTrips.addAll(trips);
                        for(String tag:tags)if(!Wire.model(tag).equals(Wire.model(language)))editingTrips.add(tag);
                        languagePage();
                    }).setNegativeButton(t("取消","Cancel"),null).show();
        }
        private boolean submitLocal(int side,String text,boolean typed){
            if(shared!=this || voice.active())return false;
            if(!available()){offerPacks();return false;}
            if(Wire.blank(text)){input.requestFocus();return false;}
            if(!fitsMessage(text))return false;
            String from=tags[side],to=tags[1-side];
            if(typed)input.setText("");
            examples.setVisibility(View.GONE);
            ChatLine row=new ChatLine(++count,text,side==0,from,to);
            add(thread,row.group,MATCH_PARENT,WRAP_CONTENT,9);
            if(thread.getChildCount()>Conversation.HISTORY+1)thread.removeViewAt(1);
            bottom();
            translateOnDevice(from,to,text,canUseOpus(from,to),()->shared==this && row.group.getParent()==thread,row::render);
            return true;
        }
    }
    private boolean fitsMessage(String msg){
        if(Wire.bytes(msg).length<=Wire.MAX_TEXT)return true;
        Toast.makeText(this,t("这条消息超过 600 字节，请分开发送。","Please split messages above 600 UTF-8 bytes."),Toast.LENGTH_LONG).show();
        return false;
    }
    private interface LocalResult {void finish(String text,boolean opus);}
    private void translateOnDevice(String from,String to,String text,boolean highQuality,
                                    java.util.function.BooleanSupplier active,LocalResult callback){
        long current=page;
        class Task implements OfflinePacks.Result,Runnable{
            private boolean done;
            boolean valid(){return !done && page==current && !isDestroyed() && active.getAsBoolean();}
            @Override public void run(){complete(null);}
            @Override public void complete(String value){finish(value,false);}
            void finish(String value,boolean usedOpus){
                if(done)return;
                timeouts.removeCallbacks(this);
                if(!valid())return;
                done=true;
                if(Wire.blank(value) || Wire.bytes(value).length>Wire.MAX_TRANSLATION)value=null;
                callback.finish(value,usedOpus && value!=null);
            }
        }
        Task task=new Task();
        timeouts.postDelayed(task,25000);
        if(highQuality)opusEngine.translate(from,to,text,value->{
            if(!task.valid())return;
            if(value!=null)task.finish(value,true);
            else packs.translate(from,to,text,task);
        });else packs.translate(from,to,text,task);
    }
    private void submit(){if(input!=null) sendMessage(input.getText().toString().trim(),true);}
    private boolean sendMessage(String msg,boolean clearInput){
        if(voice.active() || link==null || !link.canSend() || Wire.blank(msg))return false;
        if(!fitsMessage(msg))return false;
        long at=SystemClock.elapsedRealtime();
        int id=link.post(msg);
        if(id<0 || thread==null)return false;
        if(clearInput) input.setText("");
        times.put(id,at);append(msg,id,true);
        updateControls();
        return true;
    }
    private void updateControls(){
        boolean enabled=!voice.active() && link!=null && link.canSend();
        if(send!=null && probe!=null){send.setEnabled(enabled);probe.setEnabled(enabled);
            send.setAlpha(enabled?1f:.4f);probe.setAlpha(enabled?1f:.4f);}
    }
    private void bottom(){
        if(chatScroll!=null) chatScroll.post(()->{if(chatScroll!=null && thread!=null) chatScroll.scrollTo(0,thread.getHeight());});
    }
    private final Map<Integer,ChatLine> outgoing=new HashMap<>(),incoming=new HashMap<>();
    private final Handler timeouts=new Handler(Looper.getMainLooper());
    private String peerLanguage;
    private boolean matchingLanguages;
    private final class ChatLine {
        final int id;
        final boolean mine,samePhone,englishChinese;
        final String original,spokenLanguage;
        final long voiceSession=voice.playbackId();
        final LinearLayout group=stack(false),body=stack(false);
        final TextView primary,second,note;
        boolean finished;
        ChatLine(int id,String text,boolean mine){
            this(id,text,mine,null,null);
        }
        ChatLine(int id,String text,boolean mine,String from,String to){
            this.id=id;this.mine=mine;original=text;
            samePhone=from!=null;
            spokenLanguage=samePhone?to:(mine?peerLanguage:language);
            englishChinese=samePhone?Conversation.opusPair(from,to):Conversation.opusPair(language,peerLanguage);
            group.setGravity(mine?Gravity.END:Gravity.START);
            body.setGravity(Gravity.START);
            body.setBackground(shape(mine?TEAL:WHITE,18,mine?0:LINE));
            body.setPadding(dp(14),dp(11),dp(14),dp(11));
            primary=label(text,17,mine?WHITE:INK,false);
            second=label("",15,mine?0xffdef4ec:SUB,false);
            int w=Math.min(dp(355),(int)(getResources().getDisplayMetrics().widthPixels*.72));
            for(TextView view:new TextView[]{primary,second}){
                view.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
                view.setMaxWidth(w);
            }
            add(body,primary,WRAP_CONTENT,WRAP_CONTENT,0);
            add(body,second,WRAP_CONTENT,WRAP_CONTENT,5);second.setVisibility(View.GONE);
            boolean waits=samePhone || link.node()==Conversation.Node.LOCAL || (!mine && link.node()==Conversation.Node.PEER);
            note=label(t("翻译中…","Translating…"),12,mine?0xffdcf9e8:SUB,false);
            add(body,note,WRAP_CONTENT,WRAP_CONTENT,6);
            if(!waits)note.setVisibility(View.GONE);
            if(samePhone)add(group,label(Wire.display(from)+" → "+Wire.display(to),12,SUB,true),WRAP_CONTENT,WRAP_CONTENT,0);
            add(group,body,WRAP_CONTENT,WRAP_CONTENT,samePhone?5:0);
            if(!samePhone && mine) receipts.put(id,add(group,label(t("发送中…","Sending…"),12,SUB,false),WRAP_CONTENT,WRAP_CONTENT,4));
            group.setTag(this);
        }
        void render(String result,boolean isOpus){
            if(finished)return;
            finished=true;
            if(result==null){
                note.setText(t("未能翻译 · 保留原文","Translation unavailable"));
                note.setVisibility(View.VISIBLE);
            }else{
                note.setVisibility(View.GONE);
                primary.setText(mine && !samePhone?original:result);
                second.setText(mine && !samePhone?result:original);
                second.setVisibility(View.VISIBLE);
                if(isOpus){
                    add(body,label("OPUS-MT · Helsinki-NLP",12,mine?0xffdcf9e8:TEAL,true),WRAP_CONTENT,WRAP_CONTENT,7);
                }else{
                    ImageView logo=new ImageView(MainActivity.this);
                    logo.setImageResource(R.drawable.powered_by_google_translate);
                    logo.setContentDescription("Powered by Google Translate");
                    logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    logo.setPadding(dp(5),dp(4),dp(5),dp(4));
                    logo.setBackground(shape(WHITE,5,0));
                    add(body,logo,dp(186),dp(24),7);
                }
                String missing=MessageChecks.missingDetails(original,result);
                boolean flagged=!missing.isEmpty();
                if(flagged){
                    TextView hint=label(t("请与原文核对  ","Check against the original  ")+missing,13,mine?0xffffebbd:WARN,true);
                    hint.setMaxWidth(primary.getMaxWidth());
                    add(body,hint,WRAP_CONTENT,WRAP_CONTENT,6);
                }
                if(englishChinese){
                    String hint=switch(MessageChecks.warning(original,result)){
                        case AMBIGUOUS->t("可能是在请人重复、借过或搭话。","Ambiguous. Consider rephrasing.");
                        case AMOUNT->t("金额或数量可能有误，请核对原文。","Check the amounts and quantities.");
                        case CURRENCY->t("币种可能有误，请核对原文。","Check the currency against the original.");
                        case TONE->t("语气可能较强，请核对原意。","This may sound offensive. Check the original.");
                        case NONE->null;
                    };
                    if(hint!=null){
                        flagged=true;
                        TextView warning=label(hint,12,mine?0xffffebbd:WARN,false);
                        warning.setMaxWidth(primary.getMaxWidth());
                        add(body,warning,WRAP_CONTENT,WRAP_CONTENT,6);
                    }
                }
                if(thread!=null && group.getParent()==thread){
                    attachAudio(result,flagged,true);
                }
            }
            if(chatScroll!=null && !chatScroll.canScrollVertically(1)) bottom();
        }
        private void attachAudio(String value,boolean flagged,boolean translated){
            int tint=mine?WHITE:TEAL;
            LinearLayout play=stack(true);
            play.setGravity(Gravity.CENTER);play.setMinimumHeight(dp(42));
            play.setPadding(dp(7),0,dp(9),0);
            add(play,art(Artwork.SOUND,tint),dp(19),dp(19),0);
            space(play,6);
            String caption=translated?t("朗读译文","Play translation"):t("朗读原文","Play original");
            add(play,label(caption,13,tint,true),WRAP_CONTENT,WRAP_CONTENT,0);
            play.setContentDescription(caption+" · "+Wire.display(spokenLanguage));
            clickable(play,mine?0x18000000:LIGHT,14,0,()->voice.read(spokenLanguage,value));
            add(body,play,WRAP_CONTENT,WRAP_CONTENT,7);
            if(translated)voice.translation(voiceSession,spokenLanguage,value,samePhone,mine,flagged);
        }
    }
    private void append(String message,int id,boolean mine){
        if(thread==null || link==null)return;
        ChatLine row=new ChatLine(id,message,mine);
        (mine?outgoing:incoming).put(id,row);
        add(thread,row.group,MATCH_PARENT,WRAP_CONTENT,10);
        if(thread.getChildCount()>Conversation.HISTORY+1){
            ChatLine old=(ChatLine)thread.getChildAt(1).getTag();
            (old.mine?outgoing:incoming).remove(old.id);
            thread.removeViewAt(1);
        }
        bottom();
        if(matchingLanguages)row.attachAudio(message,false,false);
        else if(link.node()==Conversation.Node.LOCAL) translate(row,false);
        else if(!mine && link.node()==Conversation.Node.PEER) {
            long current=page;
            timeouts.postDelayed(()->{
                if(current==page && !row.finished && row.note.getVisibility()==View.VISIBLE)
                    row.note.setText(t("等待对方译文 · 可先查看原文","Waiting for translation"));
            },12000);
        }
        // The primary may ask the peer to take over. Bound either kind of remote wait.
        if(!mine && link!=null && (link.node()==Conversation.Node.PEER || link.hasBackup())){
            long current=page;
            timeouts.postDelayed(()->{
                if(current==page && !row.finished && incoming.get(id)==row)row.render(null,false);
            },60000);
        }
    }
    private void translate(ChatLine row,boolean fallback){
        BleLink session=link;
        String from=row.mine?language:peerLanguage,to=row.mine?peerLanguage:language;
        row.note.setText(t("翻译中…","Translating…"));row.note.setVisibility(View.VISIBLE);
        translateOnDevice(from,to,row.original,session.localOpus(),()->chatting && link==session,(value,isOpus)->{
            if(row.mine){
                if(!session.attach(row.id,value,isOpus))value=null;
            }else if(value==null && !fallback && session.hasBackup() && session.askBackup(row.id)){
                row.note.setText(t("正在使用对方的离线包…","Using peer’s packs…"));
                return;
            }
            if(session==link && chatting)row.render(value,isOpus);
        });
    }
    @Override public boolean canTranslate(String from,String to){return packs.canTranslate(from,to);}
    @Override public boolean canUseOpus(String from,String to){return opus.ready() && Conversation.opusPair(from,to);}
    @Override public void incoming(int id,String message){append(message,id,false);}
    @Override public void translation(int id,String result,boolean isOpus){
        ChatLine row=incoming.get(id);
        if(row==null || row.finished || link==null)return;
        if(result==null && link.hasBackup() && link.node()==Conversation.Node.PEER) translate(row,true);
        else row.render(result,isOpus);
    }
    @Override public void backup(int id){
        ChatLine row=outgoing.get(id);
        if(row!=null)translate(row,true);else if(link!=null)link.attach(id,null);
    }
    @Override public void receipt(int id){
        TextView state=receipts.remove(id);Long time=times.remove(id);
        if(state!=null && time!=null){
            String summary=t("已送达  ·  往返 ","Delivered  ·  RTT ")+(SystemClock.elapsedRealtime()-time)+" ms";
            state.setText(summary);
        }
        updateControls();bottom();
    }
    private void back(){
        if(voice.active()){voice.cancel();return;}
        voice.stopAudio();
        if(chatting && link!=null){
            dialog=new AlertDialog.Builder(this).setTitle(t("结束这次聊天？","End this chat?"))
                .setMessage(t("断开连接并清空本机聊天内容。","Disconnect and clear messages on this phone."))
                .setPositiveButton(t("结束","End"),(d,w)->{chatting=false;if(link!=null)link.leave();})
                .setNegativeButton(t("取消","Cancel"),null).show();
        } else if(shared!=null && (shared.count>0 || (input!=null && input.length()>0))){
            dialog=new AlertDialog.Builder(this).setTitle(t("退出同机互译？","End shared chat?"))
                    .setMessage(t("对话和未发送的文字会清空。","All messages and drafts will be cleared."))
                    .setPositiveButton(t("退出","End"),(d,w)->home())
                    .setNegativeButton(t("取消","Cancel"),null).show();
        } else if(inside) home();
        else finish();
    }
    @Override public void ended(BleLink.Problem p,int status){
        if(link!=null)link.close();
        link=null; inside=true; chatting=false;
        if(p==BleLink.Problem.CANCELLED){home();return;}
        LinearLayout l=page(true);root.setKeepScreenOn(false);
        top(l,"NearTalk");flex(l,new Space(this));
        boolean left=p==BleLink.Problem.LEFT;
        add(l,art(left?Artwork.CHECK:Artwork.ALERT,left?TEAL:WARN),dp(48),dp(48),15);
        line(l,switch(p){
            case LEFT->t("对方已结束聊天","Chat ended by peer");
            case LOST->t("连接已断开","Connection lost");
            case PERMISSION->t("需要系统权限","Permission needed");
            case EXPIRED->t("连接码已超时","Invitation timed out");
            case OFF->t("蓝牙未开启","Bluetooth is off");
            case ACK->t("未收到送达确认","No delivery receipt");
            default->t("未能建立连接","Couldn’t connect");
        },23,INK,true,22);
        String reason=switch(p){
            case ADVERTISE->t("这台手机暂时无法广播。让另一台手机出示连接码，在这里选择扫一扫。","This phone cannot advertise right now. Ask the other phone to show a code and scan it here.");
            case NO_BLE->t("这台手机不支持低功耗蓝牙。","Bluetooth LE is unavailable on this phone.");
            case PERMISSION->host?t("请允许访问附近设备，再重新出码。","Allow Nearby devices to show a code."):
                    (Build.VERSION.SDK_INT>=31?t("请允许相机和附近设备权限。","Allow camera and nearby device access."):
                    t("请允许相机与定位权限。旧版安卓的蓝牙扫描需要定位权限。","Allow camera and location access. This Android version requires location for BLE scanning."));
            case OFF->t("请打开蓝牙后重试。","Turn on Bluetooth, then try again.");
            case LOCATION->t("旧版安卓扫描蓝牙需要打开系统定位服务。NearTalk 不会获取你的位置。","Older Android versions need location services enabled for Bluetooth scanning. NearTalk does not read your location.");
            case CAMERA->t("相机无法开启。关闭占用相机的应用，或让对方扫码。","Camera unavailable. Close other camera apps or swap roles.");
            case SCAN->t("系统暂时无法扫描。请等待 30 秒后重试，或换另一台手机扫码。","Scanning unavailable. Wait 30 seconds or switch roles.");
            case VERIFY->t("校验失败，会话已清空。请当面重新出码。","Verification failed. Use a fresh code in person.");
            case LEFT->t("本次聊天内容已从当前界面清空。","Messages were cleared from this chat.");
            case LOST, ACK->t("会话已清空，未确认的消息可能没有送达。请重新出码。","Chat cleared. Unconfirmed messages may not have arrived. Use a fresh code.");
            case EXPIRED->t("请重新出示连接码，并在 90 秒内完成扫码。","Show a fresh code and scan it within 90 seconds.");
            default->t("请保持两台手机靠近并停留在应用内，重新出码或交换扫码角色。","Keep both phones close with NearTalk open. Show a new code or switch roles.");
        };
        line(l,reason,16,SUB,false,13);
        if(!left) line(l,p.name()+(status!=0?"  "+status:""),12,SUB,false,14);
        flex(l,new Space(this));
        if(p==BleLink.Problem.PERMISSION || p==BleLink.Problem.LOCATION) {
            add(l,action(t("系统设置","Open settings"),-1,true,()->{
                Intent i=p==BleLink.Problem.LOCATION?new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS):
                        new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()));
                try{startActivity(i);}catch(ActivityNotFoundException ignored){}
            }),MATCH_PARENT,WRAP_CONTENT,14);
        }
        if(!left && p!=BleLink.Problem.NO_BLE) {
            boolean swap=p==BleLink.Problem.ADVERTISE || p==BleLink.Problem.CAMERA;
            String text=swap?(host?t("扫一扫","Scan a code"):t("出示连接码","Show my code")):t("重试","Try again");
            add(l,action(text,-1,true,()->start(swap?!host:host,!swap && guestInvite)),MATCH_PARENT,WRAP_CONTENT,14);
        }
        add(l,action(t("返回首页","Back to home"),-1,false,this::home),MATCH_PARENT,WRAP_CONTENT,12);
    }
    @Override protected void onResume(){
        super.onResume();voice.resume();
    }
    @Override protected void onPause(){
        voice.pause();
        super.onPause();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused && voice!=null && voice.active())voice.cancel();
    }
    @Override protected void onStop(){
        super.onStop();
        if(!isChangingConfigurations() && link!=null && !chatting && !asking) home();
    }
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(level>=TRIM_MEMORY_RUNNING_LOW){
            if(opusEngine!=null)opusEngine.trim();
            if(voice!=null)voice.trim();
        }
    }
    @Override protected void onDestroy(){
        main.removeCallbacksAndMessages(null);
        timeouts.removeCallbacksAndMessages(null);
        if(voice!=null)voice.close();
        if(opus!=null)opus.unwatch(opusListener);
        if(opusEngine!=null)opusEngine.close();
        if(packs!=null)packs.close();
        if(link!=null)link.close();
        stopCamera();if(dialog!=null) dialog.dismiss();
        super.onDestroy();
    }
}
