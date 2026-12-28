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
import android.text.InputFilter;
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
        home();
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
        page++; stopCamera();
        if(dialog!=null){dialog.dismiss();dialog=null;}
        if(input!=null) getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
        receipts.clear(); times.clear();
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
        link=null;inside=false;chatting=false;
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
        add(l,hero,MATCH_PARENT,dp(176),24);
        line(l,t("面对面聊天","Chat face to face"),28,INK,true,24);
        line(l,t("一人出示连接码，另一人用 NearTalk 扫码。","One person shows a code. The other scans it in NearTalk."),15,SUB,false,9);
        flex(l,new Space(this));
        LinearLayout langs=stack(true);
        langs.setPadding(dp(15),dp(14),dp(12),dp(14));
        add(langs,art(Artwork.LANGUAGE,SUB),dp(21),dp(21),0);space(langs,10);
        flex(langs,label(t("我的惯用语言","My language"),15,INK,false));
        TextView name=label(Wire.display(language),15,TEAL,true);name.setMaxWidth(dp(147));
        add(langs,name,WRAP_CONTENT,WRAP_CONTENT,0);space(langs,6);
        add(langs,art(Artwork.NEXT,TEAL),dp(17),dp(17),0);
        clickable(langs,WHITE,16,LINE,this::chooseLanguage);add(l,langs,MATCH_PARENT,WRAP_CONTENT,24);
        add(l,action(t("出示连接码","Show my code"),Artwork.QR,true,()->start(true)),MATCH_PARENT,WRAP_CONTENT,18);
        add(l,action(t("扫一扫","Scan a code"),Artwork.SCAN,false,()->start(false)),MATCH_PARENT,WRAP_CONTENT,11);
        flex(l,new Space(this));
        foot(l,t("仅用蓝牙连接 · 不保存聊天记录","Bluetooth only · No saved chat history"),22);
        space(l,6);
    }
    private void chooseLanguage() {
        dialog=new AlertDialog.Builder(this).setTitle(t("我的惯用语言","My language"))
                .setSingleChoiceItems(Wire.NAMES,Arrays.asList(Wire.LANGS).indexOf(language),(d,index)->{
                    language=Wire.LANGS[index];
                    getPreferences(MODE_PRIVATE).edit().putString("language",language).apply();d.dismiss();home();
                }).setNegativeButton(t("取消","Cancel"),null).show();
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
    private void start(boolean asHost) {
        if(asking) return;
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
        LinearLayout l=page(true);top(l,t("出示连接码","Show my code"));flex(l,new Space(this));
        line(l,t("请对方扫一扫","Ready to scan"),26,INK,true,15);
        line(l,t("让对方打开 NearTalk，点击「扫一扫」。","Ask the other person to tap Scan a code."),15,SUB,false,9);
        ImageView qr=new ImageView(this);
        qr.setContentDescription(t("一次性连接码","One-time connection code"));
        qr.setBackground(shape(WHITE,24,LINE));
        qr.setPadding(dp(9),dp(9),dp(9),dp(9));qr.setAdjustViewBounds(true);
        try{qr.setImageBitmap(QrCamera.draw(code));}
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
        line(l,t("只给眼前的人看，切勿转发二维码。","Keep this code private. Never forward it."),13,SUB,false,10);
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
        Wire.Invitation invitation=Wire.Invitation.parse(raw);
        if(invitation==null) {
            long time=SystemClock.elapsedRealtime();
            if(time-lastForeign>2000 && scanHint!=null){
                lastForeign=time;scanHint.setText(t("请扫描 NearTalk 生成的连接码","Use a code created in NearTalk"));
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
        chatting=true;
        LinearLayout l=page(false);
        LinearLayout h=stack(true);
        View dot=new View(this);dot.setBackground(shape(0xff238451,12,0));add(h,dot,dp(9),dp(9),0);space(h,9);
        flex(h,label(t("已连接","Connected"),21,INK,true));
        TextView leave=label(t("结束","End"),15,TEAL,true);leave.setGravity(Gravity.CENTER);
        clickable(leave,WHITE,16,LINE,this::back);
        add(h,leave,dp(72),dp(44),0);add(l,h,MATCH_PARENT,WRAP_CONTENT,3);
        LinearLayout status=stack(false);status.setBackground(shape(LIGHT,16,0));status.setPadding(dp(10),dp(11),dp(10),dp(11));
        line(status,t("我用 ","Me · ")+Wire.display(language)+t("   /   对方用 ","    /    Peer · ")+Wire.display(peer),15,FOREST,true,0);
        String speed=asHost?t("双向验证 ","Handshake "):t("扫码后连接 ","Scan to chat ");
        line(status,speed+ms+" ms"+t("  ·  仅传原文","  ·  Original text only"),12,SUB,false,6);
        add(l,status,MATCH_PARENT,WRAP_CONTENT,13);
        chatScroll=new ScrollView(this);chatScroll.setVerticalScrollBarEnabled(false);
        thread=stack(false);thread.setPadding(0,dp(6),0,dp(10));
        chatScroll.addView(thread,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        flex(l,chatScroll);
        foot(thread,t("端到端加密 · 退出后清空","Encrypted · Cleared on exit"),12);
        chatScroll.addOnLayoutChangeListener((v,a,b,c,d,e,f,g,old)->{if(d!=old) bottom();});
        LinearLayout quick=stack(true);quick.setPadding(dp(14),dp(9),dp(14),dp(9));
        add(quick,art(Artwork.CHECK,TEAL),dp(17),dp(17),0);space(quick,6);
        add(quick,label(t("发送测试消息","Send test message"),14,TEAL,true),WRAP_CONTENT,WRAP_CONTENT,0);
        clickable(quick,WHITE,22,LINE,()->sendMessage(t("你好！连接测试 👋","Hello! Connection test 👋"),false));
        probe=quick;add(l,probe,WRAP_CONTENT,dp(46),6);
        LinearLayout compose=stack(true);
        input=new EditText(this);
        input.setHint(t("输入消息","Message"));input.setHintTextColor(0xff647a71);
        input.setBackground(shape(WHITE,20,LINE));input.setTextColor(INK);input.setTextSize(16);
        input.setPadding(dp(15),dp(12),dp(12),dp(12));input.setMinHeight(dp(50));input.setMaxLines(3);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(600)});
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setOnEditorActionListener((v,action,e)->{if(action==EditorInfo.IME_ACTION_SEND){submit();return true;}return false;});
        flex(compose,input);space(compose,10);
        FrameLayout sendButton=new FrameLayout(this);
        sendButton.setContentDescription(t("发送","Send"));
        sendButton.addView(art(Artwork.SEND,WHITE),new FrameLayout.LayoutParams(dp(25),dp(25),Gravity.CENTER));
        clickable(sendButton,TEAL,25,0,this::submit);
        send=sendButton;add(compose,send,dp(50),dp(50),0);
        add(l,compose,MATCH_PARENT,WRAP_CONTENT,11);
    }
    private void submit(){if(input!=null) sendMessage(input.getText().toString().trim(),true);}
    private void sendMessage(String msg,boolean clearInput){
        if(link==null || !link.canSend() || msg.isEmpty())return;
        if(Wire.bytes(msg).length>Wire.MAX_TEXT){
            Toast.makeText(this,t("这条消息超过 600 字节，请分开发送。","Please split messages above 600 UTF-8 bytes."),Toast.LENGTH_LONG).show();return;
        }
        long at=SystemClock.elapsedRealtime();
        int id=link.post(msg);
        if(id<0 || thread==null)return;
        if(clearInput) input.setText("");
        times.put(id,at);append(msg,id);
        updateControls();
    }
    private void updateControls(){
        boolean enabled=link!=null && link.canSend();
        if(send!=null && probe!=null){send.setEnabled(enabled);probe.setEnabled(enabled);
            send.setAlpha(enabled?1f:.4f);probe.setAlpha(enabled?1f:.4f);}
    }
    private void bottom(){
        if(chatScroll!=null) chatScroll.post(()->{if(chatScroll!=null && thread!=null) chatScroll.scrollTo(0,thread.getHeight());});
    }
    private void append(String message,int id){
        if(thread==null)return;
        boolean mine=id!=0;
        LinearLayout group=stack(false);group.setGravity(mine?Gravity.END:Gravity.START);
        TextView bubble=label(message,17,mine?WHITE:INK,false);
        bubble.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        bubble.setMaxWidth(Math.min(dp(380),(int)(getResources().getDisplayMetrics().widthPixels*.75)));
        bubble.setBackground(shape(mine?TEAL:WHITE,18,mine?0:LINE));bubble.setPadding(dp(15),dp(11),dp(15),dp(11));
        add(group,bubble,WRAP_CONTENT,WRAP_CONTENT,0);
        if(mine) receipts.put(id,add(group,label(t("发送中…","Sending…"),12,SUB,false),WRAP_CONTENT,WRAP_CONTENT,4));
        add(thread,group,MATCH_PARENT,WRAP_CONTENT,10);
        if(thread.getChildCount()>151) thread.removeViewAt(1);
        bottom();
    }
    @Override public void incoming(String m){append(m,0);}
    @Override public void receipt(int id){
        TextView state=receipts.remove(id);Long time=times.remove(id);
        if(state!=null && time!=null) state.setText(t("已送达  ·  往返 ","Delivered  ·  RTT ")+(SystemClock.elapsedRealtime()-time)+" ms");
        updateControls();bottom();
    }
    private void back(){
        if(chatting && link!=null){
            dialog=new AlertDialog.Builder(this).setTitle(t("结束这次聊天？","End this chat?"))
                .setMessage(t("断开连接并清空本机聊天内容。","Disconnect and clear messages on this phone."))
                .setPositiveButton(t("结束","End"),(d,w)->{chatting=false;if(link!=null)link.leave();})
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
            add(l,action(text,-1,true,()->start(swap?!host:host)),MATCH_PARENT,WRAP_CONTENT,14);
        }
        add(l,action(t("返回首页","Back to home"),-1,false,this::home),MATCH_PARENT,WRAP_CONTENT,12);
    }
    @Override protected void onStop(){
        super.onStop();
        if(!isChangingConfigurations() && link!=null && !chatting && !asking) home();
    }
    @Override protected void onDestroy(){
        main.removeCallbacksAndMessages(null);
        if(link!=null)link.close();
        stopCamera();if(dialog!=null) dialog.dismiss();
        super.onDestroy();
    }
}
