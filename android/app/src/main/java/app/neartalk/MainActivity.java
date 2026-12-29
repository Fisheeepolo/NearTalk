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
    private static final int PAPER=0xfff6f8f6, INK=0xff102e2a, SUB=0xff526b65, TEAL=0xff00695d,
            FOREST=0xff07574e, LIGHT=0xffdff4eb, LINE=0xffdfe9e4, WHITE=Color.WHITE, WARN=0xffa53a28;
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
    private View send,speakButton,emptyState,chatTitle,languageBar,packNotice;
    private String afterChatLanguage;
    private long lastRoundTrip=-1;
    private AlertDialog dialog,languagePicker;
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
        root=new FrameLayout(this){
            @Override protected void onMeasure(int width,int height){
                int available=MeasureSpec.getSize(width)-getPaddingLeft()-getPaddingRight();
                if(getChildCount()>0)getChildAt(0).getLayoutParams().width=Math.min(dp(530),Math.max(0,available));
                fitConversation(MeasureSpec.getSize(height)-getPaddingTop()-getPaddingBottom());
                super.onMeasure(width,height);
            }
        };
        root.setBackgroundColor(PAPER);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setContentView(root);
        WindowInsetsControllerCompat controller=WindowCompat.getInsetsController(getWindow(),root);
        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{
            Insets edges=insets.getInsets(WindowInsetsCompat.Type.systemBars()|
                    WindowInsetsCompat.Type.displayCutout());
            int keyboard=insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            int window=v.getRootView().getHeight();
            // Hardware keyboards can report the entire content area as a hidden IME.
            // Reserving that inset would collapse every control, including the focused editor.
            if(window>0 && keyboard>=window-edges.top)keyboard=0;
            v.setPadding(edges.left,edges.top,edges.right,Math.max(edges.bottom,keyboard));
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
        if(languagePicker!=null){languagePicker.dismiss();languagePicker=null;}
        if(dialog!=null){dialog.dismiss();dialog=null;}
        if(input!=null) getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
        receipts.clear(); times.clear(); outgoing.clear();incoming.clear();
        timeouts.removeCallbacksAndMessages(null);
        if(packs!=null)packs.releaseTranslator();
        if(opusEngine!=null)opusEngine.release();
        opusStatus=null;opusProgress=null;saveChoice=null;alternateChoice=null;
        packLabels.clear();packSummary=null;settingsStatus=null;
        thread=null;input=null;send=null;speakButton=null;emptyState=null;chatScroll=null;
        scanHint=null;heading=null;detail=null;chatTitle=null;languageBar=null;packNotice=null;
        root.removeAllViews();
        root.setKeepScreenOn(inside);
    }
    private LinearLayout page(boolean scrollable){
        clear();
        LinearLayout content=stack(false);
        FrameLayout.LayoutParams frame=new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT,Gravity.CENTER_HORIZONTAL);
        if(scrollable) {
            ScrollView scroll=new ScrollView(this);
            scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(content,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));root.addView(scroll,frame);
        } else root.addView(content,frame);
        int margin=dp(scrollable?20:16);
        content.setPadding(margin,dp(scrollable?12:6),margin,dp(scrollable?18:10));
        return content;
    }
    private void top(LinearLayout l,String title) {
        LinearLayout r=stack(true);
        add(r,iconButton(Artwork.BACK,t("返回","Back"),this::back),dp(48),dp(48),0);
        TextView v=label(title,17,INK,true);v.setGravity(Gravity.CENTER);flex(r,v);
        space(r,48);
        add(l,r,MATCH_PARENT,WRAP_CONTENT,0);
    }
    private boolean guestInvite;
    private TextView compactLabel(String text,int size,int color,boolean bold) {
        TextView value=label(text,size,color,bold);
        value.setMaxLines(1);value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return value;
    }
    private View smallAction(String caption,int icon,int bg,int ink,int border,Runnable run){
        LinearLayout row=stack(true);
        row.setMinimumHeight(dp(50));row.setGravity(Gravity.CENTER);
        row.setPadding(dp(7),dp(10),dp(7),dp(10));
        clickable(row,bg,15,border,run);
        if(icon>=0){add(row,art(icon,ink),dp(20),dp(20),0);space(row,7);}
        TextView title=label(caption,getResources().getConfiguration().screenWidthDp<345?14:15,ink,true);
        title.setGravity(Gravity.CENTER);
        add(row,title,WRAP_CONTENT,WRAP_CONTENT,0);
        row.setContentDescription(caption);
        return row;
    }
    private View routeRow(int icon,int tint,int fg,String title,String supporting,Runnable open){
        LinearLayout row=stack(true);
        row.setPadding(dp(15),dp(15),dp(12),dp(15));row.setMinimumHeight(dp(84));
        FrameLayout tile=new FrameLayout(this);
        tile.setBackground(shape(tint,16,0));
        tile.addView(art(icon,fg),new FrameLayout.LayoutParams(dp(26),dp(26),Gravity.CENTER));
        add(row,tile,dp(50),dp(50),0);space(row,14);
        LinearLayout copy=stack(false);
        add(copy,label(title,18,INK,true),MATCH_PARENT,WRAP_CONTENT,0);
        add(copy,label(supporting,13,SUB,false),MATCH_PARENT,WRAP_CONTENT,5);
        flex(row,copy);space(row,6);
        add(row,art(Artwork.NEXT,0xff718c84),dp(18),dp(18),0);
        clickable(row,WHITE,21,LINE,open);
        return row;
    }
    private void home() {
        if(link!=null)link.close();
        link=null;inside=false;chatting=false;settings=false;guestInvite=false;afterChatLanguage=null;
        LinearLayout l=page(true);
        LinearLayout row=stack(true);
        ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.mark);
        mark.setBackground(shape(FOREST,12,0));
        add(row,mark,dp(37),dp(37),0);space(row,9);
        TextView wordmark=compactLabel("NearTalk",21,INK,true);
        wordmark.setLetterSpacing(-.035f);
        wordmark.setAutoSizeTextTypeUniformWithConfiguration(15,21,1,TypedValue.COMPLEX_UNIT_SP);
        flex(row,wordmark);space(row,6);
        LinearLayout prefs=stack(true);
        prefs.setMinimumHeight(dp(46));prefs.setGravity(Gravity.CENTER);
        prefs.setPadding(dp(12),dp(7),dp(10),dp(7));
        TextView mine=compactLabel(Wire.display(language),14,FOREST,true);
        mine.setMaxWidth(Math.min(dp(118),Math.round(getResources().getDisplayMetrics().widthPixels*.28f)));
        add(prefs,mine,WRAP_CONTENT,WRAP_CONTENT,0);space(prefs,8);
        add(prefs,art(Artwork.TUNE,TEAL),dp(18),dp(18),0);
        prefs.setContentDescription(t("语言与离线包","Languages & packs")+" · "+Wire.display(language));
        clickable(prefs,WHITE,23,LINE,this::openSettings);
        add(row,prefs,WRAP_CONTENT,WRAP_CONTENT,0);add(l,row,MATCH_PARENT,WRAP_CONTENT,8);

        packSummary=line(l,"",13,TEAL,true,7);
        packSummary.setMinHeight(dp(42));
        clickable(packSummary,LIGHT,14,0,this::openSettings);
        packStatus();
        flex(l,new Space(this));
        LinearLayout panel=stack(false);
        panel.setPadding(dp(14),dp(8),dp(14),dp(14));
        panel.setBackground(shape(FOREST,26,0));
        LinearLayout hero=stack(true), copy=stack(false);
        copy.setPadding(dp(5),dp(16),0,dp(14));
        copy.setGravity(Gravity.START);
        TextView title=add(copy,label(t("双机聊天","Two phones"),zh?25:21,WHITE,true),MATCH_PARENT,WRAP_CONTENT,0);
        title.setLetterSpacing(-.025f);
        add(copy,label(t("双方都有 NearTalk","Both have the app"),13,0xffc5ebdb,false),MATCH_PARENT,WRAP_CONTENT,8);
        flex(hero,copy);
        boolean shortScreen=getResources().getConfiguration().screenHeightDp<630;
        hero.addView(art(Artwork.HERO,WHITE),new LinearLayout.LayoutParams(0,dp(shortScreen?112:142),1.14f));
        add(panel,hero,MATCH_PARENT,WRAP_CONTENT,0);
        LinearLayout actions=stack(true);
        actions.setGravity(Gravity.CENTER);
        View code=smallAction(t("出示连接码","Show code"),Artwork.QR,0xffcbfaa4,0xff0c4439,0,()->start(true));
        View scan=smallAction(t("扫一扫","Scan code"),Artwork.SCAN,0xff216e63,WHITE,0xff43897d,()->start(false));
        code.setMinimumHeight(dp(52));scan.setMinimumHeight(dp(52));
        flex(actions,code);space(actions,10);flex(actions,scan);
        actions.setMinimumHeight(dp(52));
        add(panel,actions,MATCH_PARENT,WRAP_CONTENT,5);
        add(l,panel,MATCH_PARENT,WRAP_CONTENT,20);
        add(l,routeRow(Artwork.GUEST,0xffdef4e9,TEAL,t("邀请访客","Invite a guest"),
                t("对方扫码，无需安装","Join in a browser"),()->start(true,true)),MATCH_PARENT,WRAP_CONTENT,15);
        add(l,routeRow(Artwork.LOCAL,0xffeee9ff,0xff655699,t("同机互译","One phone"),
                t("两人共用这部手机","Take turns speaking"),this::sharedPage),MATCH_PARENT,WRAP_CONTENT,12);
        flex(l,new Space(this));
        LinearLayout tools=stack(true);
        flex(tools,smallAction(t("旅行短句","Phrases"),Artwork.BOOK,Color.TRANSPARENT,TEAL,0,
                ()->showPhrases(language,defaultPartner())));
        add(tools,new View(this),dp(1),dp(19),0).setBackgroundColor(LINE);
        flex(tools,smallAction(t("分享下载码","Share app"),Artwork.SHARE,Color.TRANSPARENT,TEAL,0,this::downloadCode));
        add(l,tools,MATCH_PARENT,WRAP_CONTENT,15);
        flex(l,new Space(this));
    }
    private String defaultPartner(){
        for(String tag:trips)if(canUseOpus(language,tag) || packs.canTranslate(language,tag))return tag;
        return "en".equals(language)?"zh-Hans":"en";
    }
    private ImageView codeView(String value,String description) throws Exception {
        ImageView qr=new ImageView(this);
        qr.setMaxWidth(dp(306));qr.setMaxHeight(dp(306));
        qr.setContentDescription(description);
        qr.setBackground(shape(WHITE,24,LINE));
        qr.setPadding(dp(9),dp(9),dp(9),dp(9));qr.setAdjustViewBounds(true);
        qr.setImageBitmap(QrCamera.draw(value));
        return qr;
    }
    private void downloadCode(){
        inside=true;
        LinearLayout l=page(true);root.setKeepScreenOn(false);
        top(l,t("分享下载码","Share app"));flex(l,new Space(this));
        line(l,t("扫码下载 NearTalk","NearTalk for Android"),23,INK,true,14);
        line(l,t("适用于安卓手机","Scan to download"),14,SUB,false,7);
        try {add(l,codeView(GuestLink.DOWNLOAD,t("安卓下载码","Android download code")),WRAP_CONTENT,WRAP_CONTENT,22);}
        catch(Exception e){line(l,t("二维码不可用，请分享链接","Share the link instead"),15,WARN,true,10);}
        TextView address=line(l,GuestLink.DOWNLOAD,13,TEAL,false,16);
        address.setTextIsSelectable(true);
        flex(l,new Space(this));
        add(l,action(t("分享下载链接","Share download link"),Artwork.SHARE,true,()->{
            Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT,"NearTalk · Android\n"+GuestLink.DOWNLOAD);
            try{startActivity(Intent.createChooser(share,t("分享下载链接","Share download link")));}
            catch(ActivityNotFoundException e){Toast.makeText(this,t("长按地址复制","Long press the link to copy"),Toast.LENGTH_SHORT).show();}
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
    private TextView opusStatus,saveChoice,alternateChoice;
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
        home();
        packs.refresh(()->{
            modelsChecked=true;
            if(saveRequested)packs.enqueue(selected(language,trips),false,false);
        });
    }
    private static LinkedHashSet<String> selected(String main,Collection<String> chosen) {
        LinkedHashSet<String> result=new LinkedHashSet<>();
        result.add(main);result.addAll(chosen);
        return result;
    }
    private String modelName(String tag){return modelName(tag,Wire.display(tag));}
    private String modelName(String tag,String nativeName){
        if(tag.equals("zh-Hans"))return t("简体中文","Chinese (简体)");
        if(tag.equals("zh-Hant"))return t("繁体中文","Chinese (繁體)");
        String localized=Locale.forLanguageTag(tag).getDisplayLanguage(zh?Locale.SIMPLIFIED_CHINESE:Locale.ENGLISH);
        return localized.equalsIgnoreCase(nativeName)?nativeName:localized+" · "+nativeName;
    }
    private String stateText(String tag){
        return switch(packs.status(tag)){
            case BUILTIN->t("已内置","Built in");
            case READY->t("离线可用","Ready");
            case FETCHING->t("下载中…","Downloading…");
            case QUEUED->t("排队中","Queued");
            case WAITING->packs.waitsForWifi(tag)?t("等待 Wi-Fi","Waiting for Wi-Fi"):t("等待网络","Waiting for network");
            case REMOVING->t("删除中…","Deleting…");
            case FAILED->t("失败，请重试","Retry needed");
            case MISSING->t("未下载","Not installed");
        };
    }
    private void opusCard(LinearLayout panel) {
        LinearLayout box=stack(true);
        box.setPadding(dp(14),dp(9),dp(12),dp(9));
        box.setMinimumHeight(dp(56));
        add(box,art(Artwork.LANGUAGE,TEAL),dp(21),dp(21),0);space(box,10);
        flex(box,label(t("中英互译","Chinese ↔ English"),15,INK,true));space(box,5);
        LinearLayout copy=stack(false);
        opusStatus=label("",13,TEAL,false);
        opusStatus.setGravity(Gravity.END);
        opusStatus.setMaxWidth(dp(118));
        add(copy,opusStatus,WRAP_CONTENT,WRAP_CONTENT,0);
        opusProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        opusProgress.setMax(100);
        add(copy,opusProgress,MATCH_PARENT,dp(5),3);
        add(box,copy,WRAP_CONTENT,WRAP_CONTENT,0);space(box,6);
        add(box,art(Artwork.NEXT,SUB),dp(17),dp(17),0);
        clickable(box,WHITE,18,0,this::manageOpus);
        add(panel,box,MATCH_PARENT,WRAP_CONTENT,9);
    }
    private String opusInfo(){
        return switch(opus.state()) {
            case CHECKING->t("校验中…","Checking…");
            case PREPARING->t("准备中 ","Preparing ")+opus.progress()+"%";
            case READY->t("已启用","Ready");
            case DISABLED->t("已停用","Off");
            case REMOVING->t("移除中…","Removing…");
            case ABSENT->opus.bundled()?t("恢复","Restore"):"226 MB";
            case SPACE->t("空间不足","Low storage");
            case OFFLINE->t("等待联网","Offline");
            case CANCELLED->t("已暂停","Paused");
            case FAILED->t("点按重试","Retry");
        };
    }
    private void manageOpus(){
        if(opus.busy()){
            if(opus.state()==ModelPack.State.PREPARING)opus.stop();
            return;
        }
        boolean installed=opus.ready() || opus.state()==ModelPack.State.DISABLED;
        boolean metered=!opus.bundled() && !packs.onWifi();
        String description=t("OPUS-MT · Helsinki-NLP\n支持简体中文与英语双向离线翻译。","OPUS-MT · Helsinki-NLP\nOffline English and Simplified Chinese translation.");
        AlertDialog.Builder sheet=new AlertDialog.Builder(this).setTitle(t("中英高质量翻译","OPUS-MT offline translation"));
        if(installed){
            sheet.setPositiveButton(opus.ready()?t("停用","Turn off"):t("启用","Turn on"),(d,w)->opus.enable(!opus.ready()));
        }else{
            if(opus.bundled()) description+="\n\n"+t("从安装包离线解压，约占 218 MiB。","Restore 218 MiB from this APK without internet.");
            else description+="\n\n"+t("从 Hugging Face 下载约 226 MB。保留应用在前台。下载成功后自动启用。",
                    "Download about 226 MB from Hugging Face. Keep the app open. Enables automatically after verification.");
            if(metered)description+="\n"+t("当前网络可能计费。","Your network might be metered.");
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
        opusProgress.setVisibility(opus.state()==ModelPack.State.PREPARING?View.VISIBLE:View.GONE);
        opusProgress.setProgress(opus.progress());
    }
    private void packStatus(){
        updateOpusCard();
        if(shared!=null)shared.refresh();
        if(packSummary!=null){
            String status="";
            boolean failed=false,busy=false,waiting=false;
            for(String tag:selected(language,trips)){
                OfflinePacks.Status state=packs.status(tag);
                if(state==OfflinePacks.Status.FAILED)failed=true;
                if(state==OfflinePacks.Status.FETCHING || state==OfflinePacks.Status.QUEUED)busy=true;
                if(state==OfflinePacks.Status.WAITING)waiting=true;
            }
            if(busy)status=t("离线包下载中","Downloading packs…");
            else if(waiting)status=t("离线包等待联网","Packs waiting for a connection");
            else if(failed && saveRequested)status=t("下载失败 · 点按重试","Download failed · View packs");
            else if(opus.state()==ModelPack.State.PREPARING)
                status=t("准备中英翻译  ","Preparing translation  ")+opus.progress()+"%";
            else if(modelsChecked && !opus.busy() && !packs.ready(language)
                    && !(opus.ready() && language.equals("zh-Hans")))
                status=t("设置离线翻译","Set up offline translation");
            packSummary.setVisibility(status.isEmpty()?View.GONE:View.VISIBLE);
            packSummary.setText(status);
            packSummary.setTextColor(failed && saveRequested ?WARN:TEAL);
        }
        for(Map.Entry<String,TextView> row:packLabels.entrySet()) {
            String tag=row.getKey();
            boolean enhanced=opus.ready() && tag.equals("zh-Hans") && usesEnglishPair();
            row.getValue().setText(enhanced?t("中英可用","EN–ZH ready"):stateText(tag));
            row.getValue().setTextColor(!enhanced && packs.status(tag)==OfflinePacks.Status.FAILED?WARN:TEAL);
        }
        if(settingsStatus!=null) {
            int n=missing();
            boolean optional=opus.ready() && usesEnglishPair();
            boolean retry=false;
            for(String tag:selected(editingLanguage,editingTrips))
                if(packs.status(tag)==OfflinePacks.Status.FAILED)retry=true;
            boolean havePacks=n==0 || optional;
            String download=(retry?t("重试下载","Try again"):t("下载标准包","Get standard packs"))+" · "+(30*n)+" MB";
            String primary=t("保存","Save");
            if(!havePacks)primary=t("保存并下载","Save & download")+" · "+n*30+" MB";
            saveChoice.setText(primary);
            saveChoice.setOnClickListener(v->{
                if(havePacks)persist(n==0 && saveRequested,false);
                else saveLanguages();
            });
            alternateChoice.setVisibility(n==0?View.GONE:View.VISIBLE);
            alternateChoice.setText(havePacks?download:t("仅保存语言","Save without downloading"));
            alternateChoice.setOnClickListener(v->{if(havePacks)saveLanguages();else persist(false,false);});
            settingsStatus.setVisibility(retry && !optional?View.VISIBLE:View.GONE);
            settingsStatus.setText(t("部分语言包未下载成功","Some downloads failed"));
        }
    }
    private boolean usesEnglishPair(){
        if(!editingLanguage.equals("zh-Hans") && !editingLanguage.equals("en"))return false;
        for(String tag:editingTrips)if(!Conversation.opusPair(editingLanguage,tag))return false;
        return true;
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
        list.setVerticalScrollBarEnabled(false);
        LinearLayout panel=stack(false);panel.setPadding(dp(1),0,dp(1),dp(8));
        list.addView(panel,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));flex(l,list);
        add(panel,label(t("我的语言","My language"),15,INK,true),MATCH_PARENT,WRAP_CONTENT,13);
        add(panel,languageRow(editingLanguage,true),MATCH_PARENT,WRAP_CONTENT,9);
        add(panel,label(t("出行语言","Travel languages"),15,INK,true),MATCH_PARENT,WRAP_CONTENT,21);
        for(String tag:editingTrips)add(panel,languageRow(tag,false),MATCH_PARENT,WRAP_CONTENT,8);
        LinearLayout addTrip=stack(true);
        flex(addTrip,smallAction(t("选目的地","Destination"),Artwork.CASE,LIGHT,FOREST,0,()->pick(true)));
        space(addTrip,9);
        flex(addTrip,smallAction(t("添加语言","Add languages"),Artwork.ADD,LIGHT,FOREST,0,
                ()->multi(t("出行语言","Travel languages"),Wire.LANGS,false)));
        add(panel,addTrip,MATCH_PARENT,WRAP_CONTENT,9);
        add(panel,label(t("离线包","Offline packs"),15,INK,true),MATCH_PARENT,WRAP_CONTENT,21);
        opusCard(panel);
        add(panel,voice.settingsCard(),MATCH_PARENT,WRAP_CONTENT,8);
        LinearLayout tools=stack(true);
        flex(tools,smallAction(t("已下载","My packs"),-1,Color.TRANSPARENT,TEAL,0,this::installed));
        add(tools,new View(this),dp(1),dp(16),0).setBackgroundColor(LINE);
        flex(tools,smallAction(t("翻译说明","About"),-1,Color.TRANSPARENT,TEAL,0,this::aboutTranslation));
        add(panel,tools,MATCH_PARENT,WRAP_CONTENT,5);
        settingsStatus=line(l,"",13,WARN,false,5);
        saveChoice=line(l,"",16,WHITE,true,8);
        saveChoice.setMinimumHeight(dp(52));
        saveChoice.setPadding(dp(8),dp(9),dp(8),dp(9));
        clickable(saveChoice,TEAL,17,0,this::saveLanguages);
        alternateChoice=line(l,"",14,TEAL,true,2);
        alternateChoice.setMinimumHeight(dp(46));
        clickable(alternateChoice,Color.TRANSPARENT,17,0,()->persist(false,false));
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
    private void pick(boolean byCountry,int side){pick(byCountry,side,null);}
    private void pick(boolean byCountry,int side,PhraseSheet phrases){
        List<String> options=new ArrayList<>();
        if(byCountry)options.addAll(countries.keySet());
        else options.addAll(Arrays.asList(phrases==null?Wire.LANGS:phrases.book.tags()));
        Map<String,String> display=new LinkedHashMap<>(),search=new HashMap<>();
        for(String key:options) {
            Locale region=byCountry?new Locale("",key):Locale.forLanguageTag(key);
            String name=byCountry?region.getDisplayCountry(zh?Locale.SIMPLIFIED_CHINESE:Locale.ENGLISH)
                    :phrases==null?modelName(key):modelName(key,phrases.book.name(key));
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
        field.setSingleLine();field.setTextSize(16);field.setPadding(dp(14),dp(11),dp(14),dp(11));
        field.setBackground(shape(PAPER,15,LINE));field.setTextColor(INK);field.setHintTextColor(SUB);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        LinearLayout.LayoutParams searchBox=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        searchBox.setMargins(dp(18),dp(14),dp(18),dp(5));container.addView(field,searchBox);
        ListView list=new ListView(this);
        ArrayAdapter<String> items=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,new ArrayList<>());
        for(String key:shown)items.add(display.get(key));
        list.setAdapter(items);list.setDividerHeight(0);
        add(container,list,MATCH_PARENT,dp(330),0);
        TextView noResults=line(container,t("未找到匹配项","No results"),15,SUB,false,10);
        noResults.setMinHeight(dp(64));
        list.setEmptyView(noResults);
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
        AlertDialog picker=new AlertDialog.Builder(this).setTitle(byCountry?t("选择目的地","Destination"):
                side<0?t("我的语言","My language"):t("选择语言","Choose a language"))
                .setView(container).setNegativeButton(t("取消","Cancel"),null).create();
        languagePicker=picker;
        picker.setOnDismissListener(d->{if(languagePicker==picker)languagePicker=null;});
        if(picker.getWindow()!=null)picker.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        picker.show();
        list.setOnItemClickListener((v,row,index,id)->{
            if(index<0 || index>=shown.size() || languagePicker!=picker)return;
            String key=shown.get(index);picker.dismiss();
            if(phrases!=null)phrases.set(side,key);
            else if(side>=0 && shared!=null)shared.choose(side,key);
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
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(t("已下载的标准包","Downloaded packs"));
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
        copy+="\n\n"+t("标准翻译的简繁中文共用模型，译文可能为简体。下载与 SDK 统计需要联网。","Standard Chinese packs share a model and may output Simplified Chinese. Downloads and SDK metrics use the network.");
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
        top(l,guestInvite?t("邀请访客","Invite a guest"):t("出示连接码","Show code"));
        flex(l,new Space(this));
        line(l,guestInvite?t("用相机扫码","Scan with the camera"):t("用 NearTalk 扫码","Scan in NearTalk"),23,INK,true,12);
        if(guestInvite)line(l,t("在安卓浏览器打开，选择「蓝牙连接」","Open in an Android browser and connect by Bluetooth."),14,SUB,false,8);
        ImageView qr;
        try {qr=codeView(guestInvite?GuestLink.invitation(code):code,t("一次性连接码","One-time connection code"));}
        catch(Exception ex){ended(BleLink.Problem.GATT,0);return;}
        add(l,qr,WRAP_CONTENT,WRAP_CONTENT,22);
        LinearLayout wait=stack(true);
        wait.setGravity(Gravity.CENTER);
        wait.setBackground(shape(LIGHT,24,0));
        wait.setPadding(dp(15),dp(9),dp(15),dp(9));
        add(wait,art(Artwork.BLUETOOTH,TEAL),dp(17),dp(17),0);space(wait,6);
        TextView count=label("",14,TEAL,true);
        add(wait,count,WRAP_CONTENT,WRAP_CONTENT,0);
        add(l,wait,WRAP_CONTENT,WRAP_CONTENT,18);
        long token=page,until=SystemClock.elapsedRealtime()+90000;
        main.post(new Runnable() {
            public void run() {
                if(page!=token)return;
                long seconds=Math.max(0,(until-SystemClock.elapsedRealtime()+999)/1000);
                count.setText(String.format(java.util.Locale.ROOT,t("等待扫码  ·  %d 秒","Waiting  ·  %d s"),seconds));
                if(seconds>0) main.postDelayed(this,500);
            }
        });
        line(l,t("仅当面出示，请勿转发","Only show this code in person"),13,SUB,false,14);
        flex(l,new Space(this));
        if(guestInvite){
            add(l,smallAction(t("改用同机互译","Share this phone instead"),Artwork.LOCAL,Color.TRANSPARENT,TEAL,0,()->{
                if(link!=null){link.close();link=null;}
                guestInvite=false;
                sharedPage();
            }),MATCH_PARENT,WRAP_CONTENT,12);
        }else{
            add(l,smallAction(t("对方没装？邀请访客","No app? Invite a guest"),Artwork.GUEST,Color.TRANSPARENT,TEAL,0,()->{
                if(link!=null){link.close();link=null;}
                start(true,true);
            }),MATCH_PARENT,WRAP_CONTENT,12);
        }
    }
    private void scanning(){
        LinearLayout l=page(true);top(l,t("扫一扫","Scan code"));flex(l,new Space(this));
        FrameLayout card=new FrameLayout(this){
            @Override protected void onMeasure(int width,int height){
                int side=Math.min(MeasureSpec.getSize(width),dp(350));
                int exact=MeasureSpec.makeMeasureSpec(side,MeasureSpec.EXACTLY);
                super.onMeasure(exact,exact);
            }
        };
        card.setBackground(shape(INK,24,0));card.setClipToOutline(true);
        PreviewView preview=new PreviewView(this);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        card.addView(preview,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        card.addView(art(Artwork.GUIDE,0xffc5ff9d),new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        add(l,card,MATCH_PARENT,WRAP_CONTENT,18);
        scanHint=line(l,t("对准对方的 NearTalk 连接码","Scan the other phone’s NearTalk code"),16,INK,true,19);
        flex(l,new Space(this));
        add(l,smallAction(t("换我出示连接码","Show my code instead"),Artwork.QR,WHITE,TEAL,LINE,()->{
            stopCamera();
            if(link!=null){link.close();link=null;}
            start(true);
        }),MATCH_PARENT,WRAP_CONTENT,17);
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
                lastForeign=time;
                String hint=GuestLink.DOWNLOAD.equals(raw)?t("这是下载码，请改扫连接码","This is a download link. Scan a chat code."):
                        raw.startsWith("NT1:")?t("请先更新两部手机的 NearTalk","Update NearTalk on both phones"):
                        t("请扫描 NearTalk 连接码","Scan a NearTalk chat code");
                scanHint.setText(hint);
            }
            return;
        }
        link.found(invitation);
    }
    @Override public void stage(BleLink.Stage s){
        if(heading==null){
            LinearLayout l=page(true);top(l,t("蓝牙直连","Bluetooth"));flex(l,new Space(this));
            ProgressBar spinner=new ProgressBar(this);add(l,spinner,dp(38),dp(38),22);
            heading=line(l,"",21,INK,true,20);
            detail=line(l,"",14,SUB,false,12);
            flex(l,new Space(this));
            long token=page;
            main.postDelayed(()->{
                if(token==page && detail!=null)detail.setText(t("请靠近两部手机，保持页面打开","Keep both phones close and the chat open."));
            },5000);
        }
        heading.setText(switch(s) {
            case START->t("正在生成连接码…","Creating code…");
            case LOOK->t("正在寻找对方…","Finding phone…");
            case CLOSING->t("正在结束聊天…","Ending chat…");
            default->t("正在连接…","Connecting…");
        });
    }
    // On short displays the keyboard can take over half the screen. Keep the draft
    // and both direction controls reachable without scrolling the transcript.
    private void fitConversation(int height){
        if(input==null || chatTitle==null)return;
        float scale=Math.max(1f,getResources().getConfiguration().fontScale);
        int room=(int)(height/Math.min(1.45f,scale));
        chatTitle.setVisibility(room<dp(204)?View.GONE:View.VISIBLE);
        if(languageBar!=null)languageBar.setVisibility(room<dp(273)?View.GONE:View.VISIBLE);
        if(packNotice!=null)packNotice.setVisibility(room<dp(158)?View.GONE:View.VISIBLE);
        int lines=room<dp(283)?1:room<dp(360)?2:3;
        if(input.getMaxLines()!=lines)input.setMaxLines(lines);
    }
    private void emptyVisibility(){
        if(emptyState==null || chatScroll==null || thread==null)return;
        boolean blank=input==null || Wire.blank(input.getText().toString());
        emptyState.setVisibility(blank && thread.getChildCount()==0 && chatScroll.getHeight()>dp(155)?View.VISIBLE:View.GONE);
    }
    private void conversationArea(LinearLayout parent,String hint){
        FrameLayout area=new FrameLayout(this);
        chatScroll=new ScrollView(this);
        chatScroll.setVerticalScrollBarEnabled(false);
        thread=stack(false);
        thread.setPadding(0,dp(5),0,dp(10));
        chatScroll.addView(thread,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        area.addView(chatScroll,MATCH_PARENT,MATCH_PARENT);
        LinearLayout blank=stack(false);
        add(blank,art(Artwork.CHAT,TEAL),dp(102),dp(74),0);
        line(blank,hint,14,SUB,false,10);
        area.addView(blank,new FrameLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT,Gravity.CENTER));
        emptyState=blank;
        flex(parent,area);
        chatScroll.addOnLayoutChangeListener((v,a,b,c,d,e,f,g,old)->{
            if(v!=chatScroll || thread==null)return;
            if(d!=old && old-f>0 && thread.getHeight()-chatScroll.getScrollY()<=old-f+dp(48))bottom();
            emptyVisibility();
        });
    }
    private void showConnection(String peer,long ms,boolean asHost,boolean same){
        if(link==null || !chatting)return;
        voice.cancel();
        String role=switch(link.node()){
            case LOCAL->t("本机翻译","Translated on this phone");
            case PEER->t("对方翻译","Translated on the other phone");
            case NONE->same?t("相同语言","Same language"):t("仅发送原文","Originals only");
        };
        String engine=link.prefersOpus()?"\nOPUS-MT · Helsinki-NLP":
                link.node()==Conversation.Node.NONE?"":"\nGoogle Translate · ML Kit";
        String timing=asHost?t("连接验证","Verification"):t("扫码连接","Connection");
        String info=t("我用 ","Me · ")+Wire.display(language)+"\n"+t("对方用 ","Peer · ")+Wire.display(peer)
                +"\n\n"+role+engine+(link.hasBackup()?t("\n有备用翻译","\nBackup available"):"")
                +"\n\n"+timing+"  "+ms+" ms"
                +(lastRoundTrip>=0?t("\n最近往返  ","\nLast receipt  ")+lastRoundTrip+" ms":"")
                +(link.legacy()?t("\n旧版连接","\nLegacy connection"):"")
                +"\n\n"+t("蓝牙加密传输，结束后清空消息。","Encrypted Bluetooth chat. Messages clear on exit.");
        dialog=new AlertDialog.Builder(this).setTitle(t("连接详情","Connection details")).setMessage(info)
                .setPositiveButton(t("完成","Done"),null)
                .setNeutralButton(t("翻译说明","About translation"),(d,w)->aboutTranslation()).show();
    }
    @Override public void ready(String peer,long ms,boolean asHost) {
        chatting=true;peerLanguage=peer;lastRoundTrip=-1;
        boolean same=Wire.model(language).equals(Wire.model(peer));
        LinearLayout l=page(false);
        LinearLayout h=stack(true);
        LinearLayout pair=stack(false);
        pair.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        pair.setPadding(dp(3),dp(5),dp(4),dp(5));pair.setMinimumHeight(dp(54));
        LinearLayout title=stack(true);
        TextView both=compactLabel(Wire.display(language)+" ⇄ "+Wire.display(peer),16,INK,true);
        both.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        both.setTextDirection(View.TEXT_DIRECTION_LTR);
        title.addView(both,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        add(title,art(Artwork.DOWN,SUB),dp(16),dp(16),0);
        add(pair,title,MATCH_PARENT,WRAP_CONTENT,0);
        LinearLayout state=stack(true);
        View dot=new View(this);dot.setBackground(shape(0xff238451,8,0));add(state,dot,dp(7),dp(7),0);
        space(state,6);add(state,label(t("已连接","Connected"),12,TEAL,false),WRAP_CONTENT,WRAP_CONTENT,0);
        add(pair,state,WRAP_CONTENT,WRAP_CONTENT,4);
        pair.setContentDescription(both.getText()+t("，已连接，查看连接详情",", connected, connection details"));
        clickable(pair,Color.TRANSPARENT,14,0,()->showConnection(peer,ms,asHost,same));
        flex(h,pair);
        add(h,voice.options(),dp(48),dp(48),0);space(h,3);
        TextView leave=label(t("结束","End"),15,TEAL,true);leave.setGravity(Gravity.CENTER);
        clickable(leave,WHITE,24,LINE,this::back);
        leave.setPadding(dp(14),dp(8),dp(14),dp(8));leave.setMinHeight(dp(46));
        add(h,leave,WRAP_CONTENT,WRAP_CONTENT,0);
        LinearLayout topBar=stack(false);
        add(topBar,h,MATCH_PARENT,WRAP_CONTENT,1);
        add(topBar,new View(this),MATCH_PARENT,dp(1),7).setBackgroundColor(LINE);
        chatTitle=add(l,topBar,MATCH_PARENT,WRAP_CONTENT,0);
        if(!same && link.node()==Conversation.Node.NONE){
            TextView missing=line(l,t("缺少语言包，当前仅显示原文","Missing packs · Originals only"),13,WARN,true,8);
            packNotice=missing;
            missing.setPadding(dp(10),dp(8),dp(10),dp(8));missing.setMinHeight(dp(42));
            clickable(missing,0xffffefe7,13,0,()->{
                if(link==null)return;
                dialog=new AlertDialog.Builder(this).setTitle(t("如何开启翻译","Enable translation"))
                    .setMessage(t("一部手机备齐双方的语言包后，重新扫码连接。","Prepare both languages on one phone, then reconnect."))
                    .setPositiveButton(t("继续聊天","Keep chatting"),null)
                    .setNeutralButton(t("结束并设置","End & set up"),(d,w)->endForSettings(peer)).show();
            });
        }
        conversationArea(l,t("聊天结束后消息将清空","Messages clear when you leave"));
        LinearLayout compose=stack(true);
        input=messageInput(t("输入消息","Message"));
        input.setOnEditorActionListener((v,action,e)->{if(action==EditorInfo.IME_ACTION_SEND){submit();return true;}return false;});
        voice.bind(input,this::updateControls);
        View wrapped=voice.wrap(input);
        speakButton=voice.key(false,true,()->language,()->{
            if(link!=null && link.canSend())return true;
            Toast.makeText(this,t("请等待消息送达","Wait for delivery"),Toast.LENGTH_SHORT).show();
            return false;
        },text->sendMessage(text,false));
        FrameLayout sendButton=new FrameLayout(this);
        sendButton.setContentDescription(t("发送","Send"));
        sendButton.addView(art(Artwork.SEND,WHITE),new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
        clickable(sendButton,TEAL,26,0,this::submit);
        send=sendButton;
        flex(compose,wrapped);space(compose,8);
        add(compose,send,dp(52),dp(52),0);
        add(compose,speakButton,WRAP_CONTENT,WRAP_CONTENT,0);
        add(l,compose,MATCH_PARENT,WRAP_CONTENT,8);
        input.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){updateControls();}
            public void afterTextChanged(android.text.Editable text){}
        });
        updateControls();
    }
    private void endForSettings(String peer){
        if(link==null || !chatting)return;
        dialog=new AlertDialog.Builder(this).setTitle(t("结束聊天并清空消息？","End chat and clear messages?"))
            .setPositiveButton(t("结束并设置","End & set up"),(d,w)->{
                if(link!=null && chatting){afterChatLanguage=peer;chatting=false;link.leave();}
            }).setNegativeButton(t("取消","Cancel"),null).show();
    }
    private EditText messageInput(String hint){
        EditText input=new EditText(this);
        input.setHint(hint);input.setHintTextColor(0xff647a71);
        input.setBackground(shape(WHITE,20,LINE));input.setTextColor(INK);input.setTextSize(16);
        input.setPadding(dp(15),dp(12),dp(12),dp(12));input.setMinHeight(dp(52));input.setMaxLines(3);input.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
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
            body.setBackground(shape(PAPER,24,0));
            body.setPadding(dp(14),dp(6),dp(14),dp(14));
            body.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            LinearLayout heading=stack(true);
            add(heading,art(Artwork.BOOK,TEAL),dp(22),dp(22),0);space(heading,9);
            flex(heading,label(t("旅行短句","Travel phrases"),19,INK,true));
            add(heading,iconButton(Artwork.CLOSE,t("关闭","Close"),()->{
                if(dialog!=null)dialog.dismiss();
            }),dp(46),dp(46),0);
            add(body,heading,MATCH_PARENT,WRAP_CONTENT,0);
            add(body,picker,MATCH_PARENT,WRAP_CONTENT,6);
            for(int i=0;i<2;i++){
                int side=i;
                TextView v=buttons[i]=chip("",()->choose(side));
                flex(picker,v);
                if(i==0){
                    add(picker,iconButton(Artwork.SWAP,t("交换语言","Swap languages"),()->set(0,pair[1])),dp(46),dp(48),0);
                }
            }
            scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(list,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
            int size=Math.min(dp(470),Math.max(dp(110),root.getHeight()-root.getPaddingTop()-root.getPaddingBottom()-dp(200)));
            add(body,scroll,MATCH_PARENT,size,9);
            showList();
            dialog=new AlertDialog.Builder(MainActivity.this)
                    .setView(body).create();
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
        void choose(int side){pick(false,side,this);}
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
        final String[] tags={language,defaultPartner()};
        final TextView[] choices=new TextView[2],buttons=new TextView[2];
        TextView status;
        View clearAction;
        int count;

        void create(LinearLayout l){
            LinearLayout title=stack(true);
            add(title,iconButton(Artwork.BACK,t("返回","Back"),MainActivity.this::back),dp(44),dp(48),0);
            TextView name=compactLabel(t("同机互译","One phone"),18,INK,true);
            name.setMinHeight(dp(48));name.setGravity(Gravity.CENTER_VERTICAL);
            flex(title,name);
            add(title,iconButton(Artwork.BOOK,t("旅行短句","Travel phrases"),()->{
                voice.cancel();showPhrases(tags[0],tags[1]);
            }),dp(46),dp(48),0);
            add(title,voice.options(),dp(48),dp(48),0);
            clearAction=iconButton(Artwork.TRASH,t("清空","Clear"),()->{
                voice.cancel();
                if(count==0 && input.length()==0)return;
                dialog=new AlertDialog.Builder(MainActivity.this)
                        .setTitle(t("清空本次对话？","Clear this conversation?"))
                        .setPositiveButton(t("清空","Clear"),(d,w)->reset())
                        .setNegativeButton(t("取消","Cancel"),null).show();
            });
            add(title,clearAction,dp(46),dp(48),0);
            clearAction.setVisibility(View.GONE);
            chatTitle=add(l,title,MATCH_PARENT,WRAP_CONTENT,0);
            LinearLayout languages=stack(true);
            for(int i=0;i<2;i++){
                int side=i;
                TextView choice=choices[i]=label("",15,FOREST,true);
                choice.setGravity(Gravity.CENTER);choice.setMinimumHeight(dp(49));choice.setPadding(dp(5),dp(6),dp(5),dp(6));
                choice.setMaxLines(2);choice.setEllipsize(android.text.TextUtils.TruncateAt.END);
                clickable(choice,WHITE,16,LINE,()->{voice.cancel();pick(false,side);});
                flex(languages,choice);
                if(i==0){
                    View swap=iconButton(Artwork.SWAP,t("交换语言","Swap languages"),()->{voice.cancel();choose(0,tags[1]);});
                    add(languages,swap,dp(48),dp(48),0);
                }
            }
            languageBar=add(l,languages,MATCH_PARENT,WRAP_CONTENT,8);
            LinearLayout notice=stack(false);
            packNotice=add(l,notice,MATCH_PARENT,WRAP_CONTENT,0);
            status=line(notice,"",13,WARN,true,6);
            status.setMinimumHeight(dp(42));status.setPadding(dp(6),dp(5),dp(6),dp(5));
            clickable(status,0xffffefe7,13,0,this::offerPacks);
            conversationArea(l,t("按住对应语言说话","Hold a language to speak"));
            input=messageInput(t("输入原文","Type to translate"));
            input.setImeOptions(EditorInfo.IME_ACTION_NONE|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            voice.bind(input,null);
            add(l,voice.wrap(input),MATCH_PARENT,WRAP_CONTENT,7);
            LinearLayout microphones=stack(true),actions=stack(true);
            for(int i=0;i<2;i++){
                int side=i;
                flex(microphones,voice.key(true,i==0,()->tags[side],()->{
                    if(!available()){offerPacks();return false;}
                    return shared==this;
                },text->submitLocal(side,text,false)));
                if(i==0)space(microphones,10);
            }
            add(l,microphones,MATCH_PARENT,WRAP_CONTENT,9);
            for(int i=0;i<2;i++){
                int side=i;
                TextView button=buttons[i]=label("",15,i==0?WHITE:FOREST,true);
                button.setGravity(Gravity.CENTER);button.setMinHeight(dp(52));button.setPadding(dp(7),dp(8),dp(7),dp(8));
                button.setMaxLines(2);button.setEllipsize(android.text.TextUtils.TruncateAt.END);
                clickable(button,i==0?TEAL:LIGHT,17,0,()->submitLocal(side,input.getText().toString().trim(),true));
                flex(actions,button);if(i==0)space(actions,10);
            }
            add(l,actions,MATCH_PARENT,WRAP_CONTENT,9);
            actions.setVisibility(View.GONE);
            input.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence value,int start,int count,int after){}
                public void onTextChanged(CharSequence value,int start,int before,int after){
                    boolean blank=Wire.blank(value.toString());
                    actions.setVisibility(blank?View.GONE:View.VISIBLE);
                    microphones.setVisibility(blank?View.VISIBLE:View.GONE);
                    clearAction.setVisibility(count>0||!blank?View.VISIBLE:View.GONE);
                    emptyVisibility();
                }
                public void afterTextChanged(android.text.Editable value){}
            });
            refresh();
        }
        private void reset(){
            voice.cancel();
            timeouts.removeCallbacksAndMessages(null);
            opusEngine.release();packs.releaseTranslator();
            thread.removeAllViews();
            count=0;input.setText("");
            clearAction.setVisibility(View.GONE);emptyVisibility();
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
        private String direction(String tag){
            if(zh)return Locale.forLanguageTag(tag).getDisplayLanguage(Locale.SIMPLIFIED_CHINESE);
            if(tag.startsWith("zh-"))return "Chinese";
            return Locale.forLanguageTag(tag).getDisplayLanguage(Locale.ENGLISH);
        }
        void refresh(){
            if(status==null)return;
            for(int side=0;side<2;side++){
                String name=Wire.display(tags[side]);
                choices[side].setText(name.concat("  ▾"));
                choices[side].setContentDescription(t("选择语言 · ","Choose language · ")+name);
                String to=direction(tags[1-side]);
                buttons[side].setText(t("译成"+to,"To "+to));
                buttons[side].setContentDescription(name+" → "+Wire.display(tags[1-side]));
            }
            if(available()){status.setVisibility(View.GONE);return;}
            boolean loading=!modelsChecked || (Conversation.opusPair(tags[0],tags[1]) && opus.busy());
            boolean waiting=false,failed=false;
            for(String tag:tags){
                OfflinePacks.Status state=packs.status(tag);
                loading|=state==OfflinePacks.Status.FETCHING || state==OfflinePacks.Status.QUEUED;
                waiting|=state==OfflinePacks.Status.WAITING;
                failed|=state==OfflinePacks.Status.FAILED;
            }
            String copy=loading?t("正在准备离线翻译…","Preparing offline translation…"):
                    waiting?t("等待 Wi-Fi · 查看下载","Waiting for Wi-Fi · View download"):
                    failed?t("下载失败 · 点按重试","Download failed · Retry"):
                    t("下载所需语言包","Get language packs");
            status.setText(copy);
            status.setVisibility(View.VISIBLE);
            status.setEnabled(!loading);
            status.setTextColor(loading?SUB:WARN);
        }
        private void offerPacks(){
            if(shared!=this || !status.isEnabled() || available())return;
            List<String> needed=new ArrayList<>();
            for(String tag:tags)if(!packs.ready(tag))needed.add(tag);
            if(needed.isEmpty())return;
            boolean wifi=packs.onWifi(),metered=!wifi&&packs.online();
            String names=Wire.display(needed.get(0));
            if(needed.size()==2)names+=" + "+Wire.display(needed.get(1));
            int mb=30*needed.size();
            String note=names+t(" · 约 "," · About ")+mb+" MB";
            if(metered)note+="\n"+t("当前网络可能计费。","This connection may be metered.");
            if(!packs.online())note+="\n"+t("连上 Wi-Fi 后自动下载。","Download will start on Wi-Fi.");
            AlertDialog.Builder sheet=new AlertDialog.Builder(MainActivity.this)
                    .setTitle(t("下载离线语言包？","Get offline packs?"))
                    .setMessage(note)
                    .setPositiveButton(metered?t("使用流量","Use data"):wifi?t("下载","Download"):t("等 Wi-Fi","Wait for Wi-Fi"),
                            (d,w)->packs.enqueue(needed,metered,true))
                    .setNegativeButton(t("取消","Cancel"),null);
            if(metered)sheet.setNeutralButton(t("等 Wi-Fi","Wait for Wi-Fi"),(d,w)->packs.enqueue(needed,false,true));
            dialog=sheet.show();
        }
        private boolean submitLocal(int side,String text,boolean typed){
            if(shared!=this || voice.active())return false;
            if(!available()){offerPacks();return false;}
            if(Wire.blank(text)){input.requestFocus();return false;}
            if(!fitsMessage(text))return false;
            String from=tags[side],to=tags[1-side];
            if(typed)input.setText("");
            emptyState.setVisibility(View.GONE);clearAction.setVisibility(View.VISIBLE);
            ChatLine row=new ChatLine(++count,text,side==0,from,to);
            add(thread,row.group,MATCH_PARENT,WRAP_CONTENT,9);
            if(thread.getChildCount()>Conversation.HISTORY)thread.removeViewAt(0);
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
        if(send==null || speakButton==null || input==null)return;
        boolean blank=Wire.blank(input.getText().toString());
        boolean enabled=!blank && !voice.active() && link!=null && link.canSend();
        send.setVisibility(blank?View.GONE:View.VISIBLE);
        speakButton.setVisibility(blank?View.VISIBLE:View.GONE);
        send.setEnabled(enabled);
        send.setAlpha(enabled?1f:.4f);
        emptyVisibility();
    }
    private void bottom(){
        if(chatScroll!=null) chatScroll.post(()->{if(chatScroll!=null && thread!=null) chatScroll.scrollTo(0,thread.getHeight());});
    }
    private final Map<Integer,ChatLine> outgoing=new HashMap<>(),incoming=new HashMap<>();
    private final Handler timeouts=new Handler(Looper.getMainLooper());
    private String peerLanguage;
    private final class ChatLine {
        final int id;
        final boolean mine,samePhone,englishChinese;
        final String original;
        final LinearLayout group=stack(false),body=stack(false);
        final TextView primary,second,note;
        boolean finished;
        ChatLine(int id,String text,boolean mine){
            this(id,text,mine,null,null);
        }
        ChatLine(int id,String text,boolean mine,String from,String to){
            this.id=id;this.mine=mine;original=text;
            samePhone=from!=null;
            englishChinese=samePhone?Conversation.opusPair(from,to):Conversation.opusPair(language,peerLanguage);
            group.setGravity(mine?Gravity.END:Gravity.START);
            body.setGravity(Gravity.START);
            GradientDrawable bubble=shape(mine?TEAL:WHITE,18,mine?0:LINE);
            float r=dp(18),tip=dp(5);
            bubble.setCornerRadii(new float[]{r,r,r,r,mine?tip:r,mine?tip:r,mine?r:tip,mine?r:tip});
            body.setBackground(bubble);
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
            add(group,body,WRAP_CONTENT,WRAP_CONTENT,0);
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
                if(!isOpus){
                    ImageView logo=new ImageView(MainActivity.this);
                    logo.setImageResource(R.drawable.powered_by_google_translate);
                    logo.setContentDescription("Powered by Google Translate");
                    logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    logo.setPadding(dp(5),dp(4),dp(5),dp(4));
                    logo.setBackground(shape(WHITE,5,0));
                    add(body,logo,dp(186),dp(24),7);
                }
                String missing=MessageChecks.missingDetails(original,result);
                if(!missing.isEmpty()){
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
                        TextView warning=label(hint,12,mine?0xffffebbd:WARN,false);
                        warning.setMaxWidth(primary.getMaxWidth());
                        add(body,warning,WRAP_CONTENT,WRAP_CONTENT,6);
                    }
                }
            }
            if(chatScroll!=null && !chatScroll.canScrollVertically(1)) bottom();
        }
    }
    private void append(String message,int id,boolean mine){
        if(thread==null || link==null)return;
        boolean follow=mine || thread.getHeight()-chatScroll.getScrollY()-chatScroll.getHeight()<dp(60);
        emptyState.setVisibility(View.GONE);
        ChatLine row=new ChatLine(id,message,mine);
        (mine?outgoing:incoming).put(id,row);
        add(thread,row.group,MATCH_PARENT,WRAP_CONTENT,10);
        if(thread.getChildCount()>Conversation.HISTORY){
            ChatLine old=(ChatLine)thread.getChildAt(0).getTag();
            (old.mine?outgoing:incoming).remove(old.id);
            thread.removeViewAt(0);
        }
        if(follow)bottom();
        if(link.node()==Conversation.Node.LOCAL) translate(row,false);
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
            lastRoundTrip=SystemClock.elapsedRealtime()-time;
            state.setText(t("已送达","Delivered"));
        }
        updateControls();
    }
    private void back(){
        if(voice.active()){voice.cancel();return;}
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
        } else if(settings && (!editingLanguage.equals(language) || !editingTrips.equals(trips))){
            dialog=new AlertDialog.Builder(this).setTitle(t("放弃语言更改？","Discard language changes?"))
                    .setPositiveButton(t("放弃","Discard"),(d,w)->home())
                    .setNegativeButton(t("继续编辑","Keep editing"),null).show();
        } else if(inside) home();
        else finish();
    }
    @Override public void ended(BleLink.Problem p,int status){
        if(link!=null)link.close();
        link=null; inside=true; chatting=false;
        if(p==BleLink.Problem.CANCELLED){
            String wanted=afterChatLanguage;
            afterChatLanguage=null;
            if(wanted==null){home();return;}
            editingLanguage=language;editingTrips.clear();editingTrips.addAll(trips);
            if(!Wire.model(language).equals(Wire.model(wanted)))editingTrips.add(wanted);
            languagePage();return;
        }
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
            case ADVERTISE->guestInvite?t("本机无法发起邀请，可改用同机互译。","Invites unavailable. Try sharing this phone."):
                    t("请对方出示连接码，改由你扫码。","Ask the other phone to show a code instead.");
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

        flex(l,new Space(this));
        if(p==BleLink.Problem.PERMISSION || p==BleLink.Problem.LOCATION) {
            add(l,action(t("系统设置","Open settings"),-1,true,()->{
                Intent i=p==BleLink.Problem.LOCATION?new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS):
                        new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()));
                try{startActivity(i);}catch(ActivityNotFoundException ignored){}
            }),MATCH_PARENT,WRAP_CONTENT,14);
        }
        if(p==BleLink.Problem.NO_BLE || (guestInvite && p==BleLink.Problem.ADVERTISE)){
            add(l,action(t("同机互译","One phone"),Artwork.LOCAL,true,this::sharedPage),MATCH_PARENT,WRAP_CONTENT,14);
        }else if(!left){
            boolean swap=p==BleLink.Problem.ADVERTISE || p==BleLink.Problem.CAMERA;
            String text=swap?(host?t("扫一扫","Scan code"):t("出示连接码","Show code")):
                    p==BleLink.Problem.EXPIRED && host?t("刷新连接码","New code"):t("重试","Try again");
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
        stopCamera();if(languagePicker!=null)languagePicker.dismiss();if(dialog!=null)dialog.dismiss();
        super.onDestroy();
    }
}
