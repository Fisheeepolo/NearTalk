package app.neartalk;

import android.Manifest;
import android.animation.ValueAnimator;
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

public final class MainActivity extends ComponentActivity implements BleLink.Screen, RelayLink.Listener {
    private enum InviteMode { ONLINE, BLE_GUEST, BLE_APP }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler timeouts = new Handler(Looper.getMainLooper());
    private final Map<Integer, TextView> receipts = new HashMap<>();
    private final Map<Integer, Long> times = new HashMap<>();
    private final Map<Integer, ChatLine> outgoing = new HashMap<>(), incoming = new HashMap<>();
    private final LinkedHashSet<String> trips = new LinkedHashSet<>();
    private final LinkedHashSet<String> editingTrips = new LinkedHashSet<>();
    private final LinkedHashMap<String, String[]> countries = new LinkedHashMap<>();
    private final Map<String, TextView> packLabels = new LinkedHashMap<>();

    private FrameLayout root;
    private boolean zh, host, inside, chatting, asking, settings, saveRequested, modelsChecked;
    private boolean guestInvite, relayDisconnected, onlineTransInSession = true;
    private boolean serverReachable = false, serverTransAvailable = false;
    private InviteMode inviteMode = InviteMode.ONLINE;
    private String language, homePartner, peerLanguage, editingLanguage, afterChatLanguage;
    private ChatLink link;
    private OnlineTranslator onlineTranslator;
    private QrCamera camera;
    private TextView scanHint, heading, detail, packSummary, settingsStatus, opusStatus, saveChoice, alternateChoice;
    private TextView homeHeroBadge, chatBanner, chatOnlineToggleBtn;
    private LinearLayout thread;
    private ScrollView chatScroll;
    private EditText input;
    private VoicePanel voice;
    private View send, sendSlot, speakButton, emptyState, chatTitle, languageBar, packNotice, saveButton;
    private View currentScreen, inviteTabIndicator;
    private final ArrayList<View> departingScreens = new ArrayList<>();
    private Runnable pendingTapNav;
    private ScreenHost cachedHome;
    private ThemeChange themeChange;
    private ScrollView settingsScroll;
    private boolean navForward = true, composeWasBlank = true, imeAnimating;
    private long lastRoundTrip = -1, page, lastForeign;
    private int transSeq;
    private AlertDialog dialog, languagePicker;
    private ActivityResultLauncher<String[]> permissions;
    private ActivityResultLauncher<Intent> enable;
    private OfflinePacks packs;
    private ModelPack opus;
    private OpusEngine opusEngine;
    private ProgressBar opusProgress;
    private final Runnable opusListener = this::packStatus;
    private SharedConversation shared, preparedShared;

    // Invite XML view refs (active when on invite screen)
    private View inviteLoadingBox, inviteQrCard, inviteRefreshBtn;
    private TextView inviteLoadingText, inviteQrHeading, inviteQrSub, inviteTimerText, inviteNoticeText, inviteAltBtn;
    private TextView inviteTabOnline, inviteTabBleGuest, inviteTabBleApp;
    private ImageView inviteQrImage;

    @Override protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppPrefs.applyOverrides(newBase));
    }

    private int c(int colorRes) { return getColor(colorRes); }
    private String s(int strRes) { return getString(strRes); }
    private String s(int strRes, Object... args) { return getString(strRes, args); }
    private String t(String cn, String en) { return zh ? cn : en; }
    private int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        themeChange = new androidx.lifecycle.ViewModelProvider(this).get(ThemeChange.class);
        String uiTag = AppPrefs.uiLanguage(this);
        zh = uiTag.startsWith("zh");
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        String code = locale.getLanguage();
        if ("zh".equals(code)) {
            code = ("Hant".equals(locale.getScript()) || "TW".equals(locale.getCountry()) || "HK".equals(locale.getCountry()))
                    ? "zh-Hant" : "zh-Hans";
        }
        if ("in".equals(code)) code = "id";
        language = getPreferences(MODE_PRIVATE).getString("language", Arrays.asList(Wire.LANGS).contains(code) ? code : "en");
        if (!Arrays.asList(Wire.LANGS).contains(language)) language = "en";
        onlineTranslator = new OnlineTranslator();

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        root = new FrameLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                int available = MeasureSpec.getSize(width) - getPaddingLeft() - getPaddingRight();
                int capped = Math.min(dp(540), Math.max(0, available));
                for (int i = 0; i < getChildCount(); i++) {
                    getChildAt(i).getLayoutParams().width = capped;
                }
                fitConversation(MeasureSpec.getSize(height) - getPaddingTop() - getPaddingBottom());
                super.onMeasure(width, height);
            }
        };
        root.setClipChildren(false);
        root.setBackgroundColor(c(R.color.nt_page));
        setContentView(root);
        boolean dark = AppPrefs.isDark(this);
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(), root);
        controller.setAppearanceLightStatusBars(!dark);
        controller.setAppearanceLightNavigationBars(!dark);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            if (!imeAnimating) applyRootInsets(v, insets);
            return insets;
        });
        ViewCompat.setWindowInsetsAnimationCallback(root, new WindowInsetsAnimationCompat.Callback(
                WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            @Override public void onPrepare(WindowInsetsAnimationCompat animation) {
                if (Motion.enabled(MainActivity.this)
                        && (animation.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0) {
                    imeAnimating = true;
                }
            }
            @Override public WindowInsetsCompat onProgress(WindowInsetsCompat insets,
                                                           List<WindowInsetsAnimationCompat> running) {
                if (imeAnimating) applyRootInsets(root, insets);
                return insets;
            }
            @Override public void onEnd(WindowInsetsAnimationCompat animation) {
                if ((animation.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0) {
                    imeAnimating = false;
                    WindowInsetsCompat latest = ViewCompat.getRootWindowInsets(root);
                    if (latest != null) applyRootInsets(root, latest);
                }
            }
        });

        permissions = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
            asking = false;
            for (String perm : required()) {
                if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
                    ended(BleLink.Problem.PERMISSION, 0);
                    return;
                }
            }
            prepare();
        });
        enable = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            asking = false;
            if (result.getResultCode() == RESULT_OK) prepare();
            else ended(BleLink.Problem.OFF, 0);
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { back(); }
        });

        voice = new VoicePanel(this, zh, () -> { if (opusEngine != null) opusEngine.trim(); });
        loadSettings();
    }

    private void applyRootInsets(View v, WindowInsetsCompat insets) {
        Insets edges = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
        int keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
        int window = v.getRootView().getHeight();
        if (window > 0 && keyboard >= window - edges.top) keyboard = 0;
        v.setPadding(edges.left, edges.top, edges.right, Math.max(edges.bottom, keyboard));
    }

    private GradientDrawable shape(int color, int radius, int border) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        if (border != 0) g.setStroke(dp(1), border);
        return g;
    }

    private final class ScreenHost extends FrameLayout {
        ScreenHost() {
            super(MainActivity.this);
            setBackgroundColor(c(R.color.nt_page));
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            return currentScreen == this && super.dispatchTouchEvent(event);
        }
    }

    private void cancelPendingNav() {
        if (pendingTapNav != null) {
            main.removeCallbacks(pendingTapNav);
            pendingTapNav = null;
        }
    }

    private void tapNav(Runnable action) {
        if (pendingTapNav != null) return;
        if (!Motion.enabled(this)) {
            action.run();
            return;
        }
        Runnable task = new Runnable() {
            @Override public void run() {
                if (pendingTapNav != this) return;
                pendingTapNav = null;
                if (!isFinishing() && !isDestroyed()) action.run();
            }
        };
        pendingTapNav = task;
        main.postDelayed(task, Motion.TAP_SETTLE);
    }

    @SuppressWarnings("deprecation")
    private void suppressWindowTransition() {
        if (Build.VERSION.SDK_INT < 34) {
            overridePendingTransition(0, 0);
        }
    }

    private void clickable(View v, Surfaces.Kind kind, int bg, int radius, int border, int haptic, Runnable r) {
        Surfaces.apply(v, kind, bg, radius, border);
        v.setOnClickListener(x -> {
            Motion.haptic(x, haptic);
            r.run();
        });
        v.setFocusable(true);
        v.setClickable(true);
    }

    private void clickableNav(View v, Surfaces.Kind kind, int bg, int radius, int border, int haptic, Runnable r) {
        clickable(v, kind, bg, radius, border, haptic, () -> tapNav(r));
    }

    private void clickable(View v, int bg, int radius, int border, Runnable r) {
        Surfaces.Kind kind;
        int haptic = Motion.TAP;
        if (bg == c(R.color.nt_primary)) {
            kind = Surfaces.Kind.PRIMARY;
            haptic = Motion.CONFIRM;
        } else if (bg == c(R.color.nt_rust)) {
            kind = Surfaces.Kind.DANGER;
            haptic = Motion.CONFIRM;
        } else if (bg == Color.TRANSPARENT && border == 0) {
            kind = Surfaces.Kind.GHOST;
        } else {
            kind = Surfaces.Kind.SECONDARY;
        }
        clickable(v, kind, bg, radius, border, haptic, r);
    }

    private void wireXmlClick(View v, int shadowColorRes, int haptic, Runnable r) {
        if (v == null) return;
        if (!Motion.enabled(this)) v.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 28 && shadowColorRes != 0) {
            int sh = c(shadowColorRes);
            v.setOutlineSpotShadowColor(sh);
            v.setOutlineAmbientShadowColor(sh);
        }
        v.setOnClickListener(x -> {
            Motion.haptic(x, haptic);
            r.run();
        });
    }

    private void wireXmlNav(View v, int shadowColorRes, int haptic, Runnable r) {
        wireXmlClick(v, shadowColorRes, haptic, () -> tapNav(r));
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView l = new TextView(this);
        l.setText(text);
        l.setTextColor(color);
        l.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        l.setIncludeFontPadding(false);
        l.setLineSpacing(dp(2), 1f);
        return l;
    }

    private LinearLayout stack(boolean row) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(row ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        l.setGravity(row ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
        l.setBaselineAligned(false);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }

    private <T extends View> T add(LinearLayout l, T v, int w, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(top);
        l.addView(v, p);
        return v;
    }

    private void flex(LinearLayout l, View v) {
        boolean row = l.getOrientation() == LinearLayout.HORIZONTAL;
        l.addView(v, new LinearLayout.LayoutParams(row ? 0 : MATCH_PARENT, row ? WRAP_CONTENT : 0, 1));
    }

    private void space(LinearLayout l, int size) {
        if (l.getOrientation() == LinearLayout.HORIZONTAL) add(l, new Space(this), dp(size), 1, 0);
        else add(l, new Space(this), 1, dp(size), 0);
    }

    private TextView line(LinearLayout l, String text, int size, int color, boolean bold, int top) {
        TextView v = label(text, size, color, bold);
        v.setGravity(Gravity.CENTER);
        return add(l, v, MATCH_PARENT, WRAP_CONTENT, top);
    }

    private Artwork art(int type, int color) { return new Artwork(this, type, color); }

    private View action(String text, int icon, boolean primary, Runnable click) {
        LinearLayout b = stack(true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(12), dp(14), dp(12), dp(14));
        b.setMinimumHeight(dp(54));
        if (primary) {
            clickable(b, Surfaces.Kind.PRIMARY, c(R.color.nt_primary), 17, 0, Motion.CONFIRM, click);
        } else {
            clickable(b, Surfaces.Kind.SECONDARY, c(R.color.nt_secondary_bg), 18, c(R.color.nt_secondary_line), Motion.TAP, click);
        }
        int fg = primary ? c(R.color.nt_primary_on) : c(R.color.nt_secondary_ink);
        if (icon >= 0) { add(b, art(icon, fg), dp(22), dp(22), 0); space(b, 10); }
        add(b, label(text, 16, fg, true), WRAP_CONTENT, WRAP_CONTENT, 0);
        b.setContentDescription(text);
        return b;
    }

    private View iconButton(int kind, String desc, Runnable click) {
        FrameLayout b = new FrameLayout(this);
        b.addView(art(kind, c(R.color.nt_ink)), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        b.setContentDescription(desc);
        clickable(b, Surfaces.Kind.ICON, Color.TRANSPARENT, 24, 0, Motion.TAP, click);
        return b;
    }

    private View iconNavButton(int kind, String desc, Runnable click) {
        return iconButton(kind, desc, () -> tapNav(click));
    }

    private void stopCamera() {
        if (camera != null) camera.close();
        camera = null;
    }

    private void clear() {
        cancelPendingNav();
        main.removeCallbacks(prepareShared);
        preparedShared = null;
        voice.detach();
        page++;
        stopCamera();
        shared = null;
        if (onlineTranslator != null) onlineTranslator.cancelAll();
        if (languagePicker != null) { languagePicker.dismiss(); languagePicker = null; }
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        if (input != null && input.hasFocus()) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
        receipts.clear();
        times.clear();
        outgoing.clear();
        incoming.clear();
        timeouts.removeCallbacksAndMessages(null);
        if (packs != null) packs.releaseTranslator();
        if (opusEngine != null) opusEngine.release();
        opusStatus = null; opusProgress = null; saveChoice = null; saveButton = null; alternateChoice = null;
        packLabels.clear(); packSummary = null; settingsStatus = null;
        settingsScroll = null;
        homeHeroBadge = null; chatBanner = null; chatOnlineToggleBtn = null;
        inviteLoadingBox = null; inviteQrCard = null; inviteRefreshBtn = null;
        inviteLoadingText = null; inviteQrHeading = null; inviteQrSub = null; inviteTimerText = null;
        inviteNoticeText = null; inviteAltBtn = null; inviteQrImage = null;
        inviteTabOnline = null; inviteTabBleGuest = null; inviteTabBleApp = null; inviteTabIndicator = null;
        thread = null; input = null; send = null; sendSlot = null; speakButton = null; emptyState = null; chatScroll = null;
        composeWasBlank = true;
        scanHint = null; heading = null; detail = null; chatTitle = null; languageBar = null; packNotice = null;
    }

    private void mountScreen(View next, boolean keepAwake) {
        boolean forward = navForward;
        navForward = true;
        View leaving = currentScreen;
        currentScreen = null;
        clear();
        root.getOverlay().clear();

        if (!departingScreens.isEmpty()) {
            ArrayList<View> stale = new ArrayList<>(departingScreens);
            departingScreens.clear();
            for (View old : stale) {
                if (old == leaving || old == next) continue;
                Motion.cancel(old);
                Motion.finishScreen(old);
                if (old == cachedHome) old.setVisibility(View.INVISIBLE);
                else root.removeView(old);
            }
        }

        if (leaving == next) {
            currentScreen = next;
            Motion.cancel(next);
            Motion.finishScreen(next);
            root.setKeepScreenOn(keepAwake);
            return;
        }
        if (leaving != null) {
            if (leaving instanceof ViewGroup vg) {
                vg.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            }
            leaving.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            departingScreens.add(leaving);
        }
        currentScreen = next;
        if (next == cachedHome) {
            cachedHome.setVisibility(View.VISIBLE);
            cachedHome.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            cachedHome.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        }
        if (next.getParent() == null) {
            root.addView(next, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER_HORIZONTAL));
        }
        if (forward) {
            next.bringToFront();
        } else if (leaving != null) {
            leaving.bringToFront();
        }
        // A change to KEEP_SCREEN_ON can force a window relayout. Keep that
        // work off the first frame and ignore any superseded transition.
        if (leaving == null) {
            Motion.finishScreen(next);
            root.setKeepScreenOn(keepAwake);
        } else {
            Motion.screenTransition(leaving, next, forward, () -> {
                departingScreens.remove(leaving);
                if (leaving == cachedHome) {
                    if (currentScreen != leaving) leaving.setVisibility(View.INVISIBLE);
                } else if (leaving != currentScreen) {
                    root.removeView(leaving);
                }
            }, () -> {
                if (currentScreen == next) root.setKeepScreenOn(keepAwake);
            });
        }
    }

    private View inflateScreen(int layoutRes) {
        ScreenHost host = new ScreenHost();
        getLayoutInflater().inflate(layoutRes, host, true);
        mountScreen(host, true);
        return host;
    }

    private LinearLayout page(boolean scrollable) {
        return page(scrollable, inside);
    }

    private LinearLayout page(boolean scrollable, boolean keepAwake) {
        LinearLayout content = stack(false);
        View mounted;
        if (scrollable) {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.setClipToPadding(false);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            mounted = scroll;
        } else {
            mounted = content;
        }
        int margin = dp(scrollable ? 20 : 14);
        content.setPadding(margin, dp(scrollable ? 12 : 6), margin, dp(scrollable ? 18 : 10));
        ScreenHost host = new ScreenHost();
        host.addView(mounted, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        mountScreen(host, keepAwake);
        return content;
    }

    private void top(LinearLayout l, String title) {
        LinearLayout r = stack(true);
        add(r, iconNavButton(Artwork.BACK, s(R.string.nt_settings_back), this::back), dp(46), dp(46), 0);
        TextView v = label(title, 17, c(R.color.nt_ink), true);
        v.setGravity(Gravity.CENTER);
        flex(r, v);
        space(r, 46);
        add(l, r, MATCH_PARENT, WRAP_CONTENT, 0);
    }

    private View smallAction(String caption, int icon, int bg, int ink, int border, Runnable run) {
        LinearLayout row = stack(true);
        row.setMinimumHeight(dp(48));
        row.setGravity(Gravity.CENTER);
        row.setPadding(dp(8), dp(10), dp(8), dp(10));
        clickable(row, bg, 15, border, run);
        if (icon >= 0) { add(row, art(icon, ink), dp(19), dp(19), 0); space(row, 6); }
        TextView title = label(caption, getResources().getConfiguration().screenWidthDp < 345 ? 13 : 14, ink, true);
        title.setGravity(Gravity.CENTER);
        add(row, title, WRAP_CONTENT, WRAP_CONTENT, 0);
        row.setContentDescription(caption);
        return row;
    }

    private void probeServer() {
        if (!AppPrefs.relayEnabled(this)) {
            serverReachable = false;
            serverTransAvailable = false;
            updateHomeBadge();
            return;
        }
        onlineTranslator.fetchCapabilities(AppPrefs.apiBase(this), (relayOk, transOk, langs) -> {
            serverReachable = relayOk;
            serverTransAvailable = transOk;
            updateHomeBadge();
        });
    }

    private void updateHomeBadge() {
        if (homeHeroBadge == null) return;
        boolean localReady = canUseOpus(language, partnerLanguage()) || (packs != null && packs.canTranslate(language, partnerLanguage()));
        String next;
        int color;
        if (serverReachable && serverTransAvailable) {
            next = s(R.string.nt_home_online_ready);
            color = c(R.color.nt_hero_badge_ink);
        } else if (localReady) {
            next = s(R.string.nt_home_pack_ready);
            color = c(R.color.nt_hero_badge_ink);
        } else {
            next = s(R.string.nt_home_offline_only);
            color = c(R.color.nt_honey);
        }
        homeHeroBadge.setTextColor(color);
        Motion.crossfadeText(homeHeroBadge, next);
    }

    private String partnerLanguage() {
        if (homePartner != null && !Wire.model(homePartner).equals(Wire.model(language))) return homePartner;
        return defaultPartner();
    }

    private void home() {
        if (link != null) link.close();
        link = null;
        inside = false;
        chatting = false;
        settings = false;
        guestInvite = false;
        relayDisconnected = false;
        afterChatLanguage = null;
        if (currentScreen != null) navForward = false;

        // The home page is static apart from language and availability. Activity
        // recreation for locale or theme changes invalidates the entire hierarchy.
        if (cachedHome == null) {
            cachedHome = new ScreenHost();
            getLayoutInflater().inflate(R.layout.screen_home, cachedHome, true);
            wireHome(cachedHome);
        }
        mountScreen(cachedHome, false);
        packSummary = cachedHome.findViewById(R.id.home_status_bar);
        homeHeroBadge = cachedHome.findViewById(R.id.home_hero_badge);
        Motion.crossfadeText(cachedHome.findViewById(R.id.home_my_lang), Wire.display(language) + " ▾");
        Motion.crossfadeText(cachedHome.findViewById(R.id.home_partner_lang), Wire.display(partnerLanguage()) + " ▾");
        packStatus();
        probeServer();
        main.postDelayed(prepareShared, Motion.SCREEN_IN + 180);
    }

    private void wireHome(View v) {
        View heroCard = v.findViewById(R.id.home_hero_card);
        if (heroCard != null) heroCard.setClipToOutline(true);
        boolean dark = AppPrefs.isDark(this);
        ImageView heroImage = v.findViewById(R.id.home_hero_image);
        if (heroImage != null) heroImage.setImageResource(dark ? R.drawable.art_hero_train_dark : R.drawable.art_hero_train);
        TextView themeBtn = v.findViewById(R.id.home_theme_btn);
        TextView langBtn = v.findViewById(R.id.home_lang_btn);
        TextView myLangChip = v.findViewById(R.id.home_my_lang);
        FrameLayout swapBtn = v.findViewById(R.id.home_swap_lang);
        swapBtn.addView(art(Artwork.SWAP, c(R.color.nt_swap_ink)),
                new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        TextView partnerChip = v.findViewById(R.id.home_partner_lang);

        langBtn.setText(AppPrefs.uiLanguageDisplay(AppPrefs.uiLanguage(this)));
        String theme = s(dark ? R.string.nt_settings_theme_light : R.string.nt_settings_theme_dark);
        themeBtn.setText(theme);
        themeBtn.setCompoundDrawablesRelativeWithIntrinsicBounds(dark ? R.drawable.ic_sun : R.drawable.ic_moon, 0, 0, 0);
        themeBtn.setCompoundDrawablePadding(dp(6));
        themeBtn.setTextColor(c(R.color.nt_brand));
        themeBtn.setContentDescription(theme);
        TextView brand = v.findViewById(R.id.home_brand);
        // Reserve the logo and margins even when the activity survives rotation.
        int available = dp(Math.min(540, getResources().getConfiguration().smallestScreenWidthDp) - 100);
        int brandWidth = (int) Math.ceil(brand.getPaint().measureText(brand.getText().toString()));
        themeBtn.measure(0, 0);
        langBtn.measure(0, 0);
        if (brandWidth + themeBtn.getMeasuredWidth() + langBtn.getMeasuredWidth() > available) {
            themeBtn.setText("");
            themeBtn.setCompoundDrawablePadding(0);
            themeBtn.setPaddingRelative(dp(13), 0, dp(13), 0);
            themeBtn.setMinWidth(dp(44));
            themeBtn.setWidth(dp(44));
            langBtn.setPaddingRelative(dp(8), dp(6), dp(8), dp(6));
            langBtn.setMaxWidth(Math.max(dp(56), available - brandWidth - dp(44)));
        }
        wireXmlNav(themeBtn, 0, Motion.TAP, () -> changeTheme(dark ? "light" : "dark"));

        wireXmlNav(langBtn, 0, Motion.TAP, this::showUiLanguageDialog);

        wireXmlNav(v.findViewById(R.id.home_status_bar), 0, Motion.TAP, this::openSettings);
        wireXmlNav(myLangChip, 0, Motion.TAP, this::openSettings);
        wireXmlNav(partnerChip, 0, Motion.TAP, () -> pickPartnerForHome(partnerChip));
        wireXmlClick(swapBtn, 0, Motion.TAP, () -> {
            String prevMy = language;
            String prevPartner = partnerLanguage();
            language = prevPartner;
            homePartner = prevMy;
            getPreferences(MODE_PRIVATE).edit().putString("language", language).apply();
            if (Motion.enabled(this)) {
                swapBtn.animate().rotationBy(180f).setDuration(Motion.duration(this, Motion.BASE))
                        .setInterpolator(Motion.decelerate()).start();
            }
            Motion.crossfadeText(myLangChip, Wire.display(language) + " ▾");
            Motion.crossfadeText(partnerChip, Wire.display(partnerLanguage()) + " ▾");
            packStatus();
        });

        wireXmlNav(v.findViewById(R.id.home_face_btn), R.color.nt_shadow_primary, Motion.CONFIRM, this::sharedPage);
        wireXmlNav(v.findViewById(R.id.home_invite_tile), R.color.nt_shadow_ink, Motion.TAP, () -> openInviteScreen(
                AppPrefs.relayEnabled(this) ? InviteMode.ONLINE : InviteMode.BLE_APP
        ));
        wireXmlNav(v.findViewById(R.id.home_scan_tile), R.color.nt_shadow_ink, Motion.TAP, this::startScan);
        wireXmlNav(v.findViewById(R.id.home_phrases_card), R.color.nt_shadow_ink, Motion.TAP,
                () -> showPhrases(language, partnerLanguage()));
        wireXmlNav(v.findViewById(R.id.home_share_btn), 0, Motion.TAP, this::downloadCode);
        wireXmlNav(v.findViewById(R.id.home_settings_btn), 0, Motion.TAP, this::openSettings);
    }

    private void pickPartnerForHome(TextView partnerChip) {
        List<String> options = new ArrayList<>();
        for (String tag : Wire.LANGS) {
            if (!Wire.model(tag).equals(Wire.model(language))) options.add(tag);
        }
        String[] names = new String[options.size()];
        for (int i = 0; i < options.size(); i++) names[i] = modelName(options.get(i));
        dialog = new AlertDialog.Builder(this)
                .setTitle(s(R.string.nt_settings_travel_langs))
                .setItems(names, (d, idx) -> {
                    homePartner = options.get(idx);
                    if (partnerChip != null && partnerChip.isAttachedToWindow()) {
                        Motion.crossfadeText(partnerChip, Wire.display(partnerLanguage()) + " ▾");
                        packStatus();
                    } else {
                        home();
                    }
                })
                .setNegativeButton(s(R.string.nt_settings_cancel), null)
                .show();
    }

    private void showUiLanguageDialog() {
        String current = AppPrefs.uiLanguage(this);
        int checked = Arrays.asList(AppPrefs.UI_LANGS).indexOf(current);
        dialog = new AlertDialog.Builder(this)
                .setTitle(s(R.string.nt_settings_ui_lang))
                .setSingleChoiceItems(AppPrefs.UI_LANG_NAMES, checked, (d, which) -> {
                    AppPrefs.setUiLanguage(this, AppPrefs.UI_LANGS[which]);
                    d.dismiss();
                    recreate();
                })
                .setNegativeButton(s(R.string.nt_settings_cancel), null)
                .show();
    }

    private void showLargeDisplay(String primary, String secondary, String langLabelText) {
        View sheet = getLayoutInflater().inflate(R.layout.screen_large_display, null, false);
        TextView backBtn = sheet.findViewById(R.id.large_back_btn);
        TextView langChip = sheet.findViewById(R.id.large_lang_label);
        TextView primaryTv = sheet.findViewById(R.id.large_primary_text);
        TextView secondaryTv = sheet.findViewById(R.id.large_secondary_text);
        TextView smallerBtn = sheet.findViewById(R.id.large_smaller_btn);
        TextView largerBtn = sheet.findViewById(R.id.large_larger_btn);

        langChip.setText(langLabelText == null || langLabelText.isEmpty() ? Wire.display(language) : langLabelText);
        primaryTv.setText(primary);
        primaryTv.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        if (secondary == null || secondary.isEmpty()) {
            secondaryTv.setVisibility(View.GONE);
        } else {
            secondaryTv.setText(secondary);
            secondaryTv.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        }

        final float[] spSize = {40f};
        final ValueAnimator[] sizeAnim = {null};
        primaryTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize[0]);
        java.util.function.Consumer<Float> resizeTo = nextSize -> {
            float from = spSize[0];
            spSize[0] = nextSize;
            if (sizeAnim[0] != null) sizeAnim[0].cancel();
            if (!Motion.enabled(this) || from == nextSize) {
                primaryTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, nextSize);
                return;
            }
            ValueAnimator va = ValueAnimator.ofFloat(from, nextSize);
            va.setDuration(Motion.duration(this, Motion.FAST));
            va.setInterpolator(Motion.standard());
            va.addUpdateListener(a -> primaryTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, (Float) a.getAnimatedValue()));
            sizeAnim[0] = va;
            va.start();
        };
        wireXmlClick(smallerBtn, R.color.nt_shadow_ink, Motion.TAP,
                () -> resizeTo.accept(Math.max(25f, spSize[0] - 5f)));
        wireXmlClick(largerBtn, R.color.nt_shadow_primary, Motion.TAP,
                () -> resizeTo.accept(Math.min(60f, spSize[0] + 5f)));

        AlertDialog d = new AlertDialog.Builder(this, R.style.NearFullscreen)
                .setView(sheet)
                .create();
        wireXmlNav(backBtn, 0, Motion.TAP, d::dismiss);
        dialog = d;
        d.show();
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawable(new ColorDrawable(c(R.color.nt_page)));
            d.getWindow().setLayout(MATCH_PARENT, MATCH_PARENT);
        }
        // The dialog window already fades in. Keep text still while it becomes readable.
    }

    // ====================== INVITE SCREEN (Online / BLE Guest / BLE App) ======================

    private void openInviteScreen(InviteMode mode) {
        boolean alreadyOnInvite = inviteTabOnline != null && currentScreen != null && inviteTabOnline.isAttachedToWindow();
        if (!alreadyOnInvite) {
            if (link != null) { link.close(); link = null; }
            inside = true;
            chatting = false;
            host = true;
            inviteMode = mode;
            guestInvite = (mode == InviteMode.BLE_GUEST);

            View v = inflateScreen(R.layout.screen_invite);
            inviteTabIndicator = v.findViewById(R.id.invite_tab_indicator);
            inviteTabOnline = v.findViewById(R.id.invite_tab_online);
            inviteTabBleGuest = v.findViewById(R.id.invite_tab_ble_guest);
            inviteTabBleApp = v.findViewById(R.id.invite_tab_ble_app);
            inviteLoadingBox = v.findViewById(R.id.invite_loading_box);
            inviteLoadingText = v.findViewById(R.id.invite_loading_text);
            inviteQrCard = v.findViewById(R.id.invite_qr_card);
            inviteQrHeading = v.findViewById(R.id.invite_qr_heading);
            inviteQrSub = v.findViewById(R.id.invite_qr_sub);
            inviteQrImage = v.findViewById(R.id.invite_qr_image);
            inviteTimerText = v.findViewById(R.id.invite_timer_text);
            inviteRefreshBtn = v.findViewById(R.id.invite_refresh_btn);
            inviteNoticeText = v.findViewById(R.id.invite_notice_text);
            inviteAltBtn = v.findViewById(R.id.invite_alt_btn);
            v.findViewById(R.id.invite_scroll).addOnLayoutChangeListener((scroll, x, y, r, b, ox, oy, or, ob) -> {
                if (v != currentScreen || (b - y == ob - oy && r - x == or - ox)) return;
                fitInviteCode(b - y);
                styleInviteTabs(false);
            });

            wireXmlNav(v.findViewById(R.id.invite_back_btn), 0, Motion.TAP, this::back);
            wireXmlClick(inviteTabOnline, 0, Motion.TAP, () -> {
                if (inviteMode != InviteMode.ONLINE) openInviteScreen(InviteMode.ONLINE);
            });
            wireXmlClick(inviteTabBleGuest, 0, Motion.TAP, () -> {
                if (inviteMode != InviteMode.BLE_GUEST) openInviteScreen(InviteMode.BLE_GUEST);
            });
            wireXmlClick(inviteTabBleApp, 0, Motion.TAP, () -> {
                if (inviteMode != InviteMode.BLE_APP) openInviteScreen(InviteMode.BLE_APP);
            });
            wireXmlClick(inviteRefreshBtn, R.color.nt_shadow_ink, Motion.TAP, () -> switchInviteMode(inviteMode, true));
            switchInviteMode(mode, false);
        } else {
            switchInviteMode(mode, true);
        }
    }

    private void fitInviteCode(int height) {
        // The selected tab already names this mode. Keep the hint accessible
        // below the code when the viewport cannot also fit it above the code.
        LinearLayout card = (LinearLayout) inviteQrCard;
        boolean compact = height < dp(408);
        if (compact != (inviteQrHeading.getVisibility() == View.GONE)) {
            inviteQrHeading.setVisibility(compact ? View.GONE : View.VISIBLE);
            card.removeView(inviteQrSub);
            card.addView(inviteQrSub, compact ? card.getChildCount() : 1);
        }
        LinearLayout.LayoutParams qr = (LinearLayout.LayoutParams) inviteQrImage.getLayoutParams();
        qr.topMargin = compact ? 0 : dp(16);
        // Allow for the card margin, top padding, and a small gap beneath the image.
        qr.width = qr.height = Math.max(dp(144), Math.min(dp(232), height - dp(36)));
        inviteQrImage.setLayoutParams(qr);
    }

    private void switchInviteMode(InviteMode mode, boolean animate) {
        if (link != null) { link.close(); link = null; }
        page++;
        inside = true;
        chatting = false;
        host = true;
        inviteMode = mode;
        guestInvite = (mode == InviteMode.BLE_GUEST);
        ((ScrollView) currentScreen.findViewById(R.id.invite_scroll)).scrollTo(0, 0);
        styleInviteTabs(animate);

        if (mode == InviteMode.ONLINE) {
            if (animate) {
                Motion.crossfadeText(inviteQrHeading, s(R.string.nt_invite_tab_online));
                Motion.crossfadeText(inviteQrSub, s(R.string.nt_invite_online_hint));
                Motion.crossfadeText(inviteAltBtn, s(R.string.nt_invite_switch_ble));
            } else {
                inviteQrHeading.setText(s(R.string.nt_invite_tab_online));
                inviteQrSub.setText(s(R.string.nt_invite_online_hint));
                inviteAltBtn.setText(s(R.string.nt_invite_switch_ble));
            }
            wireXmlNav(inviteAltBtn, R.color.nt_shadow_ink, Motion.TAP, () -> openInviteScreen(InviteMode.BLE_APP));

            if (!AppPrefs.relayEnabled(this)) {
                Motion.show(inviteLoadingBox, false);
                Motion.show(inviteQrCard, false);
                if (animate) Motion.crossfadeText(inviteNoticeText, s(R.string.nt_invite_relay_disabled));
                else inviteNoticeText.setText(s(R.string.nt_invite_relay_disabled));
                return;
            }
            if (animate) Motion.crossfadeText(inviteNoticeText, s(R.string.nt_invite_online_consent));
            else inviteNoticeText.setText(s(R.string.nt_invite_online_consent));
            inviteLoadingText.setText(s(R.string.nt_invite_creating));
            Motion.show(inviteQrCard, false);
            Motion.show(inviteLoadingBox, true);

            RelayLink relay = new RelayLink(AppPrefs.serverWebBase(this), this, true, language);
            link = relay;
            relay.beginHost();
        } else {
            String head = s(mode == InviteMode.BLE_GUEST ? R.string.nt_invite_tab_ble_guest : R.string.nt_invite_tab_ble_app);
            String sub = s(mode == InviteMode.BLE_GUEST ? R.string.nt_invite_ble_guest_hint : R.string.nt_invite_ble_hint);
            if (animate) {
                Motion.crossfadeText(inviteQrHeading, head);
                Motion.crossfadeText(inviteQrSub, sub);
                Motion.crossfadeText(inviteNoticeText, s(R.string.nt_invite_in_person_only));
                Motion.crossfadeText(inviteAltBtn, s(R.string.nt_invite_switch_local));
            } else {
                inviteQrHeading.setText(head);
                inviteQrSub.setText(sub);
                inviteNoticeText.setText(s(R.string.nt_invite_in_person_only));
                inviteAltBtn.setText(s(R.string.nt_invite_switch_local));
            }
            wireXmlNav(inviteAltBtn, R.color.nt_shadow_ink, Motion.TAP, () -> {
                if (link != null) { link.close(); link = null; }
                sharedPage();
            });
            inviteLoadingText.setText(s(R.string.nt_invite_creating));
            Motion.show(inviteQrCard, false);
            Motion.show(inviteLoadingBox, true);
            prepare();
        }
    }

    private void styleInviteTabs(boolean animate) {
        TextView[] tabs = {inviteTabOnline, inviteTabBleGuest, inviteTabBleApp};
        InviteMode[] modes = {InviteMode.ONLINE, InviteMode.BLE_GUEST, InviteMode.BLE_APP};
        TextView selected = tabs[0];
        for (int i = 0; i < tabs.length; i++) {
            boolean sel = modes[i] == inviteMode;
            if (sel) selected = tabs[i];
            tabs[i].setSelected(sel);
            tabs[i].setTextColor(c(sel ? R.color.nt_primary : R.color.nt_soft));
            tabs[i].setTypeface(Typeface.create("sans-serif", sel ? Typeface.BOLD : Typeface.NORMAL));
        }
        if (inviteTabIndicator == null) return;
        final TextView target = selected;
        Runnable positionIndicator = () -> {
            if (inviteTabIndicator == null || target.getWidth() == 0) return;
            ViewGroup.LayoutParams lp = inviteTabIndicator.getLayoutParams();
            boolean firstMeasure = lp.width == 0;
            if (lp.width != target.getWidth()) {
                lp.width = target.getWidth();
                inviteTabIndicator.setLayoutParams(lp);
            }
            float x = target.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                    ? target.getRight() - ((View) target.getParent()).getWidth() : target.getLeft();
            inviteTabIndicator.animate().cancel();
            if (animate && !firstMeasure && Motion.enabled(this)) {
                inviteTabIndicator.animate().translationX(x).setDuration(Motion.duration(this, Motion.BASE))
                        .setInterpolator(Motion.decelerate()).start();
            } else {
                inviteTabIndicator.setTranslationX(x);
            }
        };
        if (target.getWidth() > 0) positionIndicator.run();
        else target.post(positionIndicator);
    }

    private void renderInviteQr(String content, int ttlSec) {
        if (inviteQrImage == null || inviteQrCard == null) return;
        Motion.show(inviteLoadingBox, false);
        Motion.show(inviteRefreshBtn, false);
        try {
            inviteQrImage.animate().cancel();
            inviteQrImage.setImageBitmap(QrCamera.draw(content));
            inviteQrImage.setAlpha(1f);
        } catch (Exception ex) {
            Motion.crossfadeText(inviteNoticeText, s(R.string.nt_invite_server_fail));
            return;
        }
        Motion.popIn(inviteQrCard);
        long token = page;
        long until = SystemClock.elapsedRealtime() + ttlSec * 1000L;
        main.post(new Runnable() {
            @Override public void run() {
                if (page != token || inviteTimerText == null) return;
                long seconds = Math.max(0, (until - SystemClock.elapsedRealtime() + 999) / 1000);
                if (seconds > 0) {
                    inviteTimerText.setText(s(R.string.nt_invite_waiting_sec, seconds));
                    main.postDelayed(this, Math.max(1, until - SystemClock.elapsedRealtime() - (seconds - 1) * 1000));
                } else {
                    Motion.crossfadeText(inviteTimerText, s(R.string.nt_invite_expired));
                    if (inviteQrImage != null) {
                        if (Motion.enabled(MainActivity.this)) {
                            inviteQrImage.animate().alpha(0.18f).setDuration(Motion.duration(MainActivity.this, Motion.BASE)).start();
                        } else {
                            inviteQrImage.setAlpha(0.18f);
                        }
                    }
                    if (inviteRefreshBtn != null) Motion.show(inviteRefreshBtn, true);
                }
            }
        });
    }

    // ====================== RELAY CALLBACKS ======================

    @Override public void onRelayStage(String stage) {
        if (inviteLoadingText != null && inviteLoadingBox != null) {
            Motion.show(inviteLoadingBox, true);
            Motion.crossfadeText(inviteLoadingText, "handshake".equals(stage)
                    ? s(R.string.nt_scan_joining_online) : s(R.string.nt_invite_creating));
        } else if (heading != null) {
            Motion.crossfadeText(heading, s(R.string.nt_scan_joining_online));
        }
    }

    @Override public void onRelayInvite(String url, int ttlSec) {
        renderInviteQr(url, ttlSec);
    }

    @Override public void onRelayReady(String peer, long elapsedMs, boolean asHost, boolean transAvailable) {
        serverTransAvailable = transAvailable;
        onlineTransInSession = AppPrefs.onlineTranslationEnabled(this);
        relayDisconnected = false;
        ready(peer, elapsedMs, asHost);
    }

    @Override public void onRelayIncoming(int id, String message) {
        incoming(id, message);
    }

    @Override public void onRelayTranslation(int id, String value, boolean opusUsed) {
        translation(id, value, opusUsed);
    }

    @Override public void onRelayBackup(int id) {
        backup(id);
    }

    @Override public void onRelayReceipt(int id) {
        receipt(id);
    }

    @Override public void onRelayClosed(boolean wasReady, String reason, String code) {
        if ("local".equals(reason)) {
            if (link != null) { link.close(); link = null; }
            chatting = false;
            String wanted = afterChatLanguage;
            afterChatLanguage = null;
            if (wanted == null) { home(); return; }
            editingLanguage = language;
            editingTrips.clear();
            editingTrips.addAll(trips);
            if (!Wire.model(language).equals(Wire.model(wanted))) editingTrips.add(wanted);
            languagePage();
            return;
        }
        if (wasReady && !"left".equals(reason)) {
            // RED LINE: WSS disconnected mid-chat -> keep history & draft, mark unconfirmed as unknown!
            if (link != null) { link.close(); link = null; }
            onlineTranslator.cancelAll();
            relayDisconnected = true;
            for (ChatLine row : incoming.values()) {
                row.onlineRequest = null;
                row.updateRetry();
                if (!row.finished && row.note.getVisibility() == View.VISIBLE) row.render(null, "none");
            }
            for (ChatLine row : outgoing.values()) {
                if (!row.finished && row.note.getVisibility() == View.VISIBLE) row.render(null, "none");
            }
            for (TextView tv : receipts.values()) {
                tv.setTextColor(c(R.color.nt_rust));
                Motion.crossfadeText(tv, s(R.string.nt_chat_delivery_unknown));
            }
            receipts.clear();
            times.clear();
            showDisconnectBanner();
            updateControls();
            return;
        }
        if (!wasReady && inviteQrCard != null) {
            page++; // Invalidate the countdown before showing a terminal error.
            // Stay on invite screen with clear fallback
            if (link != null) { link.close(); link = null; }
            Motion.show(inviteLoadingBox, false);
            Motion.show(inviteQrCard, true);
            if (inviteQrImage != null) inviteQrImage.setAlpha(0.18f);
            if (inviteTimerText != null) {
                Motion.crossfadeText(inviteTimerText, "ROOM_EXPIRED".equals(code)
                        ? s(R.string.nt_invite_expired) : s(R.string.nt_invite_server_fail));
            }
            if (inviteRefreshBtn != null) Motion.show(inviteRefreshBtn, true);
            return;
        }
        ended("left".equals(reason) ? BleLink.Problem.LEFT : BleLink.Problem.LOST, 0);
    }

    private void showDisconnectBanner() {
        if (chatBanner == null) return;
        chatBanner.setText(s(R.string.nt_chat_disconnected_banner));
        chatBanner.setBackgroundResource(R.drawable.bg_banner);
        chatBanner.setTextColor(c(R.color.nt_rust));
        Motion.slideDown(chatBanner);
        chatBanner.setOnClickListener(v -> {
            Motion.haptic(v, Motion.TAP);
            dialog = new AlertDialog.Builder(this)
                    .setTitle(s(R.string.nt_chat_reconnect_new_code))
                    .setMessage(s(R.string.nt_chat_disconnected_banner))
                    .setPositiveButton(s(R.string.nt_invite_tab_online), (d, w) -> {
                        chatting = false;
                        openInviteScreen(InviteMode.ONLINE);
                    })
                    .setNeutralButton(s(R.string.nt_home_face_to_face), (d, w) -> {
                        chatting = false;
                        sharedPage();
                    })
                    .setNegativeButton(s(R.string.nt_invite_switch_ble), (d, w) -> {
                        chatting = false;
                        openInviteScreen(InviteMode.BLE_APP);
                    })
                    .show();
        });
    }

    // ====================== DOWNLOAD CODE & SETTINGS ======================

    private String defaultPartner() {
        for (String tag : trips) if (canUseOpus(language, tag) || (packs != null && packs.canTranslate(language, tag))) return tag;
        return "en".equals(language) ? "zh-Hans" : "en";
    }

    private ImageView codeView(String value, String description) throws Exception {
        ImageView qr = new ImageView(this);
        qr.setMaxWidth(dp(290));
        qr.setMaxHeight(dp(290));
        qr.setContentDescription(description);
        qr.setBackgroundResource(R.drawable.bg_qr_surface);
        qr.setPadding(dp(10), dp(10), dp(10), dp(10));
        qr.setAdjustViewBounds(true);
        qr.setImageBitmap(QrCamera.draw(value));
        return qr;
    }

    private void downloadCode() {
        inside = true;
        LinearLayout l = page(true, false);
        top(l, s(R.string.nt_home_share_app));
        flex(l, new Space(this));
        line(l, t("扫码下载 NearTalk", "NearTalk for Android"), 22, c(R.color.nt_ink), true, 12);
        line(l, t("适用于安卓与鸿蒙手机", "Scan to download APK"), 14, c(R.color.nt_soft), false, 6);
        try { add(l, codeView(GuestLink.DOWNLOAD, "NearTalk APK"), WRAP_CONTENT, WRAP_CONTENT, 20); }
        catch (Exception e) { line(l, t("二维码不可用，请分享链接", "Share the link instead"), 15, c(R.color.nt_rust), true, 10); }
        TextView address = line(l, GuestLink.DOWNLOAD, 13, c(R.color.nt_brand), false, 14);
        address.setTextIsSelectable(true);
        flex(l, new Space(this));
        add(l, action(s(R.string.nt_home_share_app), Artwork.SHARE, true, () -> {
            Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT, "NearTalk · Android\n" + GuestLink.DOWNLOAD);
            try { startActivity(Intent.createChooser(share, s(R.string.nt_home_share_app))); }
            catch (ActivityNotFoundException e) { Toast.makeText(this, GuestLink.DOWNLOAD, Toast.LENGTH_SHORT).show(); }
        }), MATCH_PARENT, WRAP_CONTENT, 18);
    }

    private void loadSettings() {
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        Set<String> savedTrips = prefs.getStringSet("trips", Collections.emptySet());
        for (String tag : Wire.LANGS) {
            if (savedTrips.contains(tag) && !Wire.model(tag).equals(Wire.model(language))) trips.add(tag);
        }
        saveRequested = prefs.getBoolean("prepare", false);
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                getAssets().open("destinations.txt"), java.nio.charset.StandardCharsets.UTF_8))) {
            String row;
            while ((row = r.readLine()) != null) {
                String[] fields = row.split(" ");
                countries.put(fields[0], Arrays.copyOfRange(fields, 1, fields.length));
            }
        } catch (java.io.IOException ignored) {}
        opus = ModelPack.get(this, ModelFiles.Type.OPUS);
        opusEngine = new OpusEngine(this, opus);
        opus.watch(opusListener);
        packs = new OfflinePacks(this);
        packs.observe(this::packStatus);
        if (themeChange.pending) {
            suppressWindowTransition();
            homePartner = themeChange.partner;
            serverReachable = themeChange.relayAvailable;
            serverTransAvailable = themeChange.translationAvailable;
            if (themeChange.editingLanguage != null) {
                editingLanguage = themeChange.editingLanguage;
                editingTrips.addAll(themeChange.editingTrips);
                languagePage();
                int offset = themeChange.scrollY;
                ScrollView list = settingsScroll;
                OneShotPreDrawListener.add(list, () -> list.scrollTo(0, offset));
            } else home();
            themeChange.reveal(root);
        } else home();
        packs.refresh(() -> {
            modelsChecked = true;
            if (saveRequested) packs.enqueue(selected(language, trips), false, false);
            updateHomeBadge();
        });
    }

    private static LinkedHashSet<String> selected(String main, Collection<String> chosen) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        result.add(main);
        result.addAll(chosen);
        return result;
    }

    private String modelName(String tag) { return modelName(tag, Wire.display(tag)); }
    private String modelName(String tag, String nativeName) {
        if (tag.equals("zh-Hans")) return t("简体中文", "Chinese (简体)");
        if (tag.equals("zh-Hant")) return t("繁体中文", "Chinese (繁體)");
        String localized = Locale.forLanguageTag(tag).getDisplayLanguage(zh ? Locale.SIMPLIFIED_CHINESE : Locale.ENGLISH);
        return localized.equalsIgnoreCase(nativeName) ? nativeName : localized + " · " + nativeName;
    }

    private String stateText(String tag) {
        return switch (packs.status(tag)) {
            case BUILTIN -> t("已内置", "Built in");
            case READY -> t("离线可用", "Ready");
            case FETCHING -> t("下载中…", "Downloading…");
            case QUEUED -> t("排队中", "Queued");
            case WAITING -> packs.waitsForWifi(tag) ? t("等待 Wi-Fi", "Waiting for Wi-Fi") : t("等待网络", "Waiting for network");
            case REMOVING -> t("删除中…", "Deleting…");
            case FAILED -> t("失败，请重试", "Retry needed");
            case MISSING -> t("未下载", "Not installed");
        };
    }

    private void opusCard(LinearLayout panel) {
        LinearLayout box = stack(true);
        box.setPadding(dp(14), dp(10), dp(12), dp(10));
        box.setMinimumHeight(dp(56));
        add(box, art(Artwork.LANGUAGE, c(R.color.nt_brand)), dp(21), dp(21), 0);
        space(box, 10);
        flex(box, label(t("中英互译 · OPUS-MT", "EN ↔ ZH · OPUS-MT"), 15, c(R.color.nt_ink), true));
        space(box, 5);
        LinearLayout copy = stack(false);
        opusStatus = label("", 13, c(R.color.nt_brand), false);
        opusStatus.setGravity(Gravity.END);
        opusStatus.setMaxWidth(dp(118));
        add(copy, opusStatus, WRAP_CONTENT, WRAP_CONTENT, 0);
        opusProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        opusProgress.setMax(100);
        add(copy, opusProgress, MATCH_PARENT, dp(5), 3);
        add(box, copy, WRAP_CONTENT, WRAP_CONTENT, 0);
        space(box, 6);
        add(box, art(Artwork.NEXT, c(R.color.nt_soft)), dp(17), dp(17), 0);
        clickable(box, c(R.color.nt_surface), 18, c(R.color.nt_line), this::manageOpus);
        add(panel, box, MATCH_PARENT, WRAP_CONTENT, 9);
    }

    private String opusInfo() {
        return switch (opus.state()) {
            case CHECKING -> t("校验中…", "Checking…");
            case PREPARING -> t("准备中 ", "Preparing ") + opus.progress() + "%";
            case READY -> t("已启用", "Ready");
            case DISABLED -> t("已停用", "Off");
            case REMOVING -> t("移除中…", "Removing…");
            case ABSENT -> opus.bundled() ? t("恢复", "Restore") : "226 MB";
            case SPACE -> t("空间不足", "Low storage");
            case OFFLINE -> t("等待联网", "Offline");
            case CANCELLED -> t("已暂停", "Paused");
            case FAILED -> t("点按重试", "Retry");
        };
    }

    private void manageOpus() {
        if (opus.busy()) {
            if (opus.state() == ModelPack.State.PREPARING) opus.stop();
            return;
        }
        boolean installed = opus.ready() || opus.state() == ModelPack.State.DISABLED;
        boolean metered = !opus.bundled() && !packs.onWifi();
        String description = t("OPUS-MT · Helsinki-NLP\n支持简体中文与英语双向离线翻译。", "OPUS-MT · Helsinki-NLP\nOffline English and Simplified Chinese translation.");
        AlertDialog.Builder sheet = new AlertDialog.Builder(this).setTitle(t("中英高质量离线翻译", "OPUS-MT offline translation"));
        if (installed) {
            sheet.setPositiveButton(opus.ready() ? t("停用", "Turn off") : t("启用", "Turn on"), (d, w) -> opus.enable(!opus.ready()));
        } else {
            if (opus.bundled()) description += "\n\n" + t("从安装包离线解压，约占 218 MiB。", "Restore 218 MiB from this APK without internet.");
            else description += "\n\n" + t("从 Hugging Face 下载约 226 MB。", "Download about 226 MB from Hugging Face.");
            sheet.setPositiveButton(opus.bundled() ? t("恢复", "Restore") : (metered ? t("允许流量下载", "Use mobile data") : t("下载并启用", "Download")),
                    (d, w) -> opus.prepare(metered));
        }
        if (opus.hasFiles()) {
            sheet.setNeutralButton(t("删除文件", "Remove files"), (d, w) ->
                    dialog = new AlertDialog.Builder(this).setTitle(t("删除 OPUS-MT 离线包？", "Remove OPUS-MT files?"))
                            .setPositiveButton(t("删除", "Remove"), (q, v) -> { opusEngine.release(); opus.erase(); })
                            .setNegativeButton(s(R.string.nt_settings_cancel), null).show());
        }
        dialog = sheet.setMessage(description).setNegativeButton(s(R.string.nt_settings_close), null).show();
    }

    private void updateOpusCard() {
        if (opusStatus == null) return;
        if (opus.state() == ModelPack.State.PREPARING) opusStatus.setText(opusInfo());
        else Motion.crossfadeText(opusStatus, opusInfo());
        Motion.show(opusProgress, opus.state() == ModelPack.State.PREPARING);
        Motion.progress(opusProgress, opus.progress());
    }

    private void packStatus() {
        updateOpusCard();
        updateHomeBadge();
        if (shared != null) shared.refresh();
        if (packSummary != null) {
            String status = "";
            boolean failed = false, busy = false, waiting = false;
            for (String tag : selected(language, trips)) {
                OfflinePacks.Status state = packs.status(tag);
                if (state == OfflinePacks.Status.FAILED) failed = true;
                if (state == OfflinePacks.Status.FETCHING || state == OfflinePacks.Status.QUEUED) busy = true;
                if (state == OfflinePacks.Status.WAITING) waiting = true;
            }
            if (busy) status = t("离线包下载中…", "Downloading packs…");
            else if (waiting) status = t("离线包等待联网", "Packs waiting for network");
            else if (failed && saveRequested) status = t("下载失败 · 点按重试", "Download failed · Retry");
            else if (opus.state() == ModelPack.State.PREPARING)
                status = t("准备中英离线模型 ", "Preparing OPUS-MT ") + opus.progress() + "%";
            else if (modelsChecked && !opus.busy() && !packs.ready(language) && !(opus.ready() && language.equals("zh-Hans")))
                status = s(R.string.nt_home_pack_missing);
            packSummary.setTextColor(failed && saveRequested ? c(R.color.nt_rust) : c(R.color.nt_banner_ink));
            if (!status.isEmpty()) packSummary.setText(status);
            Motion.show(packSummary, !status.isEmpty());
        }
        for (Map.Entry<String, TextView> row : packLabels.entrySet()) {
            String tag = row.getKey();
            boolean enhanced = opus.ready() && tag.equals("zh-Hans") && usesEnglishPair();
            Motion.crossfadeText(row.getValue(), enhanced ? t("中英可用", "EN–ZH ready") : stateText(tag));
            row.getValue().setTextColor(!enhanced && packs.status(tag) == OfflinePacks.Status.FAILED ? c(R.color.nt_rust) : c(R.color.nt_brand));
        }
        if (settingsStatus != null) {
            int n = missing();
            boolean optional = opus.ready() && usesEnglishPair();
            boolean retry = false;
            for (String tag : selected(editingLanguage, editingTrips))
                if (packs.status(tag) == OfflinePacks.Status.FAILED) retry = true;
            boolean havePacks = n == 0 || optional;
            String download = (retry ? t("重试下载", "Try again") : t("下载标准包", "Get standard packs")) + " · " + (30 * n) + " MB";
            String primary = s(R.string.nt_settings_save);
            if (!havePacks) primary = t("保存并下载", "Save & download") + " · " + n * 30 + " MB";
            Motion.crossfadeText(saveChoice, primary);
            View primaryTarget = saveButton != null ? saveButton : saveChoice;
            primaryTarget.setOnClickListener(v -> {
                Motion.haptic(v, Motion.CONFIRM);
                if (havePacks) persist(n == 0 && saveRequested, false);
                else saveLanguages();
            });
            if (n != 0) {
                String altText = havePacks ? download : t("仅保存语言", "Save without downloading");
                if (alternateChoice.getVisibility() != View.VISIBLE) {
                    alternateChoice.setText(altText);
                    Motion.show(alternateChoice, true);
                } else {
                    Motion.crossfadeText(alternateChoice, altText);
                }
            } else {
                Motion.show(alternateChoice, false);
            }
            alternateChoice.setOnClickListener(v -> {
                Motion.haptic(v, Motion.TAP);
                if (havePacks) saveLanguages();
                else persist(false, false);
            });
            settingsStatus.setText(t("部分语言包未下载成功", "Some downloads failed"));
            Motion.show(settingsStatus, retry && !optional);
        }
    }

    private boolean usesEnglishPair() {
        if (!editingLanguage.equals("zh-Hans") && !editingLanguage.equals("en")) return false;
        for (String tag : editingTrips) if (!Conversation.opusPair(editingLanguage, tag)) return false;
        return true;
    }

    private int missing() {
        Set<String> needed = new HashSet<>();
        for (String tag : selected(editingLanguage, editingTrips)) if (!packs.ready(tag)) needed.add(Wire.model(tag));
        return needed.size();
    }

    private void openSettings() {
        editingLanguage = language;
        editingTrips.clear();
        editingTrips.addAll(trips);
        languagePage();
    }

    private LinearLayout languageRow(String tag, boolean preferred) {
        LinearLayout row = stack(true);
        row.setPadding(dp(14), dp(10), dp(8), dp(10));
        row.setMinimumHeight(dp(58));
        LinearLayout text = stack(false);
        text.setGravity(Gravity.START);
        add(text, label(modelName(tag), 16, c(R.color.nt_ink), true), MATCH_PARENT, WRAP_CONTENT, 0);
        TextView state = label(stateText(tag), 12, c(R.color.nt_brand), false);
        packLabels.put(tag, state);
        add(text, state, MATCH_PARENT, WRAP_CONTENT, 4);
        flex(row, text);
        if (preferred) {
            add(row, art(Artwork.NEXT, c(R.color.nt_brand)), dp(20), dp(20), 0);
            space(row, 8);
            clickable(row, c(R.color.nt_surface), 16, c(R.color.nt_line), () -> pick(false));
        } else {
            add(row, iconButton(Artwork.CLOSE, "Remove", () -> {
                editingTrips.remove(tag);
                packLabels.remove(tag);
                if (row.getParent() instanceof ViewGroup parent) {
                    Motion.beginLayout(parent);
                    parent.removeView(row);
                    packStatus();
                } else {
                    languagePage();
                }
            }), dp(44), dp(44), 0);
            row.setBackground(shape(c(R.color.nt_surface), 16, c(R.color.nt_line)));
        }
        return row;
    }

    private View settingToggleRow(String title, String subtitle, boolean initialChecked,
                                  java.util.function.Consumer<Boolean> onToggle) {
        LinearLayout row = stack(true);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setMinimumHeight(dp(58));
        LinearLayout copy = stack(false);
        copy.setGravity(Gravity.START);
        add(copy, label(title, 15, c(R.color.nt_ink), true), MATCH_PARENT, WRAP_CONTENT, 0);
        if (subtitle != null && !subtitle.isEmpty()) {
            add(copy, label(subtitle, 12, c(R.color.nt_soft), false), MATCH_PARENT, WRAP_CONTENT, 4);
        }
        flex(row, copy);
        space(row, 12);
        ToggleSwitch toggle = new ToggleSwitch(this, initialChecked);
        toggle.setContentDescription(title);
        add(row, toggle, dp(50), dp(28), 0);
        clickable(row, c(R.color.nt_surface), 16, c(R.color.nt_line), () -> {
            boolean next = !toggle.isChecked();
            toggle.setChecked(next, true);
            onToggle.accept(next);
        });
        return row;
    }

    private void languagePage() {
        settings = true;
        inside = true;
        LinearLayout l = page(false, false);
        l.setClipChildren(true);
        l.setClipToPadding(true);
        top(l, s(R.string.nt_settings_title));
        add(l, new View(this), MATCH_PARENT, dp(1), 4).setBackgroundColor(c(R.color.nt_line));

        ScrollView list = settingsScroll = new ScrollView(this);
        list.setVerticalScrollBarEnabled(false);
        list.setClipChildren(true);
        list.setClipToPadding(true);
        list.setOutlineProvider(ViewOutlineProvider.BOUNDS);
        list.setClipToOutline(true);
        LinearLayout panel = stack(false);
        panel.setPadding(dp(2), dp(4), dp(2), dp(14));
        list.addView(panel, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        flex(l, list);

        // UI Language & Theme section
        add(panel, label(s(R.string.nt_settings_ui_lang) + " & " + s(R.string.nt_settings_theme), 14, c(R.color.nt_soft), true), MATCH_PARENT, WRAP_CONTENT, 10);
        LinearLayout uiRow = stack(true);
        flex(uiRow, smallAction(AppPrefs.uiLanguageDisplay(AppPrefs.uiLanguage(this)), Artwork.LANGUAGE,
                c(R.color.nt_surface), c(R.color.nt_ink), c(R.color.nt_line), this::showUiLanguageDialog));
        space(uiRow, 8);
        String themeLabel = switch (AppPrefs.themeMode(this)) {
            case "light" -> s(R.string.nt_settings_theme_light);
            case "dark" -> s(R.string.nt_settings_theme_dark);
            default -> s(R.string.nt_settings_theme_system);
        };
        flex(uiRow, smallAction(themeLabel, -1, c(R.color.nt_surface), c(R.color.nt_ink), c(R.color.nt_line), this::showThemeDialog));
        add(panel, uiRow, MATCH_PARENT, WRAP_CONTENT, 8);

        // Online Relay & Translation section
        add(panel, label(s(R.string.nt_settings_relay_section), 14, c(R.color.nt_soft), true), MATCH_PARENT, WRAP_CONTENT, 18);
        boolean relayOn = AppPrefs.relayEnabled(this);
        add(panel, settingToggleRow(s(R.string.nt_settings_relay_enable), AppPrefs.serverWebBase(this), relayOn,
                next -> AppPrefs.setRelayEnabled(this, next)), MATCH_PARENT, WRAP_CONTENT, 8);

        boolean onlineTrOn = AppPrefs.onlineTranslationEnabled(this);
        add(panel, settingToggleRow(s(R.string.nt_settings_online_trans), s(R.string.nt_settings_online_privacy), onlineTrOn,
                next -> AppPrefs.setOnlineTranslationEnabled(this, next)), MATCH_PARENT, WRAP_CONTENT, 8);

        add(panel, smallAction(s(R.string.nt_settings_relay_url), -1, c(R.color.nt_surface), c(R.color.nt_brand), c(R.color.nt_line), this::editServerUrlDialog),
                MATCH_PARENT, WRAP_CONTENT, 8);

        // Chat languages & offline packs
        add(panel, label(s(R.string.nt_settings_my_lang), 14, c(R.color.nt_soft), true), MATCH_PARENT, WRAP_CONTENT, 18);
        add(panel, languageRow(editingLanguage, true), MATCH_PARENT, WRAP_CONTENT, 8);
        add(panel, label(s(R.string.nt_settings_travel_langs), 14, c(R.color.nt_soft), true), MATCH_PARENT, WRAP_CONTENT, 18);
        for (String tag : editingTrips) add(panel, languageRow(tag, false), MATCH_PARENT, WRAP_CONTENT, 8);
        LinearLayout addTrip = stack(true);
        flex(addTrip, smallAction(t("选目的地", "Destination"), Artwork.CASE, c(R.color.nt_rail), c(R.color.nt_active), 0, () -> pick(true)));
        space(addTrip, 8);
        flex(addTrip, smallAction(t("添加语言", "Add languages"), Artwork.ADD, c(R.color.nt_rail), c(R.color.nt_active), 0,
                () -> multi(s(R.string.nt_settings_travel_langs), Wire.LANGS, false)));
        add(panel, addTrip, MATCH_PARENT, WRAP_CONTENT, 8);

        add(panel, label(s(R.string.nt_settings_offline_packs), 14, c(R.color.nt_soft), true), MATCH_PARENT, WRAP_CONTENT, 18);
        opusCard(panel);
        add(panel, voice.settingsCard(), MATCH_PARENT, WRAP_CONTENT, 8);
        LinearLayout tools = stack(true);
        flex(tools, smallAction(t("已下载", "My packs"), -1, Color.TRANSPARENT, c(R.color.nt_brand), 0, this::installed));
        add(tools, new View(this), dp(1), dp(16), 0).setBackgroundColor(c(R.color.nt_line));
        flex(tools, smallAction(t("翻译说明", "About"), -1, Color.TRANSPARENT, c(R.color.nt_brand), 0, this::aboutTranslation));
        add(panel, tools, MATCH_PARENT, WRAP_CONTENT, 8);

        add(l, new View(this), MATCH_PARENT, dp(1), 0).setBackgroundColor(c(R.color.nt_line));
        LinearLayout footer = stack(false);
        footer.setBackgroundColor(c(R.color.nt_page));
        footer.setPadding(0, dp(8), 0, dp(4));
        settingsStatus = line(footer, "", 13, c(R.color.nt_rust), false, 0);
        settingsStatus.setPadding(dp(4), dp(2), dp(4), dp(4));
        FrameLayout saveWrap = new FrameLayout(this);
        saveWrap.setMinimumHeight(dp(52));
        saveWrap.setPadding(dp(12), dp(12), dp(12), dp(12));
        saveChoice = label("", 16, c(R.color.nt_primary_on), true);
        saveChoice.setGravity(Gravity.CENTER);
        saveWrap.addView(saveChoice, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER));
        clickable(saveWrap, c(R.color.nt_primary), 17, 0, this::saveLanguages);
        saveButton = saveWrap;
        add(footer, saveWrap, MATCH_PARENT, WRAP_CONTENT, 4);
        alternateChoice = line(footer, "", 14, c(R.color.nt_brand), true, 4);
        alternateChoice.setMinimumHeight(dp(44));
        alternateChoice.setPadding(dp(8), dp(8), dp(8), dp(8));
        clickable(alternateChoice, Color.TRANSPARENT, 17, 0, () -> persist(false, false));
        add(l, footer, MATCH_PARENT, WRAP_CONTENT, 0);
        packStatus();
    }

    private void changeTheme(String mode) {
        if (themeChange.pending || mode.equals(AppPrefs.themeMode(this))) return;
        themeChange.partner = homePartner;
        themeChange.relayAvailable = serverReachable;
        themeChange.translationAvailable = serverTransAvailable;
        if (settings && settingsScroll != null) {
            themeChange.editingLanguage = editingLanguage;
            themeChange.editingTrips.addAll(editingTrips);
            themeChange.scrollY = settingsScroll.getScrollY();
        }
        themeChange.capture(root);
        AppPrefs.setThemeMode(this, mode);
        recreate();
        suppressWindowTransition();
    }

    private void showThemeDialog() {
        String[] labels = {s(R.string.nt_settings_theme_system), s(R.string.nt_settings_theme_light), s(R.string.nt_settings_theme_dark)};
        String[] values = {"system", "light", "dark"};
        int checked = Arrays.asList(values).indexOf(AppPrefs.themeMode(this));
        dialog = new AlertDialog.Builder(this)
                .setTitle(s(R.string.nt_settings_theme))
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    changeTheme(values[which]);
                })
                .setNegativeButton(s(R.string.nt_settings_cancel), null)
                .show();
    }

    private void editServerUrlDialog() {
        EditText edit = new EditText(this);
        edit.setText(AppPrefs.serverWebBase(this));
        edit.setSingleLine(true);
        edit.setPadding(dp(18), dp(14), dp(18), dp(14));
        dialog = new AlertDialog.Builder(this)
                .setTitle(s(R.string.nt_settings_relay_url))
                .setView(edit)
                .setPositiveButton(s(R.string.nt_settings_save), (d, w) -> {
                    AppPrefs.setServerWebBase(this, edit.getText().toString());
                    languagePage();
                })
                .setNegativeButton(s(R.string.nt_settings_cancel), null)
                .show();
    }

    private void saveLanguages() {
        if (missing() > 0 && !packs.onWifi() && packs.online()) {
            dialog = new AlertDialog.Builder(this).setTitle(t("当前网络可能计费", "No unmetered Wi-Fi"))
                    .setMessage(t("本次下载约使用 " + 30 * missing() + " MB 流量。", "These packs may use about " + 30 * missing() + " MB."))
                    .setPositiveButton(t("允许流量", "Use data"), (d, w) -> persist(true, true))
                    .setNegativeButton(t("等 Wi-Fi", "Wait for Wi-Fi"), (d, w) -> persist(true, false)).show();
        } else persist(true, false);
    }

    private void persist(boolean download, boolean cellular) {
        language = editingLanguage;
        trips.clear();
        trips.addAll(editingTrips);
        saveRequested = download;
        getPreferences(MODE_PRIVATE).edit().putString("language", language)
                .putStringSet("trips", new LinkedHashSet<>(trips))
                .putBoolean("configured", true).putBoolean("prepare", download).apply();
        home();
        packs.prepare(download ? selected(language, trips) : Collections.emptyList(), cellular, true);
    }

    private void pick(boolean byCountry) { pick(byCountry, -1, null); }
    private void pick(boolean byCountry, int side) { pick(byCountry, side, null); }
    private void pick(boolean byCountry, int side, PhraseSheet phrases) {
        List<String> options = new ArrayList<>();
        if (byCountry) options.addAll(countries.keySet());
        else options.addAll(Arrays.asList(phrases == null ? Wire.LANGS : phrases.book.tags()));
        Map<String, String> display = new LinkedHashMap<>(), search = new HashMap<>();
        for (String key : options) {
            Locale region = byCountry ? new Locale("", key) : Locale.forLanguageTag(key);
            String name = byCountry ? region.getDisplayCountry(zh ? Locale.SIMPLIFIED_CHINESE : Locale.ENGLISH)
                    : phrases == null ? modelName(key) : modelName(key, phrases.book.name(key));
            display.put(key, name);
            search.put(key, (key + " " + name + " " + (byCountry ? region.getDisplayCountry(Locale.ENGLISH) + " " + region.getDisplayCountry(Locale.SIMPLIFIED_CHINESE) : region.getDisplayLanguage(Locale.ENGLISH) + " " + region.getDisplayLanguage(Locale.SIMPLIFIED_CHINESE))).toLowerCase(Locale.ROOT));
        }
        if (byCountry) {
            java.text.Collator order = java.text.Collator.getInstance(zh ? Locale.SIMPLIFIED_CHINESE : Locale.ENGLISH);
            options.sort((x, y) -> order.compare(display.get(x), display.get(y)));
        }
        List<String> shown = new ArrayList<>(options);
        LinearLayout container = stack(false);
        EditText field = new EditText(this);
        field.setHint(byCountry ? t("搜索国家或地区", "Find a country or region") : t("搜索语言", "Search languages"));
        field.setSingleLine();
        field.setTextSize(16);
        field.setPadding(dp(14), dp(11), dp(14), dp(11));
        field.setBackground(shape(c(R.color.nt_page), 15, c(R.color.nt_line)));
        field.setTextColor(c(R.color.nt_ink));
        field.setHintTextColor(c(R.color.nt_soft));
        LinearLayout.LayoutParams searchBox = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        searchBox.setMargins(dp(16), dp(12), dp(16), dp(6));
        container.addView(field, searchBox);
        ListView list = new ListView(this);
        ArrayAdapter<String> items = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        for (String key : shown) items.add(display.get(key));
        list.setAdapter(items);
        list.setDividerHeight(0);
        add(container, list, MATCH_PARENT, dp(320), 0);
        field.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void afterTextChanged(android.text.Editable text) {}
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                String query = value.toString().toLowerCase(Locale.ROOT).trim();
                shown.clear(); items.setNotifyOnChange(false); items.clear();
                for (String key : options) if (search.get(key).contains(query)) { shown.add(key); items.add(display.get(key)); }
                items.notifyDataSetChanged();
            }
        });
        AlertDialog picker = new AlertDialog.Builder(this)
                .setTitle(byCountry ? t("选择目的地", "Destination") : side < 0 ? s(R.string.nt_settings_my_lang) : t("选择语言", "Choose language"))
                .setView(container).setNegativeButton(s(R.string.nt_settings_cancel), null).create();
        languagePicker = picker;
        picker.setOnDismissListener(d -> { if (languagePicker == picker) languagePicker = null; });
        picker.show();
        list.setOnItemClickListener((v, row, index, id) -> {
            if (index < 0 || index >= shown.size() || languagePicker != picker) return;
            String key = shown.get(index);
            picker.dismiss();
            if (phrases != null) phrases.set(side, key);
            else if (side >= 0 && shared != null) shared.choose(side, key);
            else if (byCountry) destination(key, display.get(key));
            else { editingLanguage = key; editingTrips.removeIf(tag -> Wire.model(tag).equals(Wire.model(key))); languagePage(); }
        });
    }

    private TravelPhrases readBook() throws java.io.IOException {
        try (java.io.InputStream general = getAssets().open("travel.tsv");
             java.io.InputStream extra = getAssets().open("phrase-only.tsv")) {
            return new TravelPhrases(general, extra);
        }
    }

    private void destination(String key, String name) {
        String[] choices = countries.get(key);
        try {
            TravelPhrases book = readBook();
            String local = book.forRegion(key);
            if (local != null) {
                dialog = new AlertDialog.Builder(this).setTitle(name)
                        .setMessage(book.name(local) + "\n" + t("仅提供这门语言的固定短句。", "Fixed phrases only."))
                        .setPositiveButton(s(R.string.nt_phrases_title), (d, w) -> new PhraseSheet(book, editingLanguage, local).open())
                        .setNeutralButton(t("其他语言", "Other"), (d, w) -> multi(name, choices.length == 0 ? Wire.LANGS : choices, choices.length > 0))
                        .setNegativeButton(s(R.string.nt_settings_cancel), null).show();
                return;
            }
        } catch (java.io.IOException ignored) {}
        multi(name, choices, true);
    }

    private void multi(String title, String[] candidates, boolean suggest) {
        List<String> options = new ArrayList<>();
        if (candidates != null) for (String tag : candidates)
            if (Arrays.asList(Wire.LANGS).contains(tag) && !Wire.model(tag).equals(Wire.model(editingLanguage))) options.add(tag);
        if (options.isEmpty()) {
            multi(title, Wire.LANGS, false);
            return;
        }
        String[] names = new String[options.size()];
        boolean[] checks = new boolean[names.length];
        for (int j = 0; j < names.length; j++) {
            String tag = options.get(j);
            names[j] = modelName(tag);
            checks[j] = suggest || editingTrips.contains(tag);
        }
        dialog = new AlertDialog.Builder(this).setTitle(title)
                .setMultiChoiceItems(names, checks, (d, n, set) -> checks[n] = set)
                .setPositiveButton(s(R.string.nt_settings_ok), (d, w) -> {
                    for (int j = 0; j < checks.length; j++) {
                        if (checks[j]) editingTrips.add(options.get(j));
                        else editingTrips.remove(options.get(j));
                    }
                    languagePage();
                }).setNegativeButton(s(R.string.nt_settings_cancel), null).show();
    }

    private void installed() {
        List<String> tags = packs.localTags();
        String[] names = new String[tags.size()];
        for (int i = 0; i < tags.size(); i++) names[i] = modelName(tags.get(i));
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(t("已下载的标准包", "Downloaded packs"));
        if (tags.isEmpty()) b.setMessage(t("暂无可删除的语言包。英语已内置。", "No packs to remove. English is built in."));
        else b.setItems(names, (d, index) -> {
            String tag = tags.get(index);
            dialog = new AlertDialog.Builder(this).setTitle(t("删除 ", "Remove ") + names[index] + "?")
                    .setNegativeButton(s(R.string.nt_settings_cancel), null)
                    .setPositiveButton(t("删除", "Remove"), (a, w) -> packs.delete(tag, () -> {
                        saveRequested = false;
                        getPreferences(MODE_PRIVATE).edit().putBoolean("prepare", false).apply();
                        if (settings) languagePage();
                    }, () -> Toast.makeText(this, t("删除失败", "Unable to delete"), Toast.LENGTH_SHORT).show())).show();
        });
        dialog = b.setNegativeButton(s(R.string.nt_settings_close), null).show();
    }

    private void aboutTranslation() {
        String copy = t(
                "在线翻译由自托管的 NearTalk 服务器（M2M100 418M INT8）提供，仅在联网且开启在线翻译时发送待译单句。\n\n中英离线翻译由 Helsinki-NLP OPUS-MT 提供；多语种离线标准翻译由 Google ML Kit 提供。译文可能出错，请核对原文尤其是数字、时间和否定词。",
                "Online translations run on our self-hosted NearTalk M2M100 418M INT8 server when enabled.\n\nOffline EN-ZH uses Helsinki-NLP OPUS-MT. Standard offline packs use Google ML Kit. Always verify numbers, times, and negations against the original."
        );
        TextView content = label(copy + "\n\nhttps://cloud.google.com/translate/attribution#disclaimer", 14, c(R.color.nt_ink), false);
        content.setPadding(dp(22), dp(14), dp(22), dp(10));
        android.text.util.Linkify.addLinks(content, android.text.util.Linkify.WEB_URLS);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        dialog = new AlertDialog.Builder(this).setTitle(t("翻译说明", "About translation"))
                .setView(scroll).setPositiveButton(s(R.string.nt_settings_ok), null).show();
    }

    // ====================== BLE & SCANNING ======================

    private String[] required() {
        List<String> p = new ArrayList<>();
        if (host) {
            if (Build.VERSION.SDK_INT >= 31) {
                p.add(Manifest.permission.BLUETOOTH_CONNECT);
                p.add(Manifest.permission.BLUETOOTH_ADVERTISE);
            }
        } else {
            p.add(Manifest.permission.CAMERA);
            if (Build.VERSION.SDK_INT >= 31) {
                p.add(Manifest.permission.BLUETOOTH_CONNECT);
                p.add(Manifest.permission.BLUETOOTH_SCAN);
            } else {
                p.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        }
        return p.toArray(new String[0]);
    }

    private void startScan() {
        if (asking) return;
        host = false;
        guestInvite = false;
        // Request camera first (also request BLE permissions if available; if Bluetooth is off, camera can still scan #R1 online codes!)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            asking = true;
            permissions.launch(required());
            return;
        }
        beginScanSession();
    }

    private void beginScanSession() {
        inside = true;
        BluetoothManager m = getSystemService(BluetoothManager.class);
        BluetoothAdapter a = m == null ? null : m.getAdapter();
        boolean blePermOk = Build.VERSION.SDK_INT < 31
                ? checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                : (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                   && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED);
        if (a != null && a.isEnabled() && blePermOk) {
            BleLink ble = new BleLink(this, this, false, language);
            link = ble;
            ble.begin();
        }
        scanning();
    }

    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("MissingPermission")
    private void prepare() {
        if (!host) {
            beginScanSession();
            return;
        }
        ArrayList<String> missing = new ArrayList<>();
        for (String p : required()) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
        if (!missing.isEmpty()) {
            asking = true;
            permissions.launch(missing.toArray(new String[0]));
            return;
        }
        BluetoothManager m = getSystemService(BluetoothManager.class);
        BluetoothAdapter a = m == null ? null : m.getAdapter();
        if (a == null) { ended(BleLink.Problem.NO_BLE, 0); return; }
        if (!a.isEnabled()) {
            asking = true;
            try { enable.launch(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); }
            catch (RuntimeException ex) { asking = false; ended(BleLink.Problem.OFF, 0); }
            return;
        }
        if (Build.VERSION.SDK_INT >= 28 && Build.VERSION.SDK_INT < 31) {
            LocationManager lm = getSystemService(LocationManager.class);
            if (lm != null && !lm.isLocationEnabled()) { ended(BleLink.Problem.LOCATION, 0); return; }
        }
        inside = true;
        BleLink ble = new BleLink(this, this, true, language);
        link = ble;
        ble.begin();
    }

    @Override public void invite(String code) {
        String qrContent = guestInvite ? GuestLink.invitation(code) : code;
        if (inviteQrImage != null) {
            renderInviteQr(qrContent, 90);
            return;
        }
        openInviteScreen(guestInvite ? InviteMode.BLE_GUEST : InviteMode.BLE_APP);
        renderInviteQr(qrContent, 90);
    }

    private void scanning() {
        LinearLayout l = page(true);
        top(l, s(R.string.nt_scan_title));
        flex(l, new Space(this));
        FrameLayout card = new FrameLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                int side = Math.min(MeasureSpec.getSize(width), dp(340));
                int exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY);
                super.onMeasure(exact, exact);
            }
        };
        card.setBackground(shape(0xff131b30, 24, 0));
        card.setClipToOutline(true);
        PreviewView preview = new PreviewView(this);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        card.addView(preview, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        card.addView(art(Artwork.GUIDE, c(R.color.nt_brand)), new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        add(l, card, MATCH_PARENT, WRAP_CONTENT, 16);
        scanHint = line(l, s(R.string.nt_scan_hint), 15, c(R.color.nt_ink), true, 16);
        flex(l, new Space(this));
        add(l, smallAction(s(R.string.nt_home_invite), Artwork.QR, c(R.color.nt_surface), c(R.color.nt_brand), c(R.color.nt_line), () -> {
            stopCamera();
            if (link != null) { link.close(); link = null; }
            openInviteScreen(AppPrefs.relayEnabled(this) ? InviteMode.ONLINE : InviteMode.BLE_APP);
        }), MATCH_PARENT, WRAP_CONTENT, 16);
        camera = new QrCamera(this, this::decoded);
        try { camera.start(preview, () -> ended(BleLink.Problem.CAMERA, 0)); }
        catch (RuntimeException ex) { ended(BleLink.Problem.CAMERA, 0); }
    }

    private void decoded(String raw) {
        if (camera == null) return;
        // 1. Check #R1 online relay invite first
        RelayInvite relayInvite = RelayInvite.parse(raw);
        if (relayInvite != null) {
            stopCamera();
            if (link != null) { link.close(); link = null; }
            LinearLayout l = page(true);
            top(l, s(R.string.nt_invite_tab_online));
            flex(l, new Space(this));
            add(l, new ProgressBar(this), dp(38), dp(38), 20);
            heading = line(l, s(R.string.nt_scan_joining_online), 19, c(R.color.nt_ink), true, 18);
            flex(l, new Space(this));
            String webBase = raw.contains("#") ? raw.substring(0, raw.indexOf('#')) : AppPrefs.serverWebBase(this);
            RelayLink relay = new RelayLink(webBase, this, false, language);
            link = relay;
            relay.beginGuest(relayInvite);
            return;
        }
        // 2. Check legacy BLE NT2/NT3 invite
        Wire.Invitation invitation = GuestLink.parse(raw);
        if (invitation == null) {
            long time = SystemClock.elapsedRealtime();
            if (time - lastForeign > 2000 && scanHint != null) {
                lastForeign = time;
                Motion.haptic(scanHint, Motion.REJECT);
                Motion.crossfadeText(scanHint, s(R.string.nt_scan_invalid));
            }
            return;
        }
        if (link instanceof BleLink ble) {
            ble.found(invitation);
        } else {
            ended(BleLink.Problem.OFF, 0);
        }
    }

    @Override public void stage(BleLink.Stage st) {
        if (inviteLoadingText != null && st == BleLink.Stage.START) {
            inviteLoadingText.setText(s(R.string.nt_invite_creating));
            return;
        }
        if (heading == null) {
            LinearLayout l = page(true);
            top(l, s(R.string.nt_chat_connected_ble));
            flex(l, new Space(this));
            add(l, new ProgressBar(this), dp(38), dp(38), 20);
            heading = line(l, "", 20, c(R.color.nt_ink), true, 18);
            detail = line(l, "", 14, c(R.color.nt_soft), false, 10);
            flex(l, new Space(this));
        }
        Motion.crossfadeText(heading, switch (st) {
            case START -> s(R.string.nt_invite_creating);
            case LOOK -> t("正在寻找对方…", "Finding phone…");
            case CLOSING -> t("正在结束聊天…", "Ending chat…");
            default -> t("正在连接…", "Connecting…");
        });
    }

    // ====================== CHAT SCREEN (BLE + ONLINE RELAY) ======================

    private void fitConversation(int height) {
        if (input == null || chatTitle == null) return;
        float scale = Math.max(1f, getResources().getConfiguration().fontScale);
        int room = (int) (height / Math.min(1.45f, scale));
        chatTitle.setVisibility(room < dp(200) ? View.GONE : View.VISIBLE);
        if (languageBar != null) languageBar.setVisibility(room < dp(268) ? View.GONE : View.VISIBLE);
        if (packNotice != null) {
            boolean hasBanner = !(packNotice instanceof TextView tv) || !Wire.blank(tv.getText().toString());
            packNotice.setVisibility(hasBanner && room >= dp(158) ? View.VISIBLE : View.GONE);
        }
        int lines = room < dp(280) ? 1 : room < dp(360) ? 2 : 3;
        if (input.getMaxLines() != lines) input.setMaxLines(lines);
    }

    private void emptyVisibility() {
        if (emptyState == null || chatScroll == null || thread == null) return;
        boolean blank = input == null || Wire.blank(input.getText().toString());
        Motion.show(emptyState, blank && thread.getChildCount() == 0 && chatScroll.getHeight() > dp(145));
    }

    private final class ConversationArea {
        final ScrollView scroll = new ScrollView(MainActivity.this);
        final LinearLayout messages = stack(false), blank = stack(false);

        ConversationArea(LinearLayout parent, String hint) {
            FrameLayout area = new FrameLayout(MainActivity.this);
            scroll.setVerticalScrollBarEnabled(false);
            messages.setPadding(0, dp(6), 0, dp(10));
            scroll.addView(messages, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            area.addView(scroll, MATCH_PARENT, MATCH_PARENT);
            add(blank, art(Artwork.CHAT, c(R.color.nt_brand)), dp(96), dp(70), 0);
            line(blank, hint, 14, c(R.color.nt_soft), false, 10);
            area.addView(blank, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER));
            flex(parent, area);
        }

        void bind() {
            chatScroll = scroll;
            thread = messages;
            emptyState = blank;
            scroll.addOnLayoutChangeListener((v, a, b, cc, d, e, f, g, old) -> {
                if (v != chatScroll) return;
                if (d != old && old - f > 0 && messages.getHeight() - scroll.getScrollY() <= old - f + dp(48)) bottom();
                emptyVisibility();
            });
        }
    }

    private void showConnection(String peer, long ms, boolean asHost, boolean same) {
        if (link == null || !chatting) return;
        voice.cancel();
        String modeStr = link.isOnlineRelay() ? s(R.string.nt_chat_connected_online) : s(R.string.nt_chat_connected_ble);
        String transInfo = link.isOnlineRelay() && onlineTransInSession
                ? s(R.string.nt_chat_source_online)
                : switch (link.node()) {
                    case LOCAL -> link.prefersOpus() ? s(R.string.nt_chat_source_opus) : s(R.string.nt_chat_source_standard);
                    case PEER -> s(R.string.nt_chat_source_host);
                    case NONE -> same ? t("相同语言", "Same language") : t("仅显示原文", "Originals only");
                };
        String info = modeStr + "\n" + Wire.display(language) + " ⇄ " + Wire.display(peer)
                + "\n\n" + transInfo
                + "\n" + t("握手耗时 ", "Handshake ") + ms + " ms"
                + (lastRoundTrip >= 0 ? "\n" + t("最近回执 ", "Last receipt ") + lastRoundTrip + " ms" : "")
                + "\n\n" + (link.isOnlineRelay() ? s(R.string.nt_invite_online_consent) : t("蓝牙端侧加密传输，结束后清空。", "Encrypted Bluetooth chat. Cleared on exit."));
        dialog = new AlertDialog.Builder(this).setTitle(s(R.string.nt_chat_details)).setMessage(info)
                .setPositiveButton(s(R.string.nt_settings_ok), null)
                .setNeutralButton(t("翻译说明", "About"), (d, w) -> aboutTranslation()).show();
    }

    @Override public void ready(String peer, long ms, boolean asHost) {
        chatting = true;
        peerLanguage = peer;
        lastRoundTrip = -1;
        boolean same = Wire.model(language).equals(Wire.model(peer));
        boolean isRelay = link != null && link.isOnlineRelay();

        LinearLayout l = page(false);
        LinearLayout h = stack(true);
        LinearLayout pair = stack(false);
        pair.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        pair.setPadding(dp(4), dp(4), dp(4), dp(4));
        pair.setMinimumHeight(dp(52));
        TextView both = label(Wire.display(language) + " ⇄ " + Wire.display(peer), 16, c(R.color.nt_ink), true);
        both.setMaxLines(2);
        both.setEllipsize(android.text.TextUtils.TruncateAt.END);
        both.setTextDirection(View.TEXT_DIRECTION_LTR);
        add(pair, both, MATCH_PARENT, WRAP_CONTENT, 0);
        LinearLayout state = stack(true);
        View dot = new View(this);
        dot.setBackground(shape(c(R.color.nt_led_online), 8, 0));
        add(state, dot, dp(7), dp(7), 0);
        space(state, 6);
        add(state, label(isRelay ? s(R.string.nt_chat_connected_online) : s(R.string.nt_chat_connected_ble), 12, c(R.color.nt_brand), false), WRAP_CONTENT, WRAP_CONTENT, 0);
        add(pair, state, WRAP_CONTENT, WRAP_CONTENT, 3);
        clickableNav(pair, Surfaces.Kind.GHOST, Color.TRANSPARENT, 14, 0, Motion.TAP, () -> showConnection(peer, ms, asHost, same));
        flex(h, pair);

        if (isRelay) {
            chatOnlineToggleBtn = label(onlineTransInSession ? "🌐" : "📱", 14, c(R.color.nt_brand), true);
            chatOnlineToggleBtn.setContentDescription(s(onlineTransInSession ? R.string.nt_local_online_mode : R.string.nt_local_offline_mode));
            chatOnlineToggleBtn.setGravity(Gravity.CENTER);
            chatOnlineToggleBtn.setPadding(dp(6), dp(6), dp(6), dp(6));
            chatOnlineToggleBtn.setMinWidth(dp(44));
            chatOnlineToggleBtn.setMinHeight(dp(44));
            clickable(chatOnlineToggleBtn, c(R.color.nt_rail), 18, c(R.color.nt_line), () -> {
                if (relayDisconnected || link == null) return;
                onlineTransInSession = !onlineTransInSession;
                if (!onlineTransInSession) onlineTranslator.cancelAll();
                for (ChatLine row : incoming.values()) {
                    if (!onlineTransInSession && row.onlineRequest != null) {
                        row.onlineRequest = null;
                        if (!row.finished) fallbackIncoming(row);
                    }
                    row.updateRetry();
                }
                chatOnlineToggleBtn.setContentDescription(s(onlineTransInSession ? R.string.nt_local_online_mode : R.string.nt_local_offline_mode));
                Motion.crossfadeText(chatOnlineToggleBtn, onlineTransInSession ? "🌐" : "📱");
                Toast.makeText(this, onlineTransInSession ? s(R.string.nt_chat_source_online) : s(R.string.nt_local_offline_mode), Toast.LENGTH_SHORT).show();
            });
            add(h, chatOnlineToggleBtn, WRAP_CONTENT, WRAP_CONTENT, 0);
            space(h, 4);
        }

        add(h, voice.options(), dp(44), dp(44), 0);
        space(h, 4);
        TextView leave = label(s(R.string.nt_chat_end), 14, c(R.color.nt_brand), true);
        leave.setGravity(Gravity.CENTER);
        clickableNav(leave, Surfaces.Kind.SECONDARY, c(R.color.nt_surface), 20, c(R.color.nt_line), Motion.TAP, this::back);
        leave.setPadding(dp(12), dp(8), dp(12), dp(8));
        leave.setMinHeight(dp(44));
        leave.setMinWidth(dp(52));
        add(h, leave, WRAP_CONTENT, WRAP_CONTENT, 0);

        LinearLayout topBar = stack(false);
        add(topBar, h, MATCH_PARENT, WRAP_CONTENT, 1);
        add(topBar, new View(this), MATCH_PARENT, dp(1), 6).setBackgroundColor(c(R.color.nt_line));
        chatTitle = add(l, topBar, MATCH_PARENT, WRAP_CONTENT, 0);

        chatBanner = line(l, "", 12, c(R.color.nt_banner_ink), true, 6);
        chatBanner.setPadding(dp(12), dp(8), dp(12), dp(8));
        chatBanner.setBackgroundResource(R.drawable.bg_banner);
        chatBanner.setVisibility(View.GONE);
        packNotice = chatBanner;

        if (!same && !isRelay && link.node() == Conversation.Node.NONE) {
            chatBanner.setText(t("缺少语言包，当前仅显示原文", "Missing packs · Originals only"));
            chatBanner.setVisibility(View.VISIBLE);
            chatBanner.setOnClickListener(v -> endForSettings(peer));
        }

        new ConversationArea(l, s(R.string.nt_chat_empty_hint)).bind();
        LinearLayout compose = stack(true);
        composeWasBlank = true;
        input = messageInput(s(R.string.nt_chat_input_hint));
        input.setOnEditorActionListener((v, act, e) -> { if (act == EditorInfo.IME_ACTION_SEND) { submit(); return true; } return false; });
        VoicePanel.Controls controls = voice.new Controls(input);
        View wrapped = controls.frame;
        speakButton = controls.key(false, true, () -> language, () -> {
            if (!relayDisconnected && link != null && link.canSend()) return true;
            Toast.makeText(this, relayDisconnected ? s(R.string.nt_chat_draft_kept) : s(R.string.nt_chat_wait_delivery), Toast.LENGTH_SHORT).show();
            return false;
        }, text -> sendMessage(text, false));
        voice.bind(controls, this::updateControls);
        FrameLayout sendButton = new FrameLayout(this);
        sendButton.setContentDescription(s(R.string.nt_chat_send));
        sendButton.addView(art(Artwork.SEND, c(R.color.nt_primary_on)), new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER));
        clickable(sendButton, c(R.color.nt_primary), 25, 0, this::submit);
        send = sendButton;
        // Animate the holder, leaving the button's own pressed/disabled state intact.
        FrameLayout sendHolder = new FrameLayout(this);
        sendHolder.setClipChildren(false);
        sendHolder.addView(send, new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER));
        sendSlot = sendHolder;
        sendSlot.setVisibility(View.GONE);
        flex(compose, wrapped);
        space(compose, 8);
        // Measure the labelled voice key even when hidden. Both states occupy
        // one slot, including the frames when both are visible during the swap.
        FrameLayout slot = new FrameLayout(this);
        slot.setMeasureAllChildren(true);
        slot.setClipChildren(false);
        slot.addView(speakButton, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER));
        slot.addView(sendSlot, new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER));
        add(compose, slot, WRAP_CONTENT, WRAP_CONTENT, 0);
        add(l, compose, MATCH_PARENT, WRAP_CONTENT, 8);
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { updateControls(); }
            public void afterTextChanged(android.text.Editable text) {}
        });
        updateControls();
    }

    private void endForSettings(String peer) {
        if (link == null || !chatting) return;
        dialog = new AlertDialog.Builder(this).setTitle(s(R.string.nt_chat_end_title))
                .setPositiveButton(s(R.string.nt_chat_end), (d, w) -> {
                    if (link != null && chatting) { afterChatLanguage = peer; chatting = false; link.leave(); }
                }).setNegativeButton(s(R.string.nt_settings_cancel), null).show();
    }

    private EditText messageInput(String hint) {
        EditText ed = new EditText(this);
        ed.setHint(hint);
        ed.setHintTextColor(c(R.color.nt_light));
        ed.setBackgroundResource(R.drawable.bg_input);
        ed.setTextColor(c(R.color.nt_ink));
        ed.setTextSize(16);
        ed.setPadding(dp(15), dp(11), dp(12), dp(11));
        ed.setMinHeight(dp(50));
        ed.setMaxLines(3);
        ed.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        ed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        ed.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        return ed;
    }

    // ====================== TRAVEL PHRASES SHEET ======================

    private final class PhraseSheet {
        final TravelPhrases book;
        final String[] pair;
        final LinearLayout body = stack(false), picker = stack(true), list = stack(false);
        final TextView[] buttons = new TextView[2];
        final ScrollView scroll = new ScrollView(MainActivity.this);
        String query = "";

        PhraseSheet(TravelPhrases book, String a, String b) {
            this.book = book;
            pair = book.initial(a, b);
        }

        void open() {
            body.setBackground(shape(c(R.color.nt_page), 24, 0));
            body.setPadding(dp(14), dp(8), dp(14), dp(14));
            LinearLayout hdr = stack(true);
            add(hdr, art(Artwork.BOOK, c(R.color.nt_brand)), dp(21), dp(21), 0);
            space(hdr, 8);
            flex(hdr, label(s(R.string.nt_phrases_title), 18, c(R.color.nt_ink), true));
            add(hdr, iconButton(Artwork.CLOSE, s(R.string.nt_settings_close), () -> { if (dialog != null) dialog.dismiss(); }), dp(44), dp(44), 0);
            add(body, hdr, MATCH_PARENT, WRAP_CONTENT, 0);
            add(body, picker, MATCH_PARENT, WRAP_CONTENT, 6);
            for (int i = 0; i < 2; i++) {
                int side = i;
                TextView v = buttons[i] = chip("", () -> pick(false, side, this));
                flex(picker, v);
                if (i == 0) {
                    View swapBtn = iconButton(Artwork.SWAP, s(R.string.nt_local_swap), () -> set(0, pair[1]));
                    swapBtn.setOnClickListener(x -> {
                        Motion.haptic(x, Motion.TAP);
                        if (Motion.enabled(MainActivity.this)) {
                            x.animate().rotationBy(180f).setDuration(Motion.duration(MainActivity.this, Motion.BASE))
                                    .setInterpolator(Motion.decelerate()).start();
                        }
                        set(0, pair[1]);
                    });
                    add(picker, swapBtn, dp(44), dp(44), 0);
                }
            }
            EditText search = new EditText(MainActivity.this);
            search.setHint(s(R.string.nt_phrases_search));
            search.setHintTextColor(c(R.color.nt_light));
            search.setTextColor(c(R.color.nt_ink));
            search.setBackgroundResource(R.drawable.bg_input);
            search.setPadding(dp(12), dp(9), dp(12), dp(9));
            search.setSingleLine(true);
            search.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                public void afterTextChanged(android.text.Editable e) {}
                public void onTextChanged(CharSequence s, int start, int before, int count) { query = s.toString().toLowerCase(Locale.ROOT).trim(); showList(); }
            });
            add(body, search, MATCH_PARENT, WRAP_CONTENT, 8);

            scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(list, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            int size = Math.min(dp(440), Math.max(dp(160), root.getHeight() - dp(240)));
            add(body, scroll, MATCH_PARENT, size, 8);
            showList();
            dialog = new AlertDialog.Builder(MainActivity.this).setView(body).create();
            dialog.show();
        }

        TextView chip(String text, Runnable act) {
            TextView v = label(text, 14, c(R.color.nt_active), true);
            v.setGravity(Gravity.CENTER);
            v.setMinimumHeight(dp(44));
            v.setPadding(dp(6), dp(6), dp(6), dp(6));
            clickable(v, c(R.color.nt_surface), 14, c(R.color.nt_line), act);
            return v;
        }

        void set(int side, String tag) {
            if (pair[1 - side].equals(tag)) pair[1 - side] = pair[side];
            pair[side] = tag;
            showList();
        }

        void showList() {
            Motion.beginLayout(list);
            list.removeAllViews();
            for (int i = 0; i < 2; i++) Motion.crossfadeText(buttons[i], book.name(pair[i]) + " ▾");
            for (int index = 0; index < TravelPhrases.COUNT; index++) {
                String src = book.line(pair[0], index);
                String tgt = book.line(pair[1], index);
                if (!query.isEmpty() && !src.toLowerCase(Locale.ROOT).contains(query) && !tgt.toLowerCase(Locale.ROOT).contains(query)) continue;
                LinearLayout row = stack(false);
                row.setPadding(dp(14), dp(12), dp(14), dp(12));
                clickableNav(row, Surfaces.Kind.SECONDARY, c(R.color.nt_surface), 16, c(R.color.nt_line), Motion.TAP, () -> {
                    if (dialog != null) dialog.dismiss();
                    showLargeDisplay(tgt, src, book.name(pair[1]));
                });
                TextView a = line(row, src, 15, c(R.color.nt_ink), true, 0);
                a.setGravity(Gravity.START);
                a.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
                TextView b = line(row, tgt, 15, c(R.color.nt_brand), false, 5);
                b.setGravity(Gravity.START);
                b.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
                add(list, row, MATCH_PARENT, WRAP_CONTENT, 8);
            }
        }
    }

    private void showPhrases(String a, String b) {
        if (input != null && input.hasFocus()) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
        try { new PhraseSheet(readBook(), a, b).open(); }
        catch (java.io.IOException e) { Toast.makeText(this, "Phrases unavailable", Toast.LENGTH_SHORT).show(); }
    }

    // ====================== SHARED PHONE (FACE-TO-FACE) ======================

    // Spend idle time on a *new* blank page. A used page is never returned to the cache.
    private final Runnable prepareShared = () -> {
        long token = page;
        Looper.myQueue().addIdleHandler(() -> {
            if (token != page || cachedHome == null || currentScreen != cachedHome || preparedShared != null
                    || !root.hasWindowFocus() || isFinishing() || isDestroyed()) return false;
            int width = Math.min(dp(540), root.getWidth() - root.getPaddingLeft() - root.getPaddingRight());
            int height = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
            if (width <= 0 || height <= 0) return false;
            preparedShared = new SharedConversation();
            View screen = preparedShared.host;
            screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            screen.layout(0, 0, width, height);
            return false;
        });
    };

    private void sharedPage() {
        inside = true;
        SharedConversation next = preparedShared;
        if (next == null || !language.equals(next.tags[0]) || !partnerLanguage().equals(next.tags[1])) {
            next = new SharedConversation();
        }
        mountScreen(next.host, true);
        shared = next;
        next.bind();
    }

    private final class SharedConversation {
        final ScreenHost host = new ScreenHost();
        final LinearLayout screen = stack(false);
        final View titleRow, languagesRow, noticeRow;
        final ConversationArea area;
        final VoicePanel.Controls controls;
        final String[] tags = {language, partnerLanguage()};
        final TextView[] choices = new TextView[2], buttons = new TextView[2];
        TextView status, modePill;
        View clearAction;
        int count;
        boolean wasBlank = true;
        boolean useOnline = AppPrefs.onlineTranslationEnabled(MainActivity.this) && serverReachable && serverTransAvailable;

        SharedConversation() {
            LinearLayout l = screen;
            host.addView(screen, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            l.setPadding(dp(14), dp(6), dp(14), dp(10));
            LinearLayout title = stack(true);
            add(title, iconNavButton(Artwork.BACK, s(R.string.nt_settings_back), MainActivity.this::back), dp(44), dp(46), 0);
            TextView name = label(s(R.string.nt_local_title), 18, c(R.color.nt_ink), true);
            name.setMinHeight(dp(46));
            name.setGravity(Gravity.CENTER_VERTICAL);
            flex(title, name);

            modePill = label(useOnline ? s(R.string.nt_local_online_mode) : s(R.string.nt_local_offline_mode), 11, c(R.color.nt_brand), true);
            modePill.setPadding(dp(10), dp(6), dp(10), dp(6));
            modePill.setMinHeight(dp(44));
            modePill.setGravity(Gravity.CENTER);
            clickable(modePill, c(R.color.nt_rail), 14, c(R.color.nt_line), () -> {
                useOnline = !useOnline;
                if (!useOnline) {
                    onlineTranslator.cancelAll();
                    for (int i = 0; i < thread.getChildCount(); i++) {
                        ChatLine row = (ChatLine) thread.getChildAt(i).getTag();
                        if (row.onlineRequest == null) continue;
                        row.onlineRequest = null;
                        translateLocally(row);
                    }
                }
                refresh();
            });
            // Include the initially hidden clear action and both possible mode labels.
            // A new message or mode switch must not force the title off the screen.
            float modeWidth = Math.max(modePill.getPaint().measureText(s(R.string.nt_local_online_mode)),
                    modePill.getPaint().measureText(s(R.string.nt_local_offline_mode)));
            float textWidth = modeWidth + name.getPaint().measureText(name.getText().toString());
            int screenWidth = dp(Math.min(540, getResources().getConfiguration().smallestScreenWidthDp));
            boolean split = textWidth + dp(28 + 44 + 8 + 20 + 4 + 44 * 3) > screenWidth;
            LinearLayout tools = title;
            if (split) {
                LinearLayout header = stack(false);
                add(header, title, MATCH_PARENT, WRAP_CONTENT, 0);
                tools = add(header, stack(true), MATCH_PARENT, WRAP_CONTENT, 0);
                FrameLayout modeSlot = new FrameLayout(MainActivity.this);
                modeSlot.addView(modePill, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.START));
                flex(tools, modeSlot);
                titleRow = add(l, header, MATCH_PARENT, WRAP_CONTENT, 0);
            } else {
                add(title, modePill, WRAP_CONTENT, WRAP_CONTENT, 0);
                titleRow = add(l, title, MATCH_PARENT, WRAP_CONTENT, 0);
            }
            space(tools, 4);
            add(tools, iconNavButton(Artwork.BOOK, s(R.string.nt_phrases_title), () -> { voice.cancel(); showPhrases(tags[0], tags[1]); }), dp(44), dp(46), 0);
            add(tools, voice.options(), dp(44), dp(46), 0);
            clearAction = iconNavButton(Artwork.TRASH, s(R.string.nt_local_clear), () -> {
                voice.cancel();
                if (count == 0 && input.length() == 0) return;
                dialog = new AlertDialog.Builder(MainActivity.this)
                        .setTitle(s(R.string.nt_local_clear_title))
                        .setPositiveButton(s(R.string.nt_local_clear), (d, w) -> reset())
                        .setNegativeButton(s(R.string.nt_settings_cancel), null).show();
            });
            add(tools, clearAction, dp(44), dp(46), 0);
            clearAction.setVisibility(View.GONE);

            LinearLayout languages = stack(true);
            languages.setBackground(shape(c(R.color.nt_surface), 19, c(R.color.nt_line)));
            languages.setElevation(dp(1.2f));
            languages.setPadding(dp(6), dp(4), dp(6), dp(4));
            for (int i = 0; i < 2; i++) {
                int side = i;
                TextView choice = choices[i] = label("", 15, c(R.color.nt_ink), true);
                choice.setGravity(Gravity.CENTER);
                choice.setMinimumHeight(dp(48));
                choice.setPadding(dp(8), dp(6), dp(8), dp(6));
                clickableNav(choice, Surfaces.Kind.GHOST, Color.TRANSPARENT, 14, 0, Motion.TAP, () -> { voice.cancel(); pick(false, side); });
                flex(languages, choice);
                if (i == 0) {
                    FrameLayout swap = new FrameLayout(MainActivity.this);
                    swap.addView(art(Artwork.SWAP, c(R.color.nt_swap_ink)),
                            new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
                    swap.setContentDescription(s(R.string.nt_local_swap));
                    clickable(swap, Surfaces.Kind.ICON, Color.TRANSPARENT, 22, 0, Motion.TAP, () -> {
                        voice.cancel();
                        if (Motion.enabled(MainActivity.this)) {
                            swap.animate().rotationBy(180f).setDuration(Motion.duration(MainActivity.this, Motion.BASE))
                                    .setInterpolator(Motion.decelerate()).start();
                        }
                        choose(0, tags[1]);
                    });
                    swap.setBackgroundResource(R.drawable.bg_swap_circle);
                    add(languages, swap, dp(44), dp(44), 0);
                }
            }
            languagesRow = add(l, languages, MATCH_PARENT, WRAP_CONTENT, 8);

            LinearLayout notice = stack(false);
            noticeRow = add(l, notice, MATCH_PARENT, WRAP_CONTENT, 0);
            status = line(notice, "", 13, c(R.color.nt_rust), true, 6);
            status.setMinimumHeight(dp(40));
            status.setPadding(dp(8), dp(6), dp(8), dp(6));
            clickable(status, c(R.color.nt_banner_bg), 13, 0, this::offerPacks);

            area = new ConversationArea(l, s(R.string.nt_local_hold_hint));
            EditText editor = messageInput(s(R.string.nt_local_input_hint));
            editor.setImeOptions(EditorInfo.IME_ACTION_NONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            controls = voice.new Controls(editor);
            add(l, controls.frame, MATCH_PARENT, WRAP_CONTENT, 6);

            FrameLayout actionSlot = new FrameLayout(MainActivity.this);
            actionSlot.setMeasureAllChildren(true);
            actionSlot.setClipChildren(false);
            actionSlot.setClipToPadding(false);
            LinearLayout microphones = stack(true), actions = stack(true);
            for (int i = 0; i < 2; i++) {
                int side = i;
                flex(microphones, controls.key(true, i == 0, () -> tags[side], () -> {
                    if (!canTranslateCurrent()) { offerPacks(); return false; }
                    return shared == this;
                }, text -> submitLocal(side, text, false)));
                if (i == 0) space(microphones, 10);
            }
            actionSlot.addView(microphones, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            for (int i = 0; i < 2; i++) {
                int side = i;
                TextView button = buttons[i] = label("", 16, i == 0 ? c(R.color.nt_primary_on) : c(R.color.nt_honey), true);
                button.setGravity(Gravity.CENTER);
                button.setMinHeight(dp(60));
                button.setPadding(dp(10), dp(10), dp(10), dp(10));
                if (i == 0) {
                    clickable(button, Surfaces.Kind.PRIMARY, c(R.color.nt_primary), 21, 0, Motion.CONFIRM,
                            () -> submitLocal(side, input.getText().toString().trim(), true));
                } else {
                    clickable(button, Surfaces.Kind.ACCENT, c(R.color.nt_butter), 21, c(R.color.nt_butter_line), Motion.CONFIRM,
                            () -> submitLocal(side, input.getText().toString().trim(), true));
                }
                flex(actions, button);
                if (i == 0) space(actions, 12);
            }
            actionSlot.addView(actions, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            actions.setVisibility(View.GONE);
            add(l, actionSlot, MATCH_PARENT, WRAP_CONTENT, 8);
            editor.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
                public void onTextChanged(CharSequence value, int start, int before, int after) {
                    if (shared != SharedConversation.this) return;
                    boolean blank = Wire.blank(value.toString());
                    if (blank != wasBlank) {
                        wasBlank = blank;
                        Motion.swap(blank ? actions : microphones, blank ? microphones : actions);
                    }
                    Motion.show(clearAction, count > 0 || !blank);
                    emptyVisibility();
                }
                public void afterTextChanged(android.text.Editable value) {}
            });
            refresh();
        }

        void bind() {
            chatTitle = titleRow;
            languageBar = languagesRow;
            packNotice = noticeRow;
            input = controls.editor;
            area.bind();
            voice.bind(controls, null);
            boolean available = AppPrefs.onlineTranslationEnabled(MainActivity.this) && serverReachable && serverTransAvailable;
            useOnline = available;
            refresh();
        }

        private void reset() {
            voice.cancel();
            onlineTranslator.cancelAll();
            timeouts.removeCallbacksAndMessages(null);
            opusEngine.release();
            packs.releaseTranslator();
            Motion.beginLayout(thread);
            thread.removeAllViews();
            count = 0;
            input.setText("");
            Motion.show(clearAction, false);
            emptyVisibility();
        }

        private boolean localAvailable() { return canUseOpus(tags[0], tags[1]) || packs.canTranslate(tags[0], tags[1]); }
        private boolean onlineAvailable() { return useOnline && AppPrefs.relayEnabled(MainActivity.this) && OnlineTranslator.supportsPair(tags[0], tags[1]); }
        private boolean canTranslateCurrent() { return onlineAvailable() || localAvailable(); }

        void choose(int side, String tag) {
            if (Wire.model(tags[1 - side]).equals(Wire.model(tag))) tags[1 - side] = tags[side];
            tags[side] = tag;
            voice.refresh();
            refresh();
        }

        private String direction(String tag) {
            if (zh) return Locale.forLanguageTag(tag).getDisplayLanguage(Locale.SIMPLIFIED_CHINESE);
            if (tag.startsWith("zh-")) return "Chinese";
            return Locale.forLanguageTag(tag).getDisplayLanguage(Locale.ENGLISH);
        }

        void refresh() {
            if (status == null) return;
            Motion.crossfadeText(modePill, useOnline ? s(R.string.nt_local_online_mode) : s(R.string.nt_local_offline_mode));
            for (int side = 0; side < 2; side++) {
                Motion.crossfadeText(choices[side], Wire.display(tags[side]) + " ▾");
                String to = direction(tags[1 - side]);
                Motion.crossfadeText(buttons[side], t("译成 " + to, "To " + to));
            }
            if (canTranslateCurrent()) { Motion.show(status, false); return; }
            status.setText(s(R.string.nt_home_pack_missing));
            Motion.show(status, true);
        }

        private void offerPacks() {
            if (shared != this || localAvailable()) return;
            List<String> needed = new ArrayList<>();
            for (String tag : tags) if (!packs.ready(tag)) needed.add(tag);
            if (needed.isEmpty()) return;
            dialog = new AlertDialog.Builder(MainActivity.this)
                    .setTitle(t("下载离线语言包？", "Get offline packs?"))
                    .setMessage(t("离线包约 ", "About ") + (30 * needed.size()) + " MB")
                    .setPositiveButton(t("下载", "Download"), (d, w) -> packs.enqueue(needed, !packs.onWifi(), true))
                    .setNegativeButton(s(R.string.nt_settings_cancel), null).show();
        }

        private boolean submitLocal(int side, String text, boolean typed) {
            if (shared != this || voice.active()) return false;
            if (!canTranslateCurrent()) { offerPacks(); return false; }
            if (Wire.blank(text)) { input.requestFocus(); return false; }
            if (!fitsMessage(text)) return false;
            String from = tags[side], to = tags[1 - side];
            if (typed) input.setText("");
            Motion.show(emptyState, false);
            Motion.show(clearAction, true);
            ChatLine row = new ChatLine(++count, text, side == 0, from, to);
            add(thread, row.group, MATCH_PARENT, WRAP_CONTENT, 9);
            Motion.bubbleIn(row.group, side == 0);
            if (thread.getChildCount() > Conversation.HISTORY) thread.removeViewAt(0);
            bottom();

            if (onlineAvailable()) {
                String reqId = "sp-" + page + "-" + row.id + "-" + (++transSeq);
                row.onlineRequest = reqId;
                long token = page;
                onlineTranslator.translate(AppPrefs.apiBase(MainActivity.this), null, true, reqId, from, to, text,
                        new OnlineTranslator.TranslationCallback() {
                            @Override public void onSuccess(String rId, String translatedText, String engine, long elapsedMs) {
                                if (token == page && shared == SharedConversation.this && row.group.getParent() == thread
                                        && reqId.equals(row.onlineRequest)) {
                                    row.onlineRequest = null;
                                    row.render(translatedText, "online");
                                }
                            }
                            @Override public void onFailure(String rId, String code, boolean retryable) {
                                if (token != page || shared != SharedConversation.this || row.group.getParent() != thread
                                        || !reqId.equals(row.onlineRequest)) return;
                                row.onlineRequest = null;
                                translateLocally(row);
                            }
                        });
            } else {
                translateLocally(row);
            }
            return true;
        }

        private void translateLocally(ChatLine row) {
            boolean opusReady = canUseOpus(row.fromLang, row.toLang);
            if (!opusReady && !packs.canTranslate(row.fromLang, row.toLang)) {
                row.render(null, "none");
                return;
            }
            translateOnDevice(row.fromLang, row.toLang, row.original, opusReady,
                    () -> shared == this && row.group.getParent() == thread,
                    (val, isOpus) -> row.render(val, val == null ? "none" : (isOpus ? "opus" : "standard")));
        }
    }

    // ====================== TRANSLATION & MESSAGING PIPELINE ======================

    private boolean fitsMessage(String msg) {
        if (Wire.bytes(msg).length <= Wire.MAX_TEXT) return true;
        Toast.makeText(this, s(R.string.nt_chat_bytes_limit), Toast.LENGTH_LONG).show();
        return false;
    }

    private interface LocalResult { void finish(String text, boolean opus); }

    private void translateOnDevice(String from, String to, String text, boolean highQuality,
                                   java.util.function.BooleanSupplier active, LocalResult callback) {
        long current = page;
        class Task implements OfflinePacks.Result, Runnable {
            private boolean done;
            boolean valid() { return !done && page == current && !isDestroyed() && active.getAsBoolean(); }
            @Override public void run() { complete(null); }
            @Override public void complete(String value) { finish(value, false); }
            void finish(String value, boolean usedOpus) {
                if (done) return;
                timeouts.removeCallbacks(this);
                if (!valid()) return;
                done = true;
                if (Wire.blank(value) || Wire.bytes(value).length > Wire.MAX_TRANSLATION) value = null;
                callback.finish(value, usedOpus && value != null);
            }
        }
        Task task = new Task();
        timeouts.postDelayed(task, 25000);
        if (highQuality) opusEngine.translate(from, to, text, value -> {
            if (!task.valid()) return;
            if (value != null) task.finish(value, true);
            else packs.translate(from, to, text, task);
        });
        else packs.translate(from, to, text, task);
    }

    private void submit() { if (input != null) sendMessage(input.getText().toString().trim(), true); }

    private boolean sendMessage(String msg, boolean clearInput) {
        if (relayDisconnected || voice.active() || link == null || !link.canSend() || Wire.blank(msg)) return false;
        if (!fitsMessage(msg)) return false;
        long at = SystemClock.elapsedRealtime();
        int id = link.post(msg);
        if (id < 0 || thread == null) return false;
        if (clearInput) input.setText("");
        times.put(id, at);
        append(msg, id, true);
        updateControls();
        return true;
    }

    private void updateControls() {
        if (send == null || speakButton == null || input == null) return;
        boolean blank = Wire.blank(input.getText().toString());
        boolean enabled = !relayDisconnected && !blank && !voice.active() && link != null && link.canSend();
        if (blank != composeWasBlank) {
            composeWasBlank = blank;
            speakButton.setEnabled(blank);
            Motion.swap(blank ? sendSlot : speakButton, blank ? speakButton : sendSlot);
        }
        Surfaces.setEnabled(send, enabled);
        emptyVisibility();
    }

    private void bottom() {
        if (chatScroll != null) {
            chatScroll.post(() -> {
                if (chatScroll == null || thread == null) return;
                if (Motion.enabled(this)) chatScroll.smoothScrollTo(0, thread.getHeight());
                else chatScroll.scrollTo(0, thread.getHeight());
            });
        }
    }

    private final class ChatLine {
        final int id;
        final boolean mine, samePhone, englishChinese;
        final String original, fromLang, toLang;
        final LinearLayout group = stack(false), body = stack(false);
        final TextView primary, second, note, sourceLabel;
        final LinearLayout actionRow = stack(true);
        boolean finished;
        String onlineRequest;
        String currentSource = "none";

        ChatLine(int id, String text, boolean mine) {
            this(id, text, mine, null, null);
        }

        ChatLine(int id, String text, boolean mine, String from, String to) {
            this.id = id;
            this.mine = mine;
            this.original = text;
            this.samePhone = from != null;
            this.fromLang = samePhone ? from : (mine ? language : peerLanguage);
            this.toLang = samePhone ? to : (mine ? peerLanguage : language);
            this.englishChinese = Conversation.opusPair(fromLang, toLang);

            group.setGravity(mine ? Gravity.END : Gravity.START);
            body.setGravity(Gravity.START);
            int bg = samePhone ? (mine ? c(R.color.nt_surface) : c(R.color.nt_rail))
                    : (mine ? c(R.color.nt_bubble_out) : c(R.color.nt_bubble_in));
            int border = (mine && !samePhone) ? 0 : c(R.color.nt_line);
            GradientDrawable bubble;
            if (mine && !samePhone) {
                bubble = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{Surfaces.lighten(bg, 0.08f), bg});
                body.setElevation(dp(1.5f));
                if (Build.VERSION.SDK_INT >= 28) {
                    int sh = c(R.color.nt_shadow_primary);
                    body.setOutlineSpotShadowColor(sh);
                    body.setOutlineAmbientShadowColor(sh);
                }
            } else {
                bubble = shape(bg, 18, border);
                body.setElevation(dp(0.8f));
            }
            float r = dp(18), tip = dp(5);
            bubble.setCornerRadii(new float[]{r, r, r, r, mine ? tip : r, mine ? tip : r, mine ? r : tip, mine ? r : tip});
            body.setBackground(bubble);
            body.setPadding(dp(14), dp(11), dp(14), dp(11));

            int mainColor = (mine && !samePhone) ? Color.WHITE : c(R.color.nt_ink);
            int subColor = (mine && !samePhone) ? 0xddffffff : c(R.color.nt_soft);
            primary = label(text, 17, mainColor, false);
            second = label("", 14, subColor, false);
            int w = Math.min(dp(355), (int) (getResources().getDisplayMetrics().widthPixels * .76));
            for (TextView view : new TextView[]{primary, second}) {
                view.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
                view.setMaxWidth(w);
            }
            add(body, primary, WRAP_CONTENT, WRAP_CONTENT, 0);
            add(body, second, WRAP_CONTENT, WRAP_CONTENT, 6);
            second.setVisibility(View.GONE);

            boolean waits = samePhone
                    || (link != null && link.isOnlineRelay() && !mine && onlineTransInSession
                        && OnlineTranslator.supportsPair(fromLang, toLang))
                    || (link != null && (link.node() == Conversation.Node.LOCAL || (!mine && link.node() == Conversation.Node.PEER)));
            note = label(s(R.string.nt_chat_translating), 12, subColor, false);
            add(body, note, WRAP_CONTENT, WRAP_CONTENT, 6);
            if (!waits) note.setVisibility(View.GONE);
            else Motion.pulse(note);

            sourceLabel = label("", 11, (mine && !samePhone) ? 0xddffffff : c(R.color.nt_brand), true);
            actionRow.setVisibility(View.GONE);
            add(actionRow, sourceLabel, WRAP_CONTENT, WRAP_CONTENT, 0);
            add(body, actionRow, WRAP_CONTENT, WRAP_CONTENT, 6);

            add(group, body, WRAP_CONTENT, WRAP_CONTENT, 0);
            if (!samePhone && mine) {
                receipts.put(id, add(group, label(s(R.string.nt_chat_sending), 12, c(R.color.nt_soft), false), WRAP_CONTENT, WRAP_CONTENT, 4));
            }
            group.setTag(this);
        }

        void updateRetry() {
            if (!finished || !"none".equals(currentSource) || samePhone || mine) return;
            boolean retry = link != null && link.isOnlineRelay() && !relayDisconnected && onlineTransInSession
                    && OnlineTranslator.supportsPair(fromLang, toLang);
            note.setText(s(R.string.nt_chat_trans_unavailable) + (retry ? " · " + s(R.string.nt_chat_trans_retry) : ""));
            note.setTextColor(c(retry ? R.color.nt_brand : R.color.nt_soft));
            note.setOnClickListener(retry ? v -> translateIncomingOnline(this) : null);
            note.setClickable(retry);
        }

        void render(String result, String source) {
            if (finished && "online".equals(currentSource)) return;
            finished = true;
            currentSource = source;
            Motion.stopPulse(note);
            Motion.beginLayout(body);
            if (result == null) {
                note.setText(s(R.string.nt_chat_trans_unavailable));
                note.setVisibility(View.VISIBLE);
                updateRetry();
            } else {
                note.setVisibility(View.GONE);
                boolean showResultFirst = samePhone || !mine;
                primary.setText(showResultFirst ? result : original);
                primary.setTypeface(Typeface.create("sans-serif", showResultFirst ? Typeface.BOLD : Typeface.NORMAL));
                second.setText(showResultFirst ? original : result);
                second.setVisibility(View.VISIBLE);

                String srcText = switch (source) {
                    case "online" -> s(R.string.nt_chat_source_online);
                    case "opus" -> s(R.string.nt_chat_source_opus);
                    case "standard" -> s(R.string.nt_chat_source_standard);
                    case "host" -> s(R.string.nt_chat_source_host);
                    default -> "";
                };
                if (!srcText.isEmpty() || showResultFirst) {
                    sourceLabel.setText(srcText);
                    actionRow.removeAllViews();
                    if (!srcText.isEmpty()) {
                        add(actionRow, sourceLabel, WRAP_CONTENT, WRAP_CONTENT, 0);
                        space(actionRow, 10);
                    }
                    if (showResultFirst) {
                        TextView bigBtn = label(s(R.string.nt_local_enlarge), 12, c(R.color.nt_read_btn_ink), true);
                        bigBtn.setGravity(Gravity.CENTER);
                        bigBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
                        bigBtn.setMinHeight(dp(40));
                        clickableNav(bigBtn, Surfaces.Kind.SECONDARY, c(R.color.nt_read_btn_bg), 13, c(R.color.nt_read_btn_line), Motion.TAP,
                                () -> showLargeDisplay(result, original, Wire.display(toLang)));
                        add(actionRow, bigBtn, WRAP_CONTENT, WRAP_CONTENT, 0);
                    }
                    actionRow.setVisibility(View.VISIBLE);
                }

                String missing = MessageChecks.missingDetails(original, result);
                if (!missing.isEmpty()) {
                    TextView hint = label(t("请与原文核对 ", "Check original ") + missing, 12, (mine && !samePhone) ? 0xffffebbd : c(R.color.nt_rust), true);
                    hint.setMaxWidth(primary.getMaxWidth());
                    add(body, hint, WRAP_CONTENT, WRAP_CONTENT, 5);
                }
                if (englishChinese) {
                    String warn = switch (MessageChecks.warning(original, result)) {
                        case AMBIGUOUS -> t("可能是在请人重复或借过。", "Ambiguous. Check original.");
                        case AMOUNT -> t("金额或数量可能有误，请核对原文。", "Check amounts against original.");
                        case CURRENCY -> t("币种可能有误，请核对原文。", "Check currency against original.");
                        case TONE -> t("语气可能较强，请核对原意。", "Tone may be strong. Check original.");
                        case NONE -> null;
                    };
                    if (warn != null) {
                        TextView wv = label(warn, 12, (mine && !samePhone) ? 0xffffebbd : c(R.color.nt_rust), false);
                        wv.setMaxWidth(primary.getMaxWidth());
                        add(body, wv, WRAP_CONTENT, WRAP_CONTENT, 5);
                    }
                }
            }
            if (chatScroll != null && !chatScroll.canScrollVertically(1)) bottom();
        }
    }

    private void append(String message, int id, boolean mine) {
        if (thread == null || link == null) return;
        boolean follow = mine || thread.getHeight() - chatScroll.getScrollY() - chatScroll.getHeight() < dp(60);
        Motion.show(emptyState, false);
        ChatLine row = new ChatLine(id, message, mine);
        (mine ? outgoing : incoming).put(id, row);
        add(thread, row.group, MATCH_PARENT, WRAP_CONTENT, 10);
        Motion.bubbleIn(row.group, mine);
        if (thread.getChildCount() > Conversation.HISTORY) {
            ChatLine old = (ChatLine) thread.getChildAt(0).getTag();
            (old.mine ? outgoing : incoming).remove(old.id);
            thread.removeViewAt(0);
        }
        if (follow) bottom();

        boolean isRelay = link.isOnlineRelay();
        if (isRelay && !mine && onlineTransInSession && OnlineTranslator.supportsPair(peerLanguage, language)) {
            translateIncomingOnline(row);
        } else if (link.node() == Conversation.Node.LOCAL) {
            translateLocalForChat(row, false);
        } else if (!mine && link.node() == Conversation.Node.PEER) {
            long current = page;
            timeouts.postDelayed(() -> {
                if (current == page && !row.finished && incoming.get(id) == row) row.render(null, "none");
            }, 60000);
        }
    }

    private void translateIncomingOnline(ChatLine row) {
        ChatLink session = link;
        if (session == null || !session.isOnlineRelay() || relayDisconnected || !onlineTransInSession
                || row.onlineRequest != null || incoming.get(row.id) != row) return;
        String reqId = "c-" + page + "-" + row.id + "-" + (++transSeq);
        row.onlineRequest = reqId;
        row.finished = false;
        row.note.setOnClickListener(null);
        row.note.setClickable(false);
        long token = page;
        row.note.setText(s(R.string.nt_chat_translating));
        row.note.setVisibility(View.VISIBLE);
        Motion.pulse(row.note);
        onlineTranslator.translate(AppPrefs.apiBase(this), session.serviceToken(), false, reqId, peerLanguage, language, row.original,
                new OnlineTranslator.TranslationCallback() {
                    @Override public void onSuccess(String rId, String translatedText, String engine, long elapsedMs) {
                        if (token != page || link != session || !chatting || !reqId.equals(row.onlineRequest)) return;
                        row.onlineRequest = null;
                        if (chatBanner != null && !relayDisconnected) {
                            TextView banner = chatBanner;
                            Motion.slideUp(banner, () -> banner.setText(""));
                        }
                        row.render(translatedText, "online");
                    }
                    @Override public void onFailure(String rId, String code, boolean retryable) {
                        if (token != page || link != session || !chatting || !reqId.equals(row.onlineRequest)) return;
                        row.onlineRequest = null;
                        if (row.finished) return;
                        if (chatBanner != null && !relayDisconnected) {
                            chatBanner.setText(s(R.string.nt_chat_online_banner_timeout));
                            Motion.slideDown(chatBanner);
                        }
                        fallbackIncoming(row);
                    }
                });
    }

    private void fallbackIncoming(ChatLine row) {
        if (canUseOpus(row.fromLang, row.toLang) || packs.canTranslate(row.fromLang, row.toLang)) {
            translateLocalForChat(row, false);
        } else {
            row.render(null, "none");
        }
    }

    private void translateLocalForChat(ChatLine row, boolean fallback) {
        ChatLink session = link;
        if (session == null) return;
        String from = row.mine ? language : peerLanguage;
        String to = row.mine ? peerLanguage : language;
        row.note.setText(s(R.string.nt_chat_translating));
        row.note.setVisibility(View.VISIBLE);
        Motion.pulse(row.note);
        translateOnDevice(from, to, row.original, session.localOpus(), () -> chatting && link == session, (value, isOpus) -> {
            if (row.mine) {
                if (!session.attach(row.id, value, isOpus)) value = null;
            } else if (value == null && !fallback && session.hasBackup() && session.askBackup(row.id)) {
                return;
            }
            if (session == link && chatting) {
                row.render(value, value == null ? "none" : (isOpus ? "opus" : "standard"));
            }
        });
    }

    @Override public boolean canTranslate(String from, String to) { return packs != null && packs.canTranslate(from, to); }
    @Override public boolean canUseOpus(String from, String to) { return opus != null && opus.ready() && Conversation.opusPair(from, to); }
    @Override public void incoming(int id, String message) { append(message, id, false); }
    @Override public void translation(int id, String result, boolean isOpus) {
        ChatLine row = incoming.get(id);
        if (row == null || link == null) return;
        if (row.onlineRequest != null && result == null) return;
        if (row.finished && "online".equals(row.currentSource)) return;
        if (result == null && link.hasBackup() && link.node() == Conversation.Node.PEER) translateLocalForChat(row, true);
        else row.render(result, result == null ? "none" : (link.isOnlineRelay() ? "host" : (isOpus ? "opus" : "standard")));
    }
    @Override public void backup(int id) {
        ChatLine row = outgoing.get(id);
        if (row != null) translateLocalForChat(row, true);
        else if (link != null) link.attach(id, null);
    }
    @Override public void receipt(int id) {
        TextView state = receipts.remove(id);
        Long time = times.remove(id);
        if (state != null && time != null) {
            lastRoundTrip = SystemClock.elapsedRealtime() - time;
            state.setTextColor(c(R.color.nt_brand));
            Motion.crossfadeText(state, s(R.string.nt_chat_delivered));
        }
        updateControls();
    }

    private void back() {
        cancelPendingNav();
        if (voice.active()) { voice.cancel(); return; }
        if (chatting && (link != null || relayDisconnected)) {
            dialog = new AlertDialog.Builder(this).setTitle(s(R.string.nt_chat_end_title))
                    .setMessage(s(R.string.nt_chat_end_msg))
                    .setPositiveButton(s(R.string.nt_chat_end), (d, w) -> {
                        chatting = false;
                        relayDisconnected = false;
                        if (link != null) link.leave();
                        else home();
                    }).setNegativeButton(s(R.string.nt_settings_cancel), null).show();
        } else if (shared != null && (shared.count > 0 || (input != null && input.length() > 0))) {
            dialog = new AlertDialog.Builder(this).setTitle(s(R.string.nt_local_clear_title))
                    .setPositiveButton(s(R.string.nt_settings_ok), (d, w) -> home())
                    .setNegativeButton(s(R.string.nt_settings_cancel), null).show();
        } else if (settings && (!editingLanguage.equals(language) || !editingTrips.equals(trips))) {
            dialog = new AlertDialog.Builder(this).setTitle(t("放弃语言更改？", "Discard changes?"))
                    .setPositiveButton(t("放弃", "Discard"), (d, w) -> home())
                    .setNegativeButton(s(R.string.nt_settings_cancel), null).show();
        } else if (inside) home();
        else finish();
    }

    @Override public void ended(BleLink.Problem p, int status) {
        if (link != null) link.close();
        link = null;
        inside = true;
        chatting = false;
        relayDisconnected = false;
        if (p == BleLink.Problem.CANCELLED) {
            String wanted = afterChatLanguage;
            afterChatLanguage = null;
            if (wanted == null) { home(); return; }
            editingLanguage = language;
            editingTrips.clear();
            editingTrips.addAll(trips);
            if (!Wire.model(language).equals(Wire.model(wanted))) editingTrips.add(wanted);
            languagePage();
            return;
        }
        LinearLayout l = page(true, false);
        top(l, "NearTalk");
        flex(l, new Space(this));
        boolean left = p == BleLink.Problem.LEFT;
        add(l, art(left ? Artwork.CHECK : Artwork.ALERT, left ? c(R.color.nt_brand) : c(R.color.nt_rust)), dp(46), dp(46), 14);
        line(l, switch (p) {
            case LEFT -> t("对方已结束聊天", "Chat ended by peer");
            case LOST -> t("连接已断开", "Connection lost");
            case PERMISSION -> t("需要系统权限", "Permission needed");
            case EXPIRED -> s(R.string.nt_invite_expired);
            case OFF -> t("蓝牙未开启", "Bluetooth is off");
            case ACK -> t("未收到送达确认", "No delivery receipt");
            default -> t("未能建立连接", "Couldn’t connect");
        }, 22, c(R.color.nt_ink), true, 18);
        line(l, switch (p) {
            case OFF -> t("请打开蓝牙，或使用联网邀请无需蓝牙。", "Turn on Bluetooth, or use Online invite without Bluetooth.");
            case LEFT -> t("本次聊天内容已清空。", "Messages were cleared.");
            default -> t("请重新出码或改用当面翻译。", "Create a fresh code or use Face-to-face mode.");
        }, 14, c(R.color.nt_soft), false, 10);
        flex(l, new Space(this));
        if (p == BleLink.Problem.PERMISSION || p == BleLink.Problem.LOCATION) {
            add(l, action(t("打开设置", "Open settings"), -1, true, () -> {
                Intent i = p == BleLink.Problem.LOCATION ? new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                        : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
                try { startActivity(i); } catch (ActivityNotFoundException ignored) {}
            }), MATCH_PARENT, WRAP_CONTENT, 12);
        } else if (!left) {
            add(l, action(s(R.string.nt_invite_tab_online), Artwork.GUEST, true, () -> openInviteScreen(InviteMode.ONLINE)),
                    MATCH_PARENT, WRAP_CONTENT, 12);
        }
        add(l, action(s(R.string.nt_settings_back), -1, false, this::home), MATCH_PARENT, WRAP_CONTENT, 10);
    }

    @Override protected void onResume() { super.onResume(); voice.resume(); }
    @Override protected void onPause() { cancelPendingNav(); voice.pause(); super.onPause(); }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused && voice != null && voice.active()) voice.cancel();
    }
    @Override protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations() && link != null && !chatting && !asking) home();
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            main.removeCallbacks(prepareShared);
            preparedShared = null;
            if (cachedHome != null && cachedHome != currentScreen && !departingScreens.contains(cachedHome)) {
                Motion.cancel(cachedHome);
                root.removeView(cachedHome);
                cachedHome = null;
            }
            if (opusEngine != null) opusEngine.trim();
            if (voice != null) voice.trim();
        }
    }
    @Override protected void onDestroy() {
        cancelPendingNav();
        departingScreens.clear();
        main.removeCallbacksAndMessages(null);
        timeouts.removeCallbacksAndMessages(null);
        if (onlineTranslator != null) onlineTranslator.cancelAll();
        if (voice != null) voice.close();
        if (opus != null) opus.unwatch(opusListener);
        if (opusEngine != null) opusEngine.close();
        if (packs != null) packs.close();
        if (link != null) link.close();
        stopCamera();
        if (languagePicker != null) languagePicker.dismiss();
        if (dialog != null) dialog.dismiss();
        super.onDestroy();
    }
}
