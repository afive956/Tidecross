package org.oppobridge.diagnostic;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Tidecross (汐渡) companion UI. A native, dependency-free dashboard for the state and
 * configuration reported by the OPPO Health / OPPO Linker hooks. The Tideglass look is drawn
 * locally with platform graphics; it is not a call into OPPO's private SystemUI API.
 */
public final class DiagnosticActivity extends Activity {
    private static final String VERSION_LABEL = "v1.3.0";
    private static final int BUILD_NUMBER = 40;
    private static final Uri BRIDGE = Uri.parse("content://" + BridgeProvider.AUTHORITY);
    private static final String[] TAB_NAMES = {"概览", "手表", "通知", "设置"};
    private static final String[] HOOK_PACKAGES = {
            HookVersionGate.PKG_HEALTH, HookVersionGate.PKG_LINKER, HookVersionGate.PKG_INCALLUI};
    private static final String[] HOOK_LABELS = {"OPPO 健康", "OPPO 互联", "电话"};
    private static final String PROBE_CHANNEL = "tidecross_local_probe";
    private static final int PROBE_ID = 8801;
    private static final int ARCHIVE_TEST_ID = 8804;
    private static final int REQUEST_NOTIFY = 801;
    private static final int REQUEST_NONE = 0;
    private static final int REQUEST_PROBE = 1;
    private static final int REQUEST_LIVE = 2;
    private static final int REQUEST_ICON_PACK = 803;
    private static final String UI_LOG_TAG = "TidecrossUi";
    private static final String UI_PREFS = "tidecross_ui_prefs";
    private static final String PREF_DEVELOPER = "developer_mode";
    private static final String PREF_REDUCE_EFFECTS = "reduce_effects";
    private static final String PREF_ONBOARDING = "onboarding_seen_v101";
    private static final String GITHUB_URL = "https://github.com/afive956/Tidecross";
    private static final String INBOUND_LABEL_PREFIX = "iPhone 通知：";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateClock = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

    private boolean dark;
    private int bg, surface, surfaceAlt, text, sub, accent, accentSoft, green, greenSoft, red, redSoft, orange, orangeSoft, divider;
    private int currentTab = 0;
    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout nav;
    private boolean resumed;
    private boolean updatingSwitch = false;
    private int shownTab = -1;
    private long shownRevision = -1;
    private String shownState = "";
    private boolean shownAuto, shownIn;
    private boolean shownInOnly;
    private int pendingNotifyRequest = REQUEST_NONE;
    private boolean probeSent, probeDenied, liveDenied;
    private String liveError = "";
    private boolean shownProbeActive, shownLiveActive, shownLivePromoted, shownCanPromote, shownPlatformCapable;
    private boolean shownWatchLive, shownRecoveryActive, shownRecoveryPromoted, shownRecoveryDismissed;
    private long shownArchiveRevision = -1;
    private boolean shownArchiveEnabled, shownArchiveAccess;
    private boolean shownNotifyAllowed, shownHookFresh;
    private boolean platformBackdropBlur;
    private TideVisuals.Backdrop backdropView;
    private TideVisuals.GlassDrawable dockGlass;
    private FrameLayout dockOverlay;
    private FrameLayout.LayoutParams dockOverlayParams;
    private boolean dockRefreshPending;
    private boolean developerMode;
    private boolean reduceEffects;
    private final Set<String> expandedSections = new HashSet<>();
    private int versionTapCount;
    private long versionTapStartedAt;
    private boolean updateCheckInFlight;
    private TideUpdateChecker.Result updateResult;
    private boolean updateMirrorFirst = true;
    private boolean updateDownloadInFlight;
    private java.util.concurrent.atomic.AtomicBoolean updateDownloadCancel;
    private long updateDownloadedBytes;
    private long updateDownloadedTotal;
    private int updateDownloadedPercent = -1;
    private String updateDownloadedPath = "";
    private String updateDownloadedSha256 = "";
    private long updateDownloadedVersionCode = 0L;
    private String updateDownloadedVersionName = "";
    private String updateDownloadedSource = "";
    private String updateDownloadError = "";
    private TextView updateProgressText;
    private android.content.BroadcastReceiver updateInstallReceiver;
    private String archiveQuery = "";
    private int archiveWindowDays = TideHistoryPolicy.WINDOW_ALL;
    private String eventQuery = "";
    private int eventWindowDays = TideHistoryPolicy.WINDOW_ALL;

    private LinearLayout heroCard;
    private TextView heroStatus;
    private TextView heroDetail;
    private TextView heroIphoneStatus;
    private TextView heroIphoneDetail;
    private LinearLayout iphoneHeroCard;
    private TextView iphoneHeroStatus;
    private TextView iphoneHeroDetail;
    private String shownGuardSig = "";

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            try {
                Snapshot s = readSnapshot();
                if (s == null) {
                    handler.postDelayed(this, 1500L);
                    return;
                }
                DiagnosticActivity activity = DiagnosticActivity.this;
                NativeLiveNotifications.State liveState = NativeLiveNotifications.inspect(activity);
                NativeLiveNotifications.State recoveryState = NativeLiveNotifications.inspect(activity, WatchLiveNotifier.ID);
                TideContentArchive.pruneExpired(activity);
                long archiveRevision = TideContentArchive.revision(activity);
                boolean archiveEnabled = TideContentArchive.isEnabled(activity);
                boolean archiveAccess = TideContentArchive.hasListenerAccess(activity);
                if (shownTab != currentTab || s.revision != shownRevision || !s.state.equals(shownState)
                        || s.autoReconnect != shownAuto || s.inbound != shownIn || s.inboundOnly != shownInOnly
                        || s.watchLive != shownWatchLive
                        || NativeLiveNotifications.hasActive(activity, PROBE_ID) != shownProbeActive
                        || liveState.active != shownLiveActive || liveState.promoted != shownLivePromoted
                        || recoveryState.active != shownRecoveryActive
                        || recoveryState.promoted != shownRecoveryPromoted
                        || WatchLiveNotifier.isCurrentSessionDismissed(activity) != shownRecoveryDismissed
                        || NativeLiveNotifications.canPostPromoted(activity) != shownCanPromote
                        || NativeLiveNotifications.isPlatformCapable() != shownPlatformCapable
                        || archiveRevision != shownArchiveRevision || archiveEnabled != shownArchiveEnabled
                        || archiveAccess != shownArchiveAccess
                        || (!notificationPermissionMissing()) != shownNotifyAllowed
                        || isGuardFresh(s) != shownHookFresh
                        || !guardSignature(s).equals(shownGuardSig)) {
                    renderCurrent(true);
                } else {
                    applyHero(s);
                    applyIphoneHero(s);
                }
                scheduleDockRefresh();
            } catch (Throwable ignored) {
            }
            handler.postDelayed(this, 1000L);
        }
    };

    private final Runnable dockRefresher = new Runnable() {
        @Override
        public void run() {
            dockRefreshPending = false;
            refreshDockBackdrop();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        TideLang.init(this);
        dark = TideVisuals.resolveDark(this);
        SharedPreferences uiPrefs = getSharedPreferences(UI_PREFS, MODE_PRIVATE);
        developerMode = uiPrefs.getBoolean(PREF_DEVELOPER, false);
        reduceEffects = uiPrefs.getBoolean(PREF_REDUCE_EFFECTS, false);
        updateMirrorFirst = uiPrefs.getBoolean("update_mirror_first", true);
        registerUpdateInstallReceiver();
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            currentTab = savedInstanceState.getInt("tide_tab", 0);
            if (currentTab < 0 || currentTab >= TAB_NAMES.length) currentTab = 0;
        }
        initColors();
        Window window = getWindow();
        platformBackdropBlur = false;
        try {
            WindowManager wm = getSystemService(WindowManager.class);
            platformBackdropBlur = !reduceEffects && wm != null && wm.isCrossWindowBlurEnabled();
        } catch (Throwable ignored) {
        }
        window.setDecorFitsSystemWindows(false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.setStatusBarContrastEnforced(false);
        window.setNavigationBarContrastEnforced(false);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        if (platformBackdropBlur) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.setBlurBehindRadius(dp(44));
            window.setAttributes(lp);
        }
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        backdropView = new TideVisuals.Backdrop(this, dark, platformBackdropBlur, !reduceEffects);
        root.addView(backdropView,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            Insets gestures = insets.getInsets(WindowInsets.Type.systemGestures());
            column.setPadding(0, bars.top, 0, bars.bottom);
            if (dockOverlayParams != null) {
                dockOverlayParams.bottomMargin = Math.max(bars.bottom, gestures.bottom) + dp(1);
                dockOverlay.setLayoutParams(dockOverlayParams);
            }
            scheduleDockRefresh();
            return insets;
        });

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(14), dp(18), dp(112));
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        scroll.setOnScrollChangeListener((view, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            if (scrollY != oldScrollY) scheduleDockRefresh();
        });

        FrameLayout dock = new FrameLayout(this);
        dock.setPadding(dp(14), dp(4), dp(14), dp(2));
        nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(dp(5), dp(5), dp(5), dp(5));
        dockGlass = TideVisuals.liveGlass(this, dark, 32f,
                reduceEffects ? (dark ? 0.9f : 0.72f) : (dark ? 0.55f : 0.34f));
        nav.setBackground(dockGlass);
        dock.addView(nav, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(66)));
        dockOverlay = dock;
        dockOverlayParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        root.addView(dockOverlay, dockOverlayParams);

        setContentView(root);
        applySystemBarStyle();
        root.requestApplyInsets();
        renderCurrent(false);
        showOnboardingIfNeeded();
    }

    /** Keep the gesture navigation pill visible and let its colour follow the app theme. */
    private void applySystemBarStyle() {
        TideVisuals.styleSystemBars(this, dark);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applySystemBarStyle();
    }

    private void showOnboardingIfNeeded() {
        SharedPreferences ui = getSharedPreferences(UI_PREFS, MODE_PRIVATE);
        if (ui.getBoolean(PREF_ONBOARDING, false)) return;
        showTideDialog(tr("欢迎使用汐渡", "Welcome to Tidecross"),
                tr("• 短信、在 OPPO 接听 iPhone 来电和通话录音由 OPPO 自带功能完成，汐渡不重复。\n• 汐渡守护 Apple Watch 连接，补充 iPhone → OPPO 通知，并按需保存本机通知文字。\n• 通知内容历史默认关闭，只保存在本机并自动遮挡敏感数字，随时可关闭或清空。",
                        "• SMS, answering iPhone calls on OPPO and call recording are native OPPO features; Tidecross does not duplicate them.\n• Tidecross guards the Apple Watch link, supplements iPhone → OPPO notifications and can keep local notification text when you opt in.\n• Notification content history is off by default, stays on this device and masks sensitive digits; turn it off or clear it anytime."),
                tr("使用教程", "Guide"), () -> {
                    ui.edit().putBoolean(PREF_ONBOARDING, true).apply();
                    startActivity(new Intent(this, GuideActivity.class).putExtra(GuideActivity.EXTRA_SECTION, "usage"));
                },
                tr("知道了", "Got it"), () -> ui.edit().putBoolean(PREF_ONBOARDING, true).apply());
    }

    private void scheduleDockRefresh() {
        if (reduceEffects || dockRefreshPending || dockGlass == null || isFinishing() || isDestroyed()) return;
        dockRefreshPending = true;
        handler.postDelayed(dockRefresher, 16L);
    }

    /**
     * Re-renders only the strip behind the floating dock, then blurs a tiny downsampled copy.
     * The source is the actual scrolling content and ambient backdrop, not a stock bitmap.
     */
    private void refreshDockBackdrop() {
        if (reduceEffects || dockGlass == null || nav == null || scroll == null || backdropView == null) return;
        int w = nav.getWidth(), h = nav.getHeight();
        if (w <= 0 || h <= 0) return;
        Bitmap preview = null;
        try {
            int sampleW = Math.max(8, w / 5), sampleH = Math.max(4, h / 5);
            preview = Bitmap.createBitmap(sampleW, sampleH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(preview);
            // Rasterise the live view tree straight into the low-resolution sample.
            canvas.scale(sampleW / (float) w, sampleH / (float) h);
            canvas.drawColor(dark ? Color.rgb(6, 15, 29) : Color.rgb(232, 243, 251));
            int[] navAt = new int[2], backdropAt = new int[2], scrollAt = new int[2];
            nav.getLocationInWindow(navAt);
            backdropView.getLocationInWindow(backdropAt);
            scroll.getLocationInWindow(scrollAt);
            canvas.save();
            canvas.translate(backdropAt[0] - navAt[0], backdropAt[1] - navAt[1]);
            backdropView.draw(canvas);
            canvas.restore();
            canvas.save();
            // View.draw(Canvas) does not compensate for the ScrollView's own scroll offset when
            // called outside a parent draw pass, so shift to the currently visible content.
            canvas.translate(scrollAt[0] - navAt[0] - scroll.getScrollX(),
                    scrollAt[1] - navAt[1] - scroll.getScrollY());
            scroll.draw(canvas);
            canvas.restore();

            int[] pixels = new int[sampleW * sampleH];
            preview.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH);
            boxBlur(pixels, sampleW, sampleH, 4, 3);
            preview.setPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH);
            dockGlass.setSnapshot(preview);
            preview = null;
        } catch (Throwable error) {
            android.util.Log.w(UI_LOG_TAG, "dock backdrop refresh failed; keeping previous snapshot", error);
        } finally {
            if (preview != null && !preview.isRecycled()) preview.recycle();
        }
    }

    /** Separable box blur (three passes approximate a soft Gaussian). Pixels are opaque ARGB. */
    private static void boxBlur(int[] pixels, int width, int height, int radius, int passes) {
        int[] temp = new int[pixels.length];
        for (int pass = 0; pass < passes; pass++) {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int a = 0, r = 0, g = 0, b = 0;
                    for (int k = -radius; k <= radius; k++) {
                        int xx = Math.max(0, Math.min(width - 1, x + k));
                        int p = pixels[y * width + xx];
                        a += (p >>> 24) & 0xff;
                        r += (p >>> 16) & 0xff;
                        g += (p >>> 8) & 0xff;
                        b += p & 0xff;
                    }
                    int n = radius * 2 + 1;
                    temp[y * width + x] = ((a / n) << 24) | ((r / n) << 16) | ((g / n) << 8) | (b / n);
                }
            }
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int a = 0, r = 0, g = 0, b = 0;
                    for (int k = -radius; k <= radius; k++) {
                        int yy = Math.max(0, Math.min(height - 1, y + k));
                        int p = temp[yy * width + x];
                        a += (p >>> 24) & 0xff;
                        r += (p >>> 16) & 0xff;
                        g += (p >>> 8) & 0xff;
                        b += p & 0xff;
                    }
                    int n = radius * 2 + 1;
                    pixels[y * width + x] = ((a / n) << 24) | ((r / n) << 16) | ((g / n) << 8) | (b / n);
                }
            }
        }
    }

    private void initColors() {
        if (dark) {
            bg = Color.rgb(7, 16, 30); surface = Color.rgb(19, 34, 51); surfaceAlt = Color.rgb(28, 49, 70);
            text = Color.rgb(242, 248, 255); sub = Color.rgb(170, 191, 216); divider = Color.argb(48, 208, 235, 255);
            accent = Color.rgb(119, 213, 255); accentSoft = Color.argb(80, 66, 139, 255);
            green = Color.rgb(102, 239, 205); greenSoft = Color.argb(74, 27, 168, 143);
            red = Color.rgb(255, 146, 173); redSoft = Color.argb(76, 208, 69, 105);
            orange = Color.rgb(255, 200, 127); orangeSoft = Color.argb(78, 221, 145, 51);
        } else {
            bg = Color.rgb(233, 243, 251); surface = Color.WHITE; surfaceAlt = Color.rgb(230, 242, 251);
            text = Color.rgb(15, 38, 59); sub = Color.rgb(71, 96, 121); divider = Color.argb(47, 34, 76, 107);
            accent = Color.rgb(12, 105, 207); accentSoft = Color.argb(77, 70, 147, 255);
            green = Color.rgb(3, 126, 107); greenSoft = Color.argb(86, 58, 207, 179);
            red = Color.rgb(176, 46, 80); redSoft = Color.argb(85, 247, 112, 144);
            orange = Color.rgb(161, 91, 8); orangeSoft = Color.argb(94, 255, 172, 68);
        }
    }

    private Snapshot readSnapshot() {
        try {
            Bundle b = getContentResolver().call(BRIDGE, "get_snapshot", null, null);
            return b == null ? null : Snapshot.from(b);
        } catch (Throwable error) {
            return null;
        }
    }

    private void renderCurrent(boolean keepScroll) {
        int oldY = keepScroll && scroll != null ? scroll.getScrollY() : 0;
        content.removeAllViews();
        updateProgressText = null;
        heroCard = null;
        heroStatus = null;
        heroDetail = null;
        heroIphoneStatus = null;
        heroIphoneDetail = null;
        iphoneHeroCard = null;
        iphoneHeroStatus = null;
        iphoneHeroDetail = null;
        Snapshot s = readSnapshot();
        if (s == null) s = new Snapshot();
        shownTab = currentTab;
        shownRevision = s.revision;
        shownState = s.state;
        shownAuto = s.autoReconnect;
        shownIn = s.inbound;
        shownInOnly = s.inboundOnly;
        shownWatchLive = s.watchLive;
        NativeLiveNotifications.State liveState = NativeLiveNotifications.inspect(this);
        NativeLiveNotifications.State recoveryState = NativeLiveNotifications.inspect(this, WatchLiveNotifier.ID);
        shownProbeActive = NativeLiveNotifications.hasActive(this, PROBE_ID);
        shownLiveActive = liveState.active;
        shownLivePromoted = liveState.promoted;
        shownRecoveryActive = recoveryState.active;
        shownRecoveryPromoted = recoveryState.promoted;
        shownRecoveryDismissed = WatchLiveNotifier.isCurrentSessionDismissed(this);
        shownCanPromote = NativeLiveNotifications.canPostPromoted(this);
        shownPlatformCapable = NativeLiveNotifications.isPlatformCapable();
        shownArchiveRevision = TideContentArchive.revision(this);
        shownArchiveEnabled = TideContentArchive.isEnabled(this);
        shownArchiveAccess = TideContentArchive.hasListenerAccess(this);
        shownNotifyAllowed = !notificationPermissionMissing();
        shownHookFresh = isGuardFresh(s);
        shownGuardSig = guardSignature(s);

        v2Header();
        switch (currentTab) {
            case 0: v2Overview(s); break;
            case 1: v2Watch(s); break;
            case 2: v2Notifications(s); break;
            default: v2Settings(s); break;
        }
        buildNav();
        TideVisuals.flattenButtons(content);
        requestAppNameLookup(s);
        final int restore = oldY;
        scroll.post(() -> {
            scroll.scrollTo(0, restore);
            scheduleDockRefresh();
        });
    }

    private void addHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TideVisuals.BrandMarkView mark = new TideVisuals.BrandMarkView(this, dark);
        row.addView(mark, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = textView("汐渡", 33, text, true);
        title.setLetterSpacing(0.05f);
        titles.addView(title);
        TextView latin = textView("TIDECROSS", 10, accent, true);
        latin.setLetterSpacing(0.24f);
        titles.addView(latin, margins(1, 2, 0, 0));
        String subline;
        switch (currentTab) {
            case 0: subline = "手表连接与 iPhone 通知助手"; break;
            case 1: subline = "自动重连与连接记录"; break;
            case 2: subline = "iPhone 与 OPPO 通知设置"; break;
            default: subline = "教程、记录与应用信息"; break;
        }
        TextView subtitle = textView(subline, 13, sub, false);
        titles.addView(subtitle, margins(1, 6, 0, 0));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        row.addView(titles, tlp);
        TextView badge = textView(VERSION_LABEL, 11, accent, true);
        badge.setPadding(dp(10), dp(6), dp(10), dp(6));
        badge.setBackground(TideVisuals.glass(this, dark, 16f, accent));
        badge.setClickable(true);
        badge.setOnClickListener(v -> onVersionBadgeTap());
        row.addView(badge);
        content.addView(row);
        content.addView(new Space(this), new LinearLayout.LayoutParams(1, dp(18)));
    }

    private void onVersionBadgeTap() {
        long now = System.currentTimeMillis();
        if (now - versionTapStartedAt > 5000L) {
            versionTapStartedAt = now;
            versionTapCount = 1;
        } else {
            versionTapCount++;
        }
        if (versionTapCount >= 5) {
            versionTapStartedAt = 0L;
            versionTapCount = 0;
            developerMode = !developerMode;
            getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                    .putBoolean(PREF_DEVELOPER, developerMode).apply();
            android.widget.Toast.makeText(this,
                    developerMode ? tr("测试与诊断开关已显示", "Developer options shown")
                            : tr("测试与诊断开关已隐藏", "Developer options hidden"),
                    android.widget.Toast.LENGTH_SHORT).show();
            renderCurrent(true);
        }
    }

    // ------------------------------------------------------------------ overview

    private void buildOverview(Snapshot s) {
        addHero(s);

        addSpace(22);
        addLabel("通知处理");
        content.addView(miniBridge("iPhone → OPPO", s.inbound, s.totalInboundAllowed, s.totalInboundForced, accent));

        addSpace(20);
        addLabel("连接统计");
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.addView(statTile(String.valueOf(s.totalRetries), "自动重连", orange), weighted(1f, 0, 0));
        stats.addView(statTile(String.valueOf(s.totalRecoveries), "恢复成功", green), weighted(1f, 4, 0));
        stats.addView(statTile(String.valueOf(s.totalDisconnects), "检测断开", red), weighted(1f, 4, 0));
        content.addView(stats);

        addSpace(20);
        addLabel("连接状态");
        LinearLayout summary = card();
        addInfoRow(summary, "自动重连", s.autoReconnect ? "已开启" : "已关闭", s.autoReconnect ? green : sub);
        addDivider(summary);
        String stateLine = !s.autoReconnect ? "自动重连已关闭" : ("CONNECTED".equals(s.state) ? "已连接 · 工作正常" :
                ("DISCONNECTED".equals(s.state) ? "已断开，正在自动重连" : "尚未连接"));
        addInfoRow(summary, "当前状态", stateLine, "CONNECTED".equals(s.state) ? green : orange);
        addDivider(summary);
        addInfoRow(summary, "本轮重试次数", s.attempts + " / " + WatchGuard.MAX_ATTEMPTS, s.attempts == 0 ? sub : orange);
        addDivider(summary);
        long nowMs = System.currentTimeMillis();
        boolean freshReport = s.updatedAt > 0L && nowMs - s.updatedAt < 120000L;
        addInfoRow(summary, "最近上报", s.updatedAt > 0L ? ago(Math.max(0L, nowMs - s.updatedAt)) : "尚未上报",
                freshReport ? green : orange);
        if (s.updatedAt > 0L && !freshReport) {
            TextView stale = textView("自动重连仍在 OPPO 健康里运行，但记录和流体云要靠汐渡 App 进程接收上报。超过 2 分钟没有新上报，通常是汐渡被系统清理或强行停止：打开一次汐渡，并在应用信息里允许自启动、后台运行。", 12, orange, false);
            stale.setLineSpacing(0f, 1.22f);
            summary.addView(stale, margins(2, 8, 2, 4));
        }
        content.addView(summary);

        addSpace(20);
        addLabel("最近记录");
        LinearLayout recent = card();
        List<Event> events = events(s, "watch", 5);
        if (events.isEmpty()) emptyState(recent, "暂无动态。触发一次 Apple Watch 连接变化，就会记录在这里。");
        else addEvents(recent, events);
        content.addView(recent);
    }

    private LinearLayout miniBridge(String title, boolean enabled, long allowed, long forced, int tint) {
        LinearLayout c = card();
        c.setPadding(dp(15), dp(15), dp(15), dp(15));
        TextView name = textView(title, 13, tint, true);
        c.addView(name);
        TextView value = textView(enabled ? "全部普通通知" : "按 OPPO 默认规则", 19, text, true);
        c.addView(value, margins(0, 8, 0, 0));
        TextView detail = textView(enabled ? ("已处理 " + allowed + " · 强制放行 " + forced) : "未开启（按默认规则）", 12, sub, false);
        c.addView(detail, margins(0, 5, 0, 0));
        return c;
    }

    private LinearLayout statTile(String value, String label, int tint) {
        LinearLayout c = card();
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(6), dp(15), dp(6), dp(14));
        TextView number = textView(value, 26, tint, true);
        number.setGravity(Gravity.CENTER);
        c.addView(number);
        TextView name = textView(label, 12, sub, false);
        name.setGravity(Gravity.CENTER);
        c.addView(name, margins(0, 3, 0, 0));
        return c;
    }

    // ------------------------------------------------------------------ Apple Watch

    private void buildWatch(Snapshot s) {
        addHero(s);

        addSpace(20);
        addLabel("自动重连");
        LinearLayout guard = card();
        guard.addView(switchRow("断线后自动重连", "手表断开后，让 OPPO 健康自动重新连接。", s.autoReconnect,
                (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_auto_reconnect", checked);
                    renderCurrent(true);
                }));
        addDivider(guard);
        TextView desc = textView("断开后先等 5 秒，让 OPPO 先自己恢复；如果没有恢复，汐渡会再请 OPPO 健康重连。不要手动强行停止 OPPO 健康。", 13, sub, false);
        desc.setLineSpacing(0f, 1.22f);
        desc.setPadding(dp(2), dp(13), dp(2), dp(2));
        guard.addView(desc);
        content.addView(guard);

        addSpace(20);
        addLabel("重连等待时间");
        LinearLayout policy = card();
        boolean policyExpanded = isExpanded("watch_policy");
        addCollapseToggle(policy, "watch_policy",
                policyExpanded ? "收起重连等待时间" : "查看重连等待时间",
                "收起重连等待时间", 6);
        if (policyExpanded) {
            addDivider(policy);
            addInfoRow(policy, "第一次等待", "5 秒", text);
            addDivider(policy);
            addInfoRow(policy, "失败后等待", "15 / 30 / 60 / 120 / 300 秒", text);
            addDivider(policy);
            addInfoRow(policy, "最多尝试次数", String.valueOf(WatchGuard.MAX_ATTEMPTS) + " 次", text);
            addDivider(policy);
            addInfoRow(policy, "单次重连等待上限", "约 45 秒", text);
        }
        content.addView(policy);

        addSpace(20);
        addLabel("连接统计");
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.addView(statTile(String.valueOf(s.totalRetries), "自动重连", orange), weighted(1f, 0, 0));
        stats.addView(statTile(String.valueOf(s.totalRecoveries), "恢复成功", green), weighted(1f, 4, 0));
        stats.addView(statTile(String.valueOf(s.totalDisconnects), "检测断开", red), weighted(1f, 4, 0));
        content.addView(stats);
        TextView statsNote = textView("「自动重连」是汐渡请求 OPPO 健康重试的次数；「恢复成功」是断开后重新连上的次数（含 OPPO 自己恢复），一次恢复可能经历多次重试。下方只显示最近 24 条连接记录，累计数字不受列表长度影响。", 12, sub, false);
        statsNote.setLineSpacing(0f, 1.2f);
        content.addView(statsNote, margins(2, 8, 2, 0));

        addSpace(20);
        addLabel("连接记录");
        LinearLayout list = card();
        List<Event> events = events(s, "watch", 24);
        if (events.isEmpty()) {
            emptyState(list, "还没有连接记录。手表断开或重连后会出现在这里。");
        } else {
            boolean expanded = isExpanded("watch_events");
            addCollapseToggle(list, "watch_events",
                    expanded ? "收起连接记录" : "展开连接记录（" + events.size() + " 条）",
                    "收起连接记录", 6);
            if (expanded) {
                addDivider(list);
                addEvents(list, events);
            }
        }
        content.addView(list);
    }

    // ------------------------------------------------------------------ notifications

    private void buildNotifications(Snapshot s) {
        LinearLayout official = card();
        official.addView(textView("OPPO → iPhone 通知由官方完整控制", 16, text, true), margins(0, 9, 0, 0));
        TextView officialBody = textView("OPPO → iPhone 的主开关与逐应用名单由 OPPO 互联原生提供，汐渡不再修改、覆盖或重复实现。\n\niPhone → OPPO 官方只提供“常用应用 + 其他应用”开关，无法完整逐应用控制，因此汐渡在下方保留可选的逐应用补充放行与记录；官方主开关和名单仍然优先。", 13, sub, false);
        officialBody.setLineSpacing(0f, 1.22f);
        official.addView(officialBody, margins(0, 8, 0, 0));
        Button linkerSettings = new Button(this);
        linkerSettings.setText("打开 OPPO 互联应用信息");
        linkerSettings.setTextSize(14);
        linkerSettings.setTextColor(accent);
        linkerSettings.setAllCaps(false);
        linkerSettings.setBackground(rounded(accentSoft, 16));
        linkerSettings.setOnClickListener(v -> openAppInfo("com.oplus.linker"));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        slp.topMargin = dp(12);
        official.addView(linkerSettings, slp);
        content.addView(official);

        addSpace(20);
        addLabel("接收 iPhone 通知");
        content.addView(notificationCard(
                s.inbound,
                "iphone",
                "打开后，被 OPPO 拦截的 iPhone 通知可由 OPPO 自己显示；图标和名称仍由 OPPO 提供。只补充 iPhone → OPPO，不改动 OPPO → iPhone。",
                s.totalInboundAllowed, s.totalInboundForced,
                (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_notification_unlock", checked);
                    renderCurrent(true);
                }));
        addSpace(12);
        content.addView(policyCard(s));

        addSpace(20);
        addLabel("处理记录");
        LinearLayout history = card();
        List<Event> allEvents = events(s, "in", TideHistoryPolicy.MAX_ENTRIES);
        List<Event> events = filterEvents(allEvents, eventQuery, eventWindowDays);
        boolean notifExpanded = isExpanded("notif_history");
        if (allEvents.isEmpty()) {
            emptyState(history, "还没有记录。收到或处理一条通知后会出现在这里；只记录应用和结果，不保存通知文字。");
        } else {
            addCollapseToggle(history, "notif_history",
                    notifExpanded ? "收起处理记录" : ("展开处理记录（" + events.size() + " 条"
                            + (events.size() == allEvents.size() ? "" : " · 共 " + allEvents.size()) + "）"),
                    "收起处理记录", 6);
            if (notifExpanded) {
                addDivider(history);
                addHistoryFilterBar(history, false);
                if (events.isEmpty()) {
                    emptyState(history, "没有符合筛选条件的处理记录。");
                } else {
                    int show = Math.min(events.size(), 50);
                    addEvents(history, events.subList(0, show));
                    if (events.size() > show) {
                        TextView more = textView("仅显示前 " + show + " 条匹配记录；可缩小关键词或时间范围。", 11, sub, false);
                        more.setLineSpacing(0f, 1.2f);
                        history.addView(more, margins(2, 9, 2, 0));
                    }
                }
            }
        }
        content.addView(history);

        TextView privacy = textView("处理记录仅记录时间、应用与处理结果，不含通知内容；最多保留 300 条，30 天后自动清除。", 12, sub, false);
        privacy.setLineSpacing(0f, 1.2f);
        content.addView(privacy, margins(4, 14, 4, 0));

        addSpace(20);
        addLabel("通知内容历史（可选）");
        content.addView(contentArchiveCard());

        addSpace(20);
        addLabel("通知图标包（可选）");
        content.addView(iconPackCard(s));

        if (developerMode) {
            addSpace(20);
            addLabel("原生实时通知 · LIVE UPDATES（测试）");
            content.addView(liveNotificationCard());
        }
        addSpace(20);
        addLabel("Apple Watch 连接实况（可选）");
        content.addView(recoveryLiveCard(s));
        if (developerMode) {
            addSpace(20);
            addLabel("普通通知对照（测试）");
            content.addView(ordinaryNotificationCard());
        }
    }

    private LinearLayout iconPackCard(Snapshot s) {
        LinearLayout c = card();
        final boolean enabled = TideIconPack.isEnabled(this);
        final int count = TideIconPack.count(this);
        c.addView(switchRow("使用自定义图标",
                "用导入的图标替换显示在 OPPO 上的 iPhone 应用大图标；未匹配的继续使用原生图标。",
                enabled, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    TideIconPack.setEnabled(this, checked);
                    renderCurrent(true);
                }));
        addDivider(c);
        List<String> ids = TideIconPack.listIds(this);
        TextView status = textView(ids.isEmpty() ? "当前未导入图标包。" : "已导入 " + ids.size() + " 个图标。", 12, sub, false);
        status.setLineSpacing(0f, 1.2f);
        c.addView(status, margins(2, 10, 2, 0));
        boolean helpExpanded = isExpanded("icon_help");
        addCollapseToggle(c, "icon_help",
                helpExpanded ? "收起说明与应用标识" : "查看说明与应用标识",
                "收起说明与应用标识", 6);
        if (helpExpanded) {
            TextView hint = textView("图标包格式：ZIP 里放图片，文件名用 iPhone 应用的 Bundle ID（例如 com.tencent.xin.png），支持 PNG/JPG/WebP。图标只保存在本机。导入期间会在状态栏/流体云显示可取消的实况提示（需系统允许实时活动）。",
                    12, sub, false);
            hint.setLineSpacing(0f, 1.2f);
            c.addView(hint, margins(2, 10, 2, 0));
            if (!ids.isEmpty()) {
                StringBuilder imported = new StringBuilder("已导入的标识：");
                for (int i = 0; i < ids.size() && i < 16; i++) {
                    if (i > 0) imported.append("、");
                    imported.append(ids.get(i));
                }
                if (ids.size() > 16) imported.append(" 等");
                TextView importedView = textView(imported.toString(), 11, sub, false);
                importedView.setLineSpacing(0f, 1.2f);
                c.addView(importedView, margins(2, 8, 2, 0));
            }
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button importButton = new Button(this);
        importButton.setText("导入图标包（ZIP）");
        importButton.setTextSize(14);
        importButton.setTextColor(accent);
        importButton.setAllCaps(false);
        importButton.setBackground(rounded(accentSoft, 15));
        importButton.setOnClickListener(v -> pickIconPack());
        Button clearButton = new Button(this);
        clearButton.setText("清除图标包");
        clearButton.setTextSize(14);
        clearButton.setTextColor(count > 0 ? red : sub);
        clearButton.setAllCaps(false);
        clearButton.setBackground(rounded(count > 0 ? redSoft : surfaceAlt, 15));
        clearButton.setEnabled(count > 0);
        clearButton.setAlpha(count > 0 ? 1f : 0.5f);
        clearButton.setOnClickListener(v -> confirmClearIconPack());
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        ilp.topMargin = dp(11);
        ilp.rightMargin = dp(4);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        clp.topMargin = dp(11);
        clp.leftMargin = dp(4);
        actions.addView(importButton, ilp);
        actions.addView(clearButton, clp);
        c.addView(actions);
        return c;
    }

    private void pickIconPack() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQUEST_ICON_PACK);
        } catch (Throwable error) {
            android.widget.Toast.makeText(this, tr("无法打开文件选择器", "Cannot open file picker"), android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmClearIconPack() {
        showTideDialog(tr("清除图标包？", "Clear icon pack?"),
                tr("清除后，iPhone 通知图标会恢复为 OPPO 原生图标；不影响其他设置或通知内容历史。",
                        "iPhone notification icons return to OPPO's native icons. Other settings and notification content history stay unchanged."),
                tr("取消", "Cancel"), null, tr("清除", "Clear"), () -> {
                    TideIconPack.clear(this);
                    android.widget.Toast.makeText(this, tr("已清除图标包", "Icon pack cleared"), android.widget.Toast.LENGTH_SHORT).show();
                    renderCurrent(true);
                });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_ICON_PACK || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        final Context app = getApplicationContext();
        new Thread(() -> {
            boolean liveUpdate = IconImportLiveNotifier.start(app);
            String message;
            try {
                java.io.InputStream in = getContentResolver().openInputStream(uri);
                if (in == null) {
                    message = tr("无法读取所选文件", "Cannot read the selected file");
                } else {
                    try {
                        message = TideIconPack.importZipReport(app, in);
                    } finally {
                        try {
                            in.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } catch (Throwable error) {
                android.util.Log.w(UI_LOG_TAG, "icon import failed", error);
                message = tr("导入失败：无法读取 ZIP 文件", "Import failed: cannot read ZIP");
            } finally {
                if (liveUpdate) IconImportLiveNotifier.finish(app);
            }
            final String result = message;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                android.widget.Toast.makeText(this, result, android.widget.Toast.LENGTH_LONG).show();
                renderCurrent(true);
            });
        }).start();
    }

    private LinearLayout contentArchiveCard() {
        LinearLayout c = card();
        boolean enabled = TideContentArchive.isEnabled(this);
        boolean access = TideContentArchive.hasListenerAccess(this);
        org.json.JSONArray entries = TideContentArchive.entries(this);
        c.addView(switchRow("保存通知文字（仅本机）",
                "默认关闭。先授予通知使用权再打开；最多保存 300 条 / 30 天，手机号、证件/银行卡号和验证码数字会先遮挡；仅本机、不上传、不导出。",
                enabled, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    if (checked && !TideContentArchive.hasListenerAccess(this)) {
                        android.widget.Toast.makeText(this, "请先授予通知使用权，再回来开启",
                                android.widget.Toast.LENGTH_LONG).show();
                        TideContentArchive.openListenerAccessSettings(this);
                        renderCurrent(true);
                        return;
                    }
                    if (checked) {
                        new AlertDialog.Builder(this)
                                .setTitle("开启通知内容历史？")
                .setMessage("开启后会在本机保存 OPPO 互联原生显示的 iPhone 通知文字。手机号、证件/银行卡号和验证码数字会先遮挡；最多 300 条、30 天自动清除，只保存在本机，不上传、不导出，可随时关闭或清空。")
                                .setNegativeButton("取消", (dialog, which) -> renderCurrent(true))
                                .setPositiveButton("开启", (dialog, which) -> {
                                    TideContentArchive.setEnabled(this, true);
                                    renderCurrent(true);
                                })
                                .setOnCancelListener(dialog -> renderCurrent(true))
                                .show();
                        return;
                    }
                    TideContentArchive.setEnabled(this, false);
                    try {
                        NotificationManager nm = getSystemService(NotificationManager.class);
                        if (nm != null) nm.cancel(ARCHIVE_TEST_ID);
                    } catch (Throwable ignored) {
                    }
                    renderCurrent(true);
                }));
        addDivider(c);
        TextView status = textView("通知使用权：" + (access ? "已授权" : "未授权")
                        + " · 已保存 " + entries.length() + " / " + TideContentArchive.MAX_ENTRIES + " 条",
                12, sub, false);
        status.setLineSpacing(0f, 1.2f);
        c.addView(status, margins(2, 10, 2, 0));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button accessButton = new Button(this);
        accessButton.setText("打开通知使用权设置");
        accessButton.setTextSize(13);
        accessButton.setTextColor(text);
        accessButton.setAllCaps(false);
        accessButton.setBackground(rounded(surfaceAlt, 15));
        accessButton.setOnClickListener(v -> TideContentArchive.openListenerAccessSettings(this));
        Button testButton = new Button(this);
        testButton.setText("发送本地测试");
        testButton.setTextSize(13);
        testButton.setTextColor(text);
        testButton.setAllCaps(false);
        testButton.setBackground(rounded(surfaceAlt, 15));
        testButton.setEnabled(enabled && access);
        testButton.setAlpha(enabled && access ? 1f : 0.45f);
        testButton.setOnClickListener(v -> postArchiveTestNotification());
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, dp(46), 1f);
        left.topMargin = dp(11);
        left.rightMargin = developerMode ? dp(4) : 0;
        actions.addView(accessButton, left);
        if (developerMode) {
            LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, dp(46), 1f);
            right.topMargin = dp(11);
            right.leftMargin = dp(4);
            actions.addView(testButton, right);
        }
        c.addView(actions, margins(2, 0, 2, 0));

        if (entries.length() == 0) {
            TextView empty = textView("还没有保存的通知文字。开关关闭时不会保存任何内容。", 12, sub, false);
            empty.setLineSpacing(0f, 1.2f);
            c.addView(empty, margins(2, 12, 2, 4));
        } else {
            addDivider(c);
            boolean archiveExpanded = isExpanded("archive_entries");
            addCollapseToggle(c, "archive_entries",
                    archiveExpanded ? "收起已保存的通知文字" : "查看已保存的通知文字（" + entries.length() + " 条）",
                    "收起已保存的通知文字", 6);
            if (archiveExpanded) {
                addDivider(c);
                addHistoryFilterBar(c, true);
                long now = System.currentTimeMillis();
                List<JSONObject> matched = new ArrayList<>();
                for (int i = entries.length() - 1; i >= 0; i--) {
                    JSONObject item = entries.optJSONObject(i);
                    if (item == null) continue;
                    if (!TideHistoryPolicy.inWindow(item.optLong("time", 0L), now, archiveWindowDays)) continue;
                    if (!TideHistoryPolicy.matchesQuery(item.optString("title", ""), item.optString("text", ""),
                            item.optString("source", ""), archiveQuery)) continue;
                    matched.add(item);
                }
                if (matched.isEmpty()) {
                    TextView none = textView("没有符合筛选条件的通知记录。", 12, sub, false);
                    none.setLineSpacing(0f, 1.2f);
                    c.addView(none, margins(2, 10, 2, 0));
                } else {
                    int show = Math.min(matched.size(), 50);
                    for (int i = 0; i < show; i++) {
                        JSONObject item = matched.get(i);
                        TextView title = textView(item.optString("title", "(无标题)"), 14, text, true);
                        title.setMaxLines(2);
                        title.setEllipsize(TextUtils.TruncateAt.END);
                        c.addView(title, margins(2, 11, 2, 0));
                        String bodyText = item.optString("text", "");
                        if (!TextUtils.isEmpty(bodyText)) {
                            TextView body = textView(bodyText, 12, sub, false);
                            body.setMaxLines(3);
                            body.setEllipsize(TextUtils.TruncateAt.END);
                            body.setLineSpacing(0f, 1.18f);
                            c.addView(body, margins(2, 4, 2, 0));
                        }
                        String source = item.optString("source", "");
                        String meta = dateClock.format(new Date(item.optLong("time", 0L)))
                                + (item.optBoolean("masked", false) ? " · 已遮挡" : "")
                                + ("test".equals(source) ? " · 本地测试"
                                : ("iphone".equals(source) ? " · 收到的" : ""));
                        c.addView(textView(meta, 11, sub, false), margins(2, 4, 2, 0));
                    }
                    if (matched.size() > show) {
                        c.addView(textView("仅显示前 " + show + " 条匹配记录；可缩小关键词或时间范围，或清空全部。", 11, sub, false), margins(2, 9, 2, 0));
                    } else if (entries.length() != matched.size()) {
                        c.addView(textView("当前匹配 " + matched.size() + " / 共 " + entries.length() + " 条。", 11, sub, false), margins(2, 9, 2, 0));
                    }
                }
            }
            Button clear = new Button(this);
            clear.setText("清空通知内容历史");
            clear.setTextSize(14);
            clear.setTextColor(red);
            clear.setAllCaps(false);
            clear.setBackground(rounded(redSoft, 16));
            clear.setOnClickListener(v -> confirmClearArchive());
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
            clp.topMargin = dp(10);
            c.addView(clear, clp);
        }
        return c;
    }

    private void postArchiveTestNotification() {
        if (!TideContentArchive.isEnabled(this) || !TideContentArchive.hasListenerAccess(this)) {
            android.widget.Toast.makeText(this, "请先开启内容历史并授予通知使用权",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;
            String channelId = "tidecross_content_test";
            NotificationChannel channel = new NotificationChannel(channelId, "通知内容归档测试",
                    NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(channel);
            Intent open = new Intent(this, DiagnosticActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent contentIntent = PendingIntent.getActivity(this, 0, open,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            int statIcon = getResources().getIdentifier("ic_stat_tidecross", "drawable", getPackageName());
            if (statIcon == 0) statIcon = android.R.drawable.ic_dialog_info;
            Notification.Builder builder = new Notification.Builder(this, channelId)
                    .setSmallIcon(statIcon)
                    .setContentTitle("来自 iPhone · 测试应用")
                    .setContentText("您的验证码是 654321，本消息仅用于本地内容归档测试。")
                    .setAutoCancel(true)
                    .setTimeoutAfter(10000L)
                    .setContentIntent(contentIntent);
            Notification notification = builder.build();
            notification.extras.putBoolean(TideContentArchive.TEST_EXTRA, true);
            nm.notify(ARCHIVE_TEST_ID, notification);
        } catch (Throwable ignored) {
            android.widget.Toast.makeText(this, "无法发送本地测试通知", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmClearArchive() {
        showTideDialog(tr("清空通知内容历史？", "Clear notification content history?"),
                tr("只清除这里保存的通知文字，不改变处理记录、开关或系统通知。清空后无法恢复。",
                        "Clears only the saved notification text here. Processing records, switches and system notifications stay unchanged. This cannot be undone."),
                tr("取消", "Cancel"), null, tr("清空", "Clear"), () -> {
                    TideContentArchive.clear(this);
                    archiveQuery = "";
                    archiveWindowDays = TideHistoryPolicy.WINDOW_ALL;
                    try {
                        NotificationManager nm = getSystemService(NotificationManager.class);
                        if (nm != null) nm.cancel(ARCHIVE_TEST_ID);
                    } catch (Throwable ignored) {
                    }
                    renderCurrent(true);
                });
    }

    /**
     * The public Android 16+ route: a properly styled ongoing notification can request system
     * promotion. ColorOS may render that native promotion as its own fluid capsule. All state
     * shown here comes from platform capability queries or the posted notification flags.
     */
    private LinearLayout liveNotificationCard() {
        LinearLayout c = card();
        boolean supported = NativeLiveNotifications.isPlatformCapable();
        boolean allowed = NativeLiveNotifications.canPostPromoted(this);
        NativeLiveNotifications.State live = NativeLiveNotifications.inspect(this);

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = textView("Android Live Updates", 17, text, true);
        heading.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String badgeText;
        int badgeColor;
        int badgeBack;
        if (!supported) {
            badgeText = "本机接口不可用";
            badgeColor = orange; badgeBack = orangeSoft;
        } else if (live.active && live.promoted) {
            badgeText = "系统已提升";
            badgeColor = green; badgeBack = greenSoft;
        } else if (live.active) {
            badgeText = "已发送 · 待提升";
            badgeColor = orange; badgeBack = orangeSoft;
        } else if (allowed) {
            badgeText = "允许请求提升";
            badgeColor = green; badgeBack = greenSoft;
        } else {
            badgeText = "需开启系统实时活动";
            badgeColor = orange; badgeBack = orangeSoft;
        }
        TextView badge = textView(badgeText, 11, badgeColor, true);
        badge.setPadding(dp(9), dp(5), dp(9), dp(5));
        badge.setBackground(rounded(badgeBack, 15));
        heading.addView(badge);
        c.addView(heading, margins(1, 9, 1, 0));

        TextView body = textView(
                "路线更正：除了需要商务准入的 OPPO SeedlingSupportSDK，Android 16+ 还为普通应用提供公开的 Live Updates / promoted ongoing 通知接口。ColorOS 17 可以选择将它呈现为流体云 / 实况胶囊；是否提升仍由系统决定，应用只发出请求并读取真实标志，不伪造结果。",
                13, sub, false);
        body.setLineSpacing(0f, 1.22f);
        c.addView(body, margins(1, 10, 1, 6));
        addDivider(c);
        addInfoRow(c, "原生接口", supported
                ? "Android " + Build.VERSION.SDK_INT + " · 可调用" : "未检测到 promoted ongoing 接口", supported ? green : orange);
        addDivider(c);
        addInfoRow(c, "系统允许提升", allowed
                ? "是 · canPostPromotedNotifications" : "否 · 需在系统中允许实时活动", allowed ? green : orange);
        if (live.active) {
            addDivider(c);
            addInfoRow(c, "系统提升标志", live.promoted
                    ? "FLAG_PROMOTED_ONGOING 已置位" : "未置位 · 当前仅普通常驻", live.promoted ? green : orange);
            addDivider(c);
            addInfoRow(c, "结构校验", live.promotable ? "hasPromotableCharacteristics=true" : "未通过或不可查询",
                    live.promotable ? green : orange);
        }

        Button action = new Button(this);
        if (!supported) {
            action.setText("当前系统不支持原生实时通知");
        } else if (live.active) {
            action.setText("撤回原生实时通知");
        } else if (!allowed) {
            action.setText("打开系统通知 / 实时活动设置");
        } else {
            action.setText("开始 60 秒原生实时通知探测");
        }
        action.setAllCaps(false);
        action.setTextSize(15);
        action.setTextColor(Color.WHITE);
        action.setTypeface(Typeface.DEFAULT_BOLD);
        action.setEnabled(supported);
        action.setBackground(TideVisuals.accentButton(this,
                dark ? Color.rgb(38, 159, 233) : Color.rgb(20, 126, 221),
                dark ? Color.rgb(76, 111, 235) : Color.rgb(24, 88, 190), 19f));
        action.setAlpha(supported ? 1f : 0.5f);
        action.setOnClickListener(v -> {
            if (live.active) cancelLiveProbe();
            else if (!allowed) openLivePromotionSettings();
            else requestLiveProbe();
        });
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        ap.topMargin = dp(13);
        c.addView(action, ap);

        String state;
        int stateColor = sub;
        if (!supported) {
            state = "此路线需要 Android 16 QPR2 / Android 17 的 promoted ongoing 接口；当前设备只能使用普通通知。";
        } else if (!allowed) {
            state = "系统尚未允许汐渡请求提升。点上方按钮进入系统设置，开启“流体云显示实时活动”（或等效的实时动态 / 置顶通知选项）后，返回本页会自动复查；本应用不会绕过系统开关。";
            stateColor = orange;
        } else if (live.active) {
            state = live.promoted
                    ? "这条探测通知正由系统提升显示，最长 60 秒后自动撤回；你也可以现在撤回或下拉通知栏提前移除。"
                    : "探测通知已发出，暂未读到提升标志；系统可能仍在处理、用户关闭了实时动态，或 ColorOS 没有提升它。";
            stateColor = live.promoted ? green : orange;
        } else if (liveDenied) {
            state = "没有普通通知权限，无法发送原生实时通知。请再次点按并在系统对话框允许通知。";
            stateColor = orange;
        } else if (!liveError.isEmpty()) {
            state = liveError;
            stateColor = red;
        } else {
            state = "仅在你点按时发送一次 60 秒的临时探测通知，不启动前台服务、不常驻，也不会自动反复提醒。";
        }
        TextView status = textView(state, 12, stateColor, false);
        status.setLineSpacing(0f, 1.2f);
        c.addView(status, margins(2, 10, 2, 10));
        return c;
    }

    /**
     * Opt-in live update driven only by the real WatchGuard report path. It covers the whole
     * disconnect cycle ("已断开" and "恢复中") and is withdrawn only after a real reconnect.
     * This card never requests a disconnect for demonstration; when connected it stays on standby
     * and does not occupy the system capsule.
     */
    private LinearLayout recoveryLiveCard(Snapshot s) {
        LinearLayout c = card();
        boolean supported = NativeLiveNotifications.isPlatformCapable();
        boolean allowed = NativeLiveNotifications.canPostPromoted(this);
        NativeLiveNotifications.State live = NativeLiveNotifications.inspect(this, WatchLiveNotifier.ID);
        boolean exhausted = "DISCONNECTED".equals(s.state) && s.attempts >= WatchGuard.MAX_ATTEMPTS;
        boolean pairingRejected = s.reason != null && s.reason.startsWith("pairing_rejected");

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = textView("Apple Watch 连接实况", 17, text, true);
        heading.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String badgeText;
        int badgeColor;
        int badgeBack;
        if (!supported) {
            badgeText = "当前系统不支持";
            badgeColor = orange; badgeBack = orangeSoft;
        } else if (!s.watchLive) {
            badgeText = "默认关闭";
            badgeColor = sub; badgeBack = divider;
        } else if (!allowed) {
            badgeText = "系统未允许显示";
            badgeColor = orange; badgeBack = orangeSoft;
        } else if (live.active && live.promoted) {
            badgeText = "正在显示";
            badgeColor = green; badgeBack = greenSoft;
        } else if (live.active) {
            badgeText = "已发布 · 等候显示";
            badgeColor = orange; badgeBack = orangeSoft;
        } else if (WatchLiveNotifier.isCurrentSessionDismissed(this)) {
            badgeText = "已开启 · 本轮已划掉";
            badgeColor = orange; badgeBack = orangeSoft;
        } else if ("CONNECTED".equals(s.state)) {
            badgeText = "已开启 · 待机";
            badgeColor = green; badgeBack = greenSoft;
        } else {
            badgeText = "已开启 · 当前不显示";
            badgeColor = orange; badgeBack = orangeSoft;
        }
        TextView badge = textView(badgeText, 11, badgeColor, true);
        badge.setPadding(dp(9), dp(5), dp(9), dp(5));
        badge.setBackground(rounded(badgeBack, 15));
        heading.addView(badge);
        c.addView(heading, margins(1, 9, 1, 0));

        TextView body = textView(
                "打开后，手表先前连接过并真的断开时，会在状态栏/流体云显示「已断开」；自动重连期间显示「恢复中」，重新连上后自动收起。自动重连开启时，可直接在通知上关闭它。",
                13, sub, false);
        body.setLineSpacing(0f, 1.22f);
        c.addView(body, margins(1, 10, 1, 4));
        createSwitchRow(c, "断开/恢复时显示实况",
                "默认关闭。只根据 OPPO 健康报告的真实连接状态显示，不包含手表标识、蓝牙地址或通知内容。",
                s.watchLive, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setWatchLiveEnabled(checked);
                    renderCurrent(true);
                });
        if (live.active) {
            addDivider(c);
            addInfoRow(c, "显示状态", live.promoted ? "已显示" : "已发布 · 还没有显示出来",
                    live.promoted ? green : orange);
        }

        String state;
        int stateColor = sub;
        if (!supported) {
            state = "当前系统不支持这个功能。";
        } else if (!s.watchLive) {
            state = "尚未开启。打开后，手表断开时显示「已断开」，自动重连期间显示「恢复中」；关闭会立即撤掉。";
        } else if (!allowed) {
            state = "开关已开启，但系统还没允许显示。请打开上方的系统设置，允许「流体云显示实时活动」；允许前不会发送实况。";
            stateColor = orange;
        } else if (live.active) {
            String word = "CONNECTING".equals(s.state) ? "恢复中" : "已断开";
            String actionHint = s.autoReconnect
                    ? "；也可以直接在通知上用「关闭自动重连」关闭自动重试" : "";
            state = live.promoted
                    ? "正在显示「" + word + "」，系统已经显示这条提示。重新连接、关闭本开关或划掉后会收回" + actionHint + "。"
                    : "当前状态为「" + word + "」，提示已发出但系统暂时还没显示；可能仍在处理，或还没允许显示。";
            stateColor = live.promoted ? green : orange;
        } else if (WatchLiveNotifier.isCurrentSessionDismissed(this)) {
            state = "这一轮断开实况已被你划掉，本轮不会反复弹出；下次真的断开重连再提示。";
            stateColor = orange;
        } else if (s.updatedAt > 0L && System.currentTimeMillis() - s.updatedAt >= 120000L) {
            state = "最近一次状态上报已超过 2 分钟，实况可能没有刷新。多数情况是汐渡被系统清理或强行停止了：打开一次汐渡，并在应用信息里允许自启动、后台运行。";
            stateColor = orange;
        } else if ("CONNECTED".equals(s.state)) {
            state = "开关已开启，手表当前已连接，正在待机。真的断开时会显示「已断开」，自动重连期间显示「恢复中」。";
            stateColor = green;
        } else if (!s.autoReconnect) {
            state = "自动重连已关闭；手表断开时仍会显示「已断开」，但不会自动重试，重新连上后自动收起。";
            stateColor = orange;
        } else if (pairingRejected) {
            state = "OPPO 报告配对异常，本轮不再自动重试；手表仍断开时会显示「已断开」，重新连上后自动收起。";
            stateColor = orange;
        } else if (exhausted) {
            state = "本轮自动重试已用完；手表仍断开时会显示「已断开」，重新连上后自动收起。";
            stateColor = orange;
        } else {
            state = "开关已开启；手表连接过之后，下次断开时会显示「已断开」。";
            stateColor = orange;
        }
        TextView status = textView(state, 12, stateColor, false);
        status.setLineSpacing(0f, 1.2f);
        c.addView(status, margins(2, 8, 2, 10));
        return c;
    }

    /** Standard notification control: same author/user, but no promotion request or rich style. */
    private LinearLayout ordinaryNotificationCard() {
        LinearLayout c = card();
        boolean active = NativeLiveNotifications.hasActive(this, PROBE_ID);
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = textView("普通状态通知", 17, text, true);
        heading.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView badge = textView(active ? "普通通知活跃中" : "不请求系统提升", 11, active ? accent : sub, true);
        badge.setPadding(dp(9), dp(5), dp(9), dp(5));
        badge.setBackground(rounded(active ? accentSoft : divider, 15));
        heading.addView(badge);
        c.addView(heading, margins(1, 9, 1, 0));
        TextView body = textView(
                "对照用。下面只发标准 status 通知，使用 BigTextStyle，不设置 ongoing / promoted 请求，也没有 ProgressStyle，临时显示 2 分钟。即使它与实时通知同时存在，系统也不应把它当作 Live Update。",
                13, sub, false);
        body.setLineSpacing(0f, 1.22f);
        c.addView(body, margins(1, 10, 1, 0));

        Button probe = new Button(this);
        probe.setText(active ? "撤回普通测试通知" : "发送本应用普通测试通知");
        probe.setAllCaps(false);
        probe.setTextSize(15);
        probe.setTextColor(Color.WHITE);
        probe.setTypeface(Typeface.DEFAULT_BOLD);
        probe.setBackground(TideVisuals.accentButton(this,
                dark ? Color.rgb(38, 159, 233) : Color.rgb(20, 126, 221),
                dark ? Color.rgb(76, 111, 235) : Color.rgb(24, 88, 190), 19f));
        probe.setOnClickListener(v -> {
            if (active) cancelProbeNotification();
            else requestProbeNotification();
        });
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        pp.topMargin = dp(15);
        c.addView(probe, pp);

        String state;
        if (probeDenied) state = "没有通知权限或系统服务不可用，未能发送。可再次点按并允许通知。";
        else if (active) state = "普通状态通知活跃中，最多 2 分钟后自动撤回；可点上方按钮提前撤回。它不会显示为原生实时通知。";
        else if (probeSent) state = "刚才的普通通知已撤回或已到期。它始终只是一条普通状态通知。";
        else state = "只有点击后才会申请通知权限；这条对照通知不会请求提升，也没有常驻通知或前台服务。";
        TextView status = textView(state, 12, active ? accent : sub, false);
        status.setLineSpacing(0f, 1.2f);
        c.addView(status, margins(2, 10, 2, 10));
        return c;
    }

    private boolean notificationPermissionMissing() {
        return Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
    }

    private void requestLiveProbe() {
        if (notificationPermissionMissing()) {
            pendingNotifyRequest = REQUEST_LIVE;
            liveDenied = false;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFY);
            return;
        }
        startLiveProbe();
    }

    private void startLiveProbe() {
        pendingNotifyRequest = REQUEST_NONE;
        try {
            NativeLiveNotifications.postProbe(this);
            liveDenied = false;
            liveError = "";
        } catch (Throwable error) {
            liveError = "未能发送原生实时通知：" + shortError(error);
        }
        renderCurrent(true);
    }

    private void cancelLiveProbe() {
        NativeLiveNotifications.cancelProbe(this);
        liveError = "";
        renderCurrent(true);
    }

    private void openLivePromotionSettings() {
        if (!NativeLiveNotifications.openPromotionSettings(this)) {
            liveError = "系统没有可用的实时活动设置入口；请在应用通知设置中手动允许。";
            renderCurrent(true);
        }
    }

    private void requestProbeNotification() {
        if (notificationPermissionMissing()) {
            pendingNotifyRequest = REQUEST_PROBE;
            probeDenied = false;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFY);
            return;
        }
        postProbeNotification();
    }

    private void postProbeNotification() {
        pendingNotifyRequest = REQUEST_NONE;
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) throw new IllegalStateException("notification service unavailable");
            NotificationChannel channel = new NotificationChannel(PROBE_CHANNEL, "汐渡 · 本地通知实验",
                    NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("仅用于用户主动发送的普通通知对照，不是系统流体云。");
            nm.createNotificationChannel(channel);
            Intent open = new Intent(this, DiagnosticActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent tap = PendingIntent.getActivity(this, PROBE_ID, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            String message = "汐渡发出的普通状态通知：不请求系统提升，也不是实时通知。";
            int statIcon = getResources().getIdentifier("ic_stat_tidecross", "drawable", getPackageName());
            if (statIcon == 0) statIcon = android.R.drawable.ic_dialog_info;
            Notification n = new Notification.Builder(this, PROBE_CHANNEL)
                    .setSmallIcon(statIcon)
                    .setContentTitle("汐渡 · 普通通知对照")
                    .setContentText(message)
                    .setStyle(new Notification.BigTextStyle().bigText(message))
                    .setContentIntent(tap)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(true)
                    .setWhen(System.currentTimeMillis())
                    .setTimeoutAfter(120000L)
                    .setCategory(Notification.CATEGORY_STATUS)
                    .setColor(accent)
                    .build();
            nm.notify(PROBE_ID, n);
            probeDenied = false;
            probeSent = true;
            renderCurrent(true);
        } catch (Throwable error) {
            probeSent = false;
            probeDenied = true;
            renderCurrent(true);
        }
    }

    private void cancelProbeNotification() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(PROBE_ID);
        } catch (Throwable ignored) {
        }
        probeDenied = false;
        renderCurrent(true);
    }

    private static String shortError(Throwable error) {
        String message = error.getMessage();
        String value = error.getClass().getSimpleName() + (TextUtils.isEmpty(message) ? "" : " · " + message);
        return value.length() <= 140 ? value : value.substring(0, 140) + "…";
    }

    private LinearLayout notificationCard(boolean enabled, String kind, String description, long allowed, long forced,
                                          android.widget.CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout c = card();
        c.addView(switchRow("放行 iPhone 通知", enabled ? "已开启 · 按下方规则处理" : "已关闭 · 使用 OPPO 默认规则", enabled, listener));
        TextView desc = textView(description, 13, sub, false);
        desc.setLineSpacing(0f, 1.22f);
        desc.setPadding(dp(2), dp(10), dp(2), dp(2));
        c.addView(desc);
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setPadding(dp(2), dp(14), dp(2), 0);
        stats.addView(chip("累计放行 " + allowed, green, greenSoft));
        stats.addView(chip("绕过拦截 " + forced, accent, accentSoft), margins(8, 0, 0, 0));
        c.addView(stats);
        return c;
    }

    private TextView chip(String value, int fg, int back) {
        TextView t = textView(value, 12, fg, true);
        t.setPadding(dp(10), dp(5), dp(10), dp(5));
        t.setBackground(rounded(back, 14));
        return t;
    }

    /** Supplemental iPhone -> OPPO selective policy. Observed identifiers come only from metadata history. */
    private LinearLayout policyCard(Snapshot s) {
        LinearLayout c = card();
        boolean only = s.inboundOnly;
        Set<String> allow = s.inboundAllow;
        String title = "只放行我勾选的应用";
        createSwitchRow(c, title,
                "关闭：所有普通应用都按上面的开关处理。打开：只强制放行下面勾选的应用，其它应用按 OPPO 默认规则。",
                only, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_inbound_allowlist_only", checked);
                    renderCurrent(true);
                });
        TextView stateLine = textView(only
                ? "已开启：只有清单里勾选的应用会被强制放行；已选 " + allow.size() + " 个。"
                : "当前对所有普通应用生效。先勾选应用，再打开这个开关，就会按名单放行。", 12, only ? accent : sub, false);
        stateLine.setLineSpacing(0f, 1.2f);
        c.addView(stateLine, margins(2, 6, 2, 8));
        Map<String, Integer> observed = observedApps(s);
        // Keep selected IDs manageable even after history was cleared or their events aged out.
        for (String saved : allow) {
            if (!observed.containsKey(saved)) observed.put(saved, 0);
        }
        if (observed.isEmpty()) {
            emptyState(c, "还没有记录到应用。打开上面的通知开关，收到一次通知后这里会出现应用名称和标识。");
        } else {
            String sectionKey = "allow_in";
            boolean expanded = isExpanded(sectionKey);
            addDivider(c);
            addCollapseToggle(c, sectionKey,
                    expanded ? "收起应用列表" : "展开应用列表（" + observed.size() + " 个）",
                    "收起应用列表", 6);
            if (expanded) {
                for (Map.Entry<String, Integer> entry : observed.entrySet()) {
                addDivider(c);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(1), dp(8), dp(1), dp(8));
                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                String rawId = entry.getKey();
                String shownName = appDisplayName(rawId);
                TextView key = textView(shownName, 14, text, true);
                key.setMaxLines(1);
                key.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(key);
                String countText = entry.getValue() == 0
                        ? "已选中 · 最近没有新通知" : "已看到 " + entry.getValue() + " 次";
                if (!shownName.equals(rawId)) countText = rawId + " · " + countText;
                TextView count = textView(countText, 12, sub, false);
                texts.addView(count, margins(0, 3, 0, 0));
                row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                Switch sw = new Switch(this);
                sw.setChecked(allow.contains(entry.getKey()));
                TideVisuals.styleSwitch(sw, dark, accent);
                sw.setOnCheckedChangeListener((buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setAppRule("in", entry.getKey(), checked);
                    renderCurrent(true);
                });
                row.addView(sw);
                c.addView(row);
                }
            }
        }
        return c;
    }

    private void createSwitchRow(LinearLayout parent, String title, String description, boolean checked,
                                 android.widget.CompoundButton.OnCheckedChangeListener listener) {
        parent.addView(switchRow(title, description, checked, listener));
    }

    private Map<String, Integer> observedApps(Snapshot s) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        String prefix = INBOUND_LABEL_PREFIX;
        List<Event> source = events(s, "in", TideHistoryPolicy.MAX_ENTRIES);
        for (Event e : source) {
            if (!e.label.startsWith(prefix)) continue;
            String key = e.label.substring(prefix.length());
            if (key.isEmpty()) continue;
            Integer old = counts.get(key);
            counts.put(key, old == null ? 1 : old + 1);
        }
        return counts;
    }

    // ------------------------------------------------------------------ settings

    private boolean isGuardFresh(Snapshot s) {
        return s != null && s.updatedAt > 0L
                && System.currentTimeMillis() - s.updatedAt < 30000L;
    }

    private LinearLayout healthCheckCard(Snapshot s) {
        LinearLayout c = card();
        final boolean fresh = isGuardFresh(s);
        addCheckRow(c, "手表守护", fresh ? "正在工作" : "未收到状态",
                fresh ? green : orange, fresh ? null : "打开 OPPO 健康", () -> {
                    try {
                        Intent launch = getPackageManager().getLaunchIntentForPackage("com.heytap.health");
                        if (launch != null) startActivity(launch);
                    } catch (Throwable ignored) {
                    }
                });
        addDivider(c);
        final boolean notifyAllowed = !notificationPermissionMissing();
        addCheckRow(c, "通知权限", notifyAllowed ? "已允许" : "未允许",
                notifyAllowed ? green : orange, notifyAllowed ? null : "去设置",
                notifyAllowed ? null : () -> openSelfNotificationSettings());
        addDivider(c);
        final boolean liveCapable = NativeLiveNotifications.isPlatformCapable();
        final boolean liveAllowed = liveCapable && NativeLiveNotifications.canPostPromoted(this);
        addCheckRow(c, "连接实况显示权限",
                !liveCapable ? "当前系统不支持" : (liveAllowed ? "已允许" : "未允许"),
                !liveCapable ? sub : (liveAllowed ? green : orange),
                liveCapable && !liveAllowed ? "去开启" : null, () -> {
                    if (!NativeLiveNotifications.openPromotionSettings(this)) {
                        android.widget.Toast.makeText(this,
                                "系统没有可用的设置入口，请在应用通知设置里手动允许",
                                android.widget.Toast.LENGTH_LONG).show();
                    }
                });
        addDivider(c);
        final boolean archiveEnabled = TideContentArchive.isEnabled(this);
        final boolean archiveAccess = TideContentArchive.hasListenerAccess(this);
        addCheckRow(c, "通知内容历史",
                !archiveEnabled ? "未开启（可选）" : (archiveAccess ? "已授权" : "未授权"),
                !archiveEnabled ? sub : (archiveAccess ? green : orange),
                archiveEnabled && !archiveAccess ? "去授权" : null,
                archiveEnabled && !archiveAccess
                        ? () -> TideContentArchive.openListenerAccessSettings(this) : null);
        addDivider(c);
        addHookRows(c, s);
        if (!fresh) {
            addDivider(c);
            TextView hint = textView("还没收到手表状态：请确认 LSPosed 已启用汐渡并勾选 OPPO 健康，然后打开一次 OPPO 健康。",
                    12, orange, false);
            hint.setLineSpacing(0f, 1.2f);
            c.addView(hint, margins(2, 11, 2, 4));
        }
        return c;
    }

    /** User-visible gate/hook-miss status for the three hooked OPPO packages. */
    private void addHookRows(LinearLayout parent, Snapshot s) {
        TextView title = textView("Hook 适配（只安装到已验证的厂商版本）", 12, sub, true);
        parent.addView(title, margins(2, 8, 2, 2));
        for (int i = 0; i < HOOK_PACKAGES.length; i++) {
            JSONObject record = s.hookStatus == null ? null : s.hookStatus.optJSONObject(HOOK_PACKAGES[i]);
            String label = HOOK_LABELS[i];
            String line;
            int color;
            if (record == null) {
                line = label + " · 等待上报";
                color = sub;
            } else {
                String gate = record.optString("gate_status", "");
                String shown = record.optString("installed_version", "");
                if (shown.isEmpty()) shown = "未知版本";
                String verified = record.optString("verified_version", "");
                int ok = record.optInt("installed", 0);
                int miss = record.optInt("missed", 0);
                if (HookVersionGate.STATUS_VERIFIED.equals(gate)) {
                    if (ok > 0 && miss == 0) {
                        line = label + " " + shown + " · 已适配（" + ok + " 项）";
                        color = green;
                    } else if (ok > 0) {
                        line = label + " " + shown + " · 部分命中（已装 " + ok + " / 未命中 " + miss + "）";
                        color = orange;
                    } else {
                        line = label + " " + shown + " · 适配失败（" + miss + " 项），请反馈版本信息";
                        color = orange;
                    }
                } else if (HookVersionGate.STATUS_UNTESTED.equals(gate)) {
                    line = label + " " + shown + " · 版本未验证（仅支持 " + verified + "），未启用模块功能";
                    color = orange;
                } else if (HookVersionGate.STATUS_MISSING.equals(gate)) {
                    line = label + " · 读不到版本，未安装 Hook";
                    color = orange;
                } else {
                    line = label + " " + shown + " · 未适配（" + HookVersionGate.displayLabel(gate) + "）";
                    color = orange;
                }
            }
            TextView row = textView(line, 12, color, false);
            row.setLineSpacing(0f, 1.15f);
            parent.addView(row, margins(2, 4, 2, 4));
        }
    }

    private String hookStatusSummary(Snapshot s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < HOOK_PACKAGES.length; i++) {
            if (i > 0) b.append("；");
            JSONObject record = s.hookStatus == null ? null : s.hookStatus.optJSONObject(HOOK_PACKAGES[i]);
            b.append(HOOK_LABELS[i]).append('=');
            if (record == null) {
                b.append("等待上报");
                continue;
            }
            String gate = record.optString("gate_status", "");
            b.append(gate).append('(').append(record.optString("installed_version", "?")).append(')');
            if (HookVersionGate.STATUS_VERIFIED.equals(gate)) {
                b.append(" 已装=").append(record.optInt("installed", 0))
                        .append(" 未命中=").append(record.optInt("missed", 0));
            } else {
                b.append(" 仅适配=").append(record.optString("verified_version", "?"));
            }
        }
        return b.toString();
    }

    private void addCheckRow(LinearLayout parent, String title, String state, int stateColor,
                             String action, Runnable onAction) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(11), dp(2), dp(11));
        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(stateColor);
        dot.setBackground(dotBg);
        row.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
        TextView name = textView(title, 14, text, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = dp(10);
        row.addView(name, nlp);
        row.addView(textView(state, 12, stateColor, false));
        if (action != null && onAction != null) {
            Button button = new Button(this);
            button.setText(action);
            button.setTextSize(12);
            button.setTextColor(accent);
            button.setAllCaps(false);
            button.setBackground(rounded(accentSoft, 14));
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setMinHeight(0);
            button.setMinimumHeight(0);
            button.setIncludeFontPadding(false);
            button.setPadding(dp(10), 0, dp(10), 0);
            button.setOnClickListener(v -> onAction.run());
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
            blp.leftMargin = dp(8);
            row.addView(button, blp);
        }
        parent.addView(row);
    }

    private void openSelfNotificationSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        } catch (Throwable ignored) {
            android.widget.Toast.makeText(this, tr("无法打开系统通知设置", "Cannot open system notification settings"), android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout appearanceCard() {
        LinearLayout c = card();
        c.addView(textView("主题", 14, text, false), margins(2, 9, 2, 0));
        String mode = TideVisuals.themeMode(this);
        String[] keys = {TideVisuals.THEME_SYSTEM, TideVisuals.THEME_LIGHT, TideVisuals.THEME_DARK};
        String[] labels = {"跟随系统", "浅色", "深色"};
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i];
            boolean selected = key.equals(mode);
            Button button = new Button(this);
            button.setText(labels[i]);
            button.setTextSize(14);
            button.setTextColor(selected ? accent : text);
            button.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            button.setAllCaps(false);
            button.setBackground(rounded(selected ? accentSoft : surfaceAlt, 15));
            button.setOnClickListener(v -> {
                if (key.equals(TideVisuals.themeMode(this))) return;
                getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                        .putString(TideVisuals.PREF_THEME, key).apply();
                recreate();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            if (i > 0) lp.leftMargin = dp(6);
            row.addView(button, lp);
        }
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(10);
        c.addView(row, rowLp);
        TextView hint = textView("选择后立即生效；「跟随系统」会随 ColorOS 的深浅色自动切换。", 12, sub, false);
        hint.setLineSpacing(0f, 1.2f);
        c.addView(hint, margins(2, 10, 2, 6));
        addDivider(c);
        c.addView(switchRow("减少模糊效果（更省电）",
                "关闭底部栏实时模糊取样和背景模糊，保留玻璃配色；切换后立即生效。",
                reduceEffects, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                            .putBoolean(PREF_REDUCE_EFFECTS, checked).apply();
                    recreate();
                }));
        return c;
    }

    private void openAppInfo(String packageName) {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + packageName)));
        } catch (Throwable ignored) {
            android.widget.Toast.makeText(this, tr("无法打开应用信息", "Cannot open app info"), android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private String installedVersion(String packageName) {
        try {
            String version = getPackageManager().getPackageInfo(packageName, 0).versionName;
            return TextUtils.isEmpty(version) ? "未知" : version;
        } catch (Throwable error) {
            return "未安装";
        }
    }

    private String friendlyState(String state) {
        if ("CONNECTED".equals(state)) return tr("已连接", "Connected");
        if ("DISCONNECTED".equals(state)) return tr("已断开", "Disconnected");
        if ("CONNECTING".equals(state)) return tr("连接中", "Connecting");
        return tr("尚未连接", "Not connected");
    }

    private String environmentInfo(Snapshot s) {
        boolean capable = NativeLiveNotifications.isPlatformCapable();
        boolean allowed = capable && NativeLiveNotifications.canPostPromoted(this);
        boolean archiveEnabled = TideContentArchive.isEnabled(this);
        StringBuilder b = new StringBuilder();
        b.append(tr("汐渡 ", "Tidecross ")).append(VERSION_LABEL).append(tr("（build ", " (build ")).append(BUILD_NUMBER).append(tr("）", ")")).append('\n');
        b.append(tr("设备：", "Device: ")).append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        b.append(tr("系统：Android ", "OS: Android ")).append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        b.append(tr("系统版本：", "Build: ")).append(Build.DISPLAY).append('\n');
        b.append(tr("OPPO 健康：", "OPPO Health: ")).append(installedVersion("com.heytap.health")).append('\n');
        b.append(tr("OPPO 互联：", "OPPO Linker: ")).append(installedVersion("com.oplus.linker")).append('\n');
        b.append(tr("电话（InCallUI）：", "Phone (InCallUI): ")).append(installedVersion("com.android.incallui")).append('\n');
        b.append(tr("模块适配状态：", "Module status: ")).append(envHookSummary(s)).append('\n');
        b.append(tr("LSPosed 守护上报：", "Guard reports: ")).append(isGuardFresh(s) ? tr("正常", "OK") : tr("未收到", "none")).append('\n');
        b.append(tr("手表状态：", "Watch state: ")).append(friendlyState(s.state)).append('\n');
        b.append(tr("自动重连：", "Auto-reconnect: ")).append(s.autoReconnect ? tr("开", "on") : tr("关", "off")).append('\n');
        b.append(tr("接收 iPhone 通知：", "Allow iPhone notifications: ")).append(s.inbound ? tr("开", "on") : tr("关", "off")).append('\n');
        b.append(tr("OPPO → iPhone 通知：由 OPPO 互联原生控制", "OPPO → iPhone notifications: native OPPO Linker controls")).append('\n');
        b.append(tr("iPhone 骚扰来电自动挂断：", "iPhone spam-call auto-reject: ")).append(s.callGuardEnabled ? tr("开", "on") : tr("关", "off")).append('\n');
        b.append(tr("实时活动：", "Live Updates: ")).append(!capable ? tr("系统不支持", "unsupported")
                : (allowed ? tr("支持 · 已允许", "supported · allowed") : tr("支持 · 未允许", "supported · not allowed"))).append('\n');
        b.append(tr("通知内容历史：", "Content history: ")).append(!archiveEnabled ? tr("未开启", "off")
                : tr("已开启 · 通知使用权", "on · notification access ")
                + (TideContentArchive.hasListenerAccess(this) ? tr("已授权", "granted") : tr("未授权", "not granted"))).append('\n');
        b.append(tr("通知权限：", "Notification permission: ")).append(notificationPermissionMissing() ? tr("未允许", "not allowed") : tr("已允许", "allowed"));
        return b.toString();
    }

    private String envHookSummary(Snapshot s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < HOOK_PACKAGES.length; i++) {
            if (i > 0) b.append(tr("；", "; "));
            String label = i == 0 ? tr("OPPO 健康", "OPPO Health") : (i == 1 ? tr("OPPO 互联", "OPPO Linker") : tr("电话", "Phone"));
            JSONObject record = s.hookStatus == null ? null : s.hookStatus.optJSONObject(HOOK_PACKAGES[i]);
            b.append(label).append('=');
            if (record == null) {
                b.append(tr("等待上报", "waiting"));
                continue;
            }
            String gate = record.optString("gate_status", "");
            b.append(gate).append('(').append(record.optString("installed_version", "?")).append(')');
            if (HookVersionGate.STATUS_VERIFIED.equals(gate)) {
                b.append(tr(" 已装=", " installed=")).append(record.optInt("installed", 0))
                        .append(tr(" 未命中=", " missed=")).append(record.optInt("missed", 0));
            } else {
                b.append(tr(" 仅适配=", " verified=")).append(record.optString("verified_version", "?"));
            }
        }
        return b.toString();
    }

    private void showEnvironmentInfo(Snapshot s) {
        final String info = environmentInfo(s);
        LinearLayout box = dialogShell();
        box.addView(textView(tr("环境信息（反馈用）", "Environment info"), 20, text, true));
        TextView body = textView(info, 13, text, false);
        body.setLineSpacing(0f, 1.26f);
        body.setTextIsSelectable(true);
        ScrollView bodyScroll = new ScrollView(this);
        bodyScroll.addView(body);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320));
        slp.topMargin = dp(10);
        box.addView(bodyScroll, slp);
        showTideDialogView(box, tr("关闭", "Close"), null, tr("复制", "Copy"), () -> {
            try {
                ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("Tidecross", info));
                android.widget.Toast.makeText(this, tr("已复制环境信息", "Environment info copied"), android.widget.Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
        });
    }

    /**
     * Reuses OPPO's own number-recognition label and harassment rules. The app switch is the only
     * Tidecross policy; no number list, network lookup or new runtime permission is added.
     */
    private LinearLayout callGuardCard(Snapshot s) {
        LinearLayout c = card();
        c.addView(switchRow("自动挂断 iPhone 骚扰来电",
                "复用 OPPO 电话的号码标记和骚扰拦截规则；只对 iPhone 来电生效，命中系统已开启的拦截类型时自动挂断。不新建号码库，也不上传号码。",
                s.callGuardEnabled, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    if (!checked) {
                        setFlag("set_call_guard_enabled", false);
                        renderCurrent(true);
                        return;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("开启自动挂断？")
                            .setMessage("iPhone 来电若被 OPPO 标记为诈骗、骚扰、广告推销或房产中介，并且命中系统骚扰拦截规则，会直接自动挂断。\n\n需要：「电话」(com.android.incallui) 在 LSPosed 作用域内，且系统「电话 → 骚扰拦截」里的号码识别和对应拦截类型已开启。iPhone 来电没有 SIM 槽位时，按 SIM 1 的规则判断。\n\n普通 SIM 来电仍由 OPPO 自己处理。")
                            .setNegativeButton("取消", (dialog, which) -> renderCurrent(true))
                            .setPositiveButton("开启", (dialog, which) -> {
                                setFlag("set_call_guard_enabled", true);
                                renderCurrent(true);
                            })
                            .show();
                }));
        addDivider(c);
        TextView note = textView("只处理 iPhone/HFP 来电；普通 SIM 来电、联系人和白名单号码不受影响。", 12, sub, false);
        note.setLineSpacing(0f, 1.2f);
        c.addView(note, margins(2, 10, 2, 0));
        TextView status = textView(s.callGuardEnabled
                        ? "当前已开启。若没有自动挂断，请检查 LSPosed 的「电话」作用域，以及系统骚扰拦截里的号码识别和对应拦截类型。"
                        : "当前未开启。",
                12, s.callGuardEnabled ? green : sub, false);
        status.setLineSpacing(0f, 1.2f);
        c.addView(status, margins(2, 6, 2, 8));
        return c;
    }

    private void buildSettings(Snapshot s) {
        addLabel("运行检查");
        content.addView(healthCheckCard(s));

        addSpace(20);
        addLabel("iPhone 来电保护");
        content.addView(callGuardCard(s));

        addSpace(20);
        addLabel("外观");
        content.addView(appearanceCard());

        addSpace(20);
        addLabel("应用名称");
        content.addView(appNamesCard());

        addSpace(20);
        addLabel("本机记录");
        LinearLayout data = card();
        addInfoRow(data, "最近记录", s.events.length() + " / " + TideHistoryPolicy.MAX_ENTRIES + " 条", text);
        addDivider(data);
        addInfoRow(data, "自动重连累计", s.totalRetries + " 次", text);
        addDivider(data);
        addInfoRow(data, "已处理通知累计", s.totalInboundAllowed + " 条", text);
        addDivider(data);
        Button reset = new Button(this);
        reset.setText("清空记录和计数");
        reset.setTextSize(15);
        reset.setTextColor(red);
        reset.setAllCaps(false);
        reset.setBackground(rounded(redSoft, 16));
        reset.setOnClickListener(v -> confirmReset());
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        rp.topMargin = dp(14);
        data.addView(reset, rp);
        content.addView(data);

        addSpace(20);
        addLabel("检查更新");
        content.addView(updateCard());

        addSpace(20);
        addLabel("应用信息");
        LinearLayout info = card();
        addInfoRow(info, "应用", "汐渡 · Tidecross", text);
        addDivider(info);
        addInfoRow(info, "版本", VERSION_LABEL + " · build " + BUILD_NUMBER, text);
        addDivider(info);
        addInfoRow(info, "包名", getPackageName(), text);
        addDivider(info);
        addInfoRow(info, "LSPosed 需启用：OPPO 健康", "com.heytap.health", text);
        addDivider(info);
        addInfoRow(info, "LSPosed 需启用：OPPO 互联", "com.oplus.linker", text);
        addDivider(info);
        addInfoRow(info, "LSPosed 来电保护：电话", "com.android.incallui", text);
        addDivider(info);
        addInfoRow(info, "外观", "汐光玻璃 · 跟随系统深浅色", text);
        addDivider(info);
        Button env = new Button(this);
        env.setText("查看环境信息（反馈用）");
        env.setTextSize(14);
        env.setTextColor(accent);
        env.setAllCaps(false);
        env.setBackground(rounded(accentSoft, 16));
        env.setOnClickListener(v -> showEnvironmentInfo(s));
        LinearLayout.LayoutParams envLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        envLp.topMargin = dp(12);
        envLp.bottomMargin = dp(3);
        info.addView(env, envLp);
        content.addView(info);

        Button open = new Button(this);
        open.setText("打开 OPPO 健康");
        open.setTextSize(16);
        open.setTextColor(Color.WHITE);
        open.setTypeface(Typeface.DEFAULT_BOLD);
        open.setAllCaps(false);
        open.setBackground(TideVisuals.accentButton(this,
                dark ? Color.rgb(35, 156, 235) : Color.rgb(19, 122, 219),
                dark ? Color.rgb(74, 112, 236) : Color.rgb(22, 87, 190), 20f));
        open.setOnClickListener(v -> {
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage("com.heytap.health");
                if (launch != null) startActivity(launch);
            } catch (Throwable ignored) {
            }
        });
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        op.topMargin = dp(20);
        content.addView(open, op);

        LinearLayout appEntries = new LinearLayout(this);
        appEntries.setOrientation(LinearLayout.HORIZONTAL);
        Button healthInfo = new Button(this);
        healthInfo.setText("OPPO 健康应用信息");
        healthInfo.setTextSize(14);
        healthInfo.setTextColor(text);
        healthInfo.setAllCaps(false);
        healthInfo.setBackground(rounded(surfaceAlt, 16));
        healthInfo.setOnClickListener(v -> openAppInfo("com.heytap.health"));
        Button linkerInfo = new Button(this);
        linkerInfo.setText("OPPO 互联应用信息");
        linkerInfo.setTextSize(14);
        linkerInfo.setTextColor(text);
        linkerInfo.setAllCaps(false);
        linkerInfo.setBackground(rounded(surfaceAlt, 16));
        linkerInfo.setOnClickListener(v -> openAppInfo("com.oplus.linker"));
        appEntries.addView(healthInfo, weighted(1f, 0, 4));
        appEntries.addView(linkerInfo, weighted(1f, 4, 0));
        LinearLayout.LayoutParams entriesLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        entriesLp.topMargin = dp(10);
        content.addView(appEntries, entriesLp);
        TextView entriesHint = textView("在应用信息里可以设置后台运行、省电管理和自启动；不同 ColorOS 版本的菜单名称可能不同。", 12, sub, false);
        entriesHint.setLineSpacing(0f, 1.2f);
        content.addView(entriesHint, margins(4, 9, 4, 0));

        addSpace(20);
        addLabel("教程");
        LinearLayout guides = card();
        Button usage = new Button(this);
        usage.setText("使用教程");
        usage.setTextSize(15);
        usage.setTextColor(accent);
        usage.setAllCaps(false);
        usage.setBackground(rounded(accentSoft, 16));
        usage.setOnClickListener(v -> startActivity(new Intent(this, GuideActivity.class)
                .putExtra(GuideActivity.EXTRA_SECTION, "usage")));
        LinearLayout.LayoutParams usageLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        usageLp.topMargin = dp(10);
        guides.addView(usage, usageLp);
        Button keep = new Button(this);
        keep.setText("保活教程");
        keep.setTextSize(15);
        keep.setTextColor(text);
        keep.setAllCaps(false);
        keep.setBackground(rounded(surfaceAlt, 16));
        keep.setOnClickListener(v -> startActivity(new Intent(this, GuideActivity.class)
                .putExtra(GuideActivity.EXTRA_SECTION, "keepalive")));
        LinearLayout.LayoutParams keepLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        keepLp.topMargin = dp(10);
        guides.addView(keep, keepLp);
        content.addView(guides);

        addSpace(20);
        addLabel("支持与链接");
        LinearLayout support = card();
        Button github = new Button(this);
        github.setText("GitHub 仓库");
        github.setTextSize(15);
        github.setTextColor(accent);
        github.setAllCaps(false);
        github.setBackground(rounded(accentSoft, 16));
        github.setOnClickListener(v -> openExternalUrl(GITHUB_URL));
        LinearLayout.LayoutParams githubLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        githubLp.topMargin = dp(10);
        support.addView(github, githubLp);
        Button sponsor = new Button(this);
        sponsor.setText("打赏作者");
        sponsor.setTextSize(15);
        sponsor.setTextColor(text);
        sponsor.setAllCaps(false);
        sponsor.setBackground(rounded(surfaceAlt, 16));
        sponsor.setOnClickListener(v -> showSupportDialog());
        LinearLayout.LayoutParams sponsorLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        sponsorLp.topMargin = dp(10);
        support.addView(sponsor, sponsorLp);
        content.addView(support);

        addSpace(20);
        LinearLayout about = card();
        about.addView(textView("关于汐渡 Tidecross", 16, text, true), margins(0, 9, 0, 0));
        TextView body = textView("汐渡 Tidecross 是独立的 ColorOS 工具，非 OPPO、Apple 或小米官方产品。Apple Watch 守护与来电保护复用 OPPO 健康/电话自己的连接与判断；OPPO → iPhone 通知与逐应用开关完全由 OPPO 互联原生提供，汐渡只对 iPhone → OPPO 提供补充放行。\n\n界面、图标与汐光玻璃为自绘；本项目为独立实现，不包含其他项目的代码或资源。自有代码以 GPL-3.0-only 发布。联网只用于补全应用名称和手动检查更新，不发送通知文字、号码或账号。", 13, sub, false);
        body.setLineSpacing(0f, 1.25f);
        about.addView(body, margins(0, 10, 0, 0));
        about.setPadding(dp(18), dp(9), dp(18), dp(17));
        content.addView(about);

        TextView foot = textView("汐渡 Tidecross · 本地优先，按需联网", 12, sub, false);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(0f, 1.25f);
        content.addView(foot, margins(0, 20, 0, 0));
    }

    private LinearLayout appNamesCard() {
        LinearLayout c = card();
        final boolean enabled = TideAppNames.isOnlineLookupEnabled(this);
        c.addView(switchRow("联网补全应用名称",
                "开启后，只把缺少名称的 iPhone 应用 Bundle ID 发给 Apple 公共查询接口；不发送通知文字、号码、账号或设备标识。结果缓存在本机。",
                enabled, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    TideAppNames.setOnlineLookupEnabled(this, checked);
                    renderCurrent(true);
                }));
        addDivider(c);
        String state = enabled
                ? "本机已缓存 " + TideAppNames.cachedCount(this) + " 个应用名称。OPPO 自己提供的名称优先，查不到的继续显示原始标识。"
                : "联网补全已关闭，不再发起新查询；已缓存的名称仍会显示，其余显示 OPPO 提供的名称或原始标识。";
        TextView status = textView(state, 12, sub, false);
        status.setLineSpacing(0f, 1.2f);
        c.addView(status, margins(2, 10, 2, 8));
        return c;
    }

    private LinearLayout updateCard() {
        LinearLayout c = card();
        addInfoRow(c, "当前版本", VERSION_LABEL + " · build " + BUILD_NUMBER, text);
        addDivider(c);
        TextView desc = textView("只在你点按时访问 GitHub 官方 API，检查最新 Release。发现新版本后打开 GitHub 发布页，由系统浏览器下载；不会自动下载、静默安装或使用第三方转发服务。", 12, sub, false);
        desc.setLineSpacing(0f, 1.2f);
        c.addView(desc, margins(2, 10, 2, 0));

        String state;
        int stateColor = sub;
        if (updateCheckInFlight) {
            state = "正在检查最新版本…";
        } else if (updateResult == null) {
            state = "尚未检查。也可以直接打开发布页手动查看。";
        } else if (!updateResult.ok) {
            state = updateResult.message;
            stateColor = orange;
        } else if (updateResult.available) {
            state = "发现新版本 " + updateResult.tag + "，可下载更新。请打开 GitHub 发布页下载，并由系统完成安装确认。";
            stateColor = accent;
        } else if (TideUpdateChecker.compareVersions(updateResult.tag, VERSION_LABEL) < 0) {
            state = "GitHub 最新发布为 " + updateResult.tag + "；当前版本 " + VERSION_LABEL + " 不低于它。";
            stateColor = green;
        } else {
            state = "已是最新版本（" + updateResult.tag + "）。";
            stateColor = green;
        }
        TextView status = textView(state, 12, stateColor, false);
        status.setLineSpacing(0f, 1.2f);
        c.addView(status, margins(2, 10, 2, 0));

        Button check = new Button(this);
        check.setText(updateCheckInFlight ? "正在检查…"
                : (updateResult != null && updateResult.ok && !updateResult.available ? "重新检查" : "检查更新"));
        check.setTextSize(14);
        check.setTextColor(accent);
        check.setAllCaps(false);
        check.setBackground(rounded(accentSoft, 16));
        check.setEnabled(!updateCheckInFlight);
        check.setAlpha(updateCheckInFlight ? 0.6f : 1f);
        check.setOnClickListener(v -> checkForUpdates());
        LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        checkLp.topMargin = dp(12);
        c.addView(check, checkLp);

        if (!updateCheckInFlight && updateResult != null && (!updateResult.ok || updateResult.available)) {
            final String target = updateResult.ok && updateResult.available
                    ? updateResult.htmlUrl : TideUpdateChecker.RELEASES_PAGE;
            Button releases = new Button(this);
            releases.setText("打开发布页");
            releases.setTextSize(14);
            releases.setTextColor(text);
            releases.setAllCaps(false);
            releases.setBackground(rounded(surfaceAlt, 16));
            releases.setOnClickListener(v -> openExternalUrl(target));
            LinearLayout.LayoutParams releasesLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
            releasesLp.topMargin = dp(8);
            c.addView(releases, releasesLp);
        }
        c.setPadding(dp(18), dp(9), dp(18), dp(14));
        return c;
    }

    private void checkForUpdates() {
        if (updateCheckInFlight) return;
        updateCheckInFlight = true;
        updateResult = null;
        renderCurrent(true);
        TideUpdateChecker.checkAsync(VERSION_LABEL, result -> runOnUiThread(() -> {
            updateCheckInFlight = false;
            updateResult = result;
            if (!updateDownloadInFlight) {
                updateDownloadedPath = "";
                updateDownloadedSha256 = "";
                updateDownloadError = "";
                updateDownloadedVersionCode = 0L;
            }
            if (!isFinishing() && !isDestroyed()) renderCurrent(true);
        }));
    }

    private void requestAppNameLookup(Snapshot s) {
        if (s == null || !TideAppNames.isOnlineLookupEnabled(this)) return;
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (Event event : events(s, "in", TideHistoryPolicy.MAX_ENTRIES)) {
            if (event.label != null && event.label.startsWith(INBOUND_LABEL_PREFIX)) {
                String id = event.label.substring(INBOUND_LABEL_PREFIX.length());
                if (!id.isEmpty()) ids.add(id);
            }
        }
        ids.addAll(s.inboundAllow);
        if (ids.isEmpty()) return;
        TideAppNames.resolveMissingAsync(this, ids, () -> {
            if (!isFinishing() && !isDestroyed()) renderCurrent(true);
        });
    }

    private String appDisplayName(String id) {
        if (id == null) return "";
        String name = TideAppNames.nameFor(this, id);
        return name == null || name.isEmpty() ? id : name;
    }

    private String eventDisplayLabel(Event event) {
        String label = event == null || event.label == null ? "" : event.label;
        if (label.startsWith(INBOUND_LABEL_PREFIX)) {
            String id = label.substring(INBOUND_LABEL_PREFIX.length());
            String name = TideAppNames.nameFor(this, id);
            String shown = name.isEmpty() ? id : name;
            return tr(INBOUND_LABEL_PREFIX, "iPhone notification: ") + shown;
        }
        return legacyLabel(label);
    }

    private void openExternalUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable ignored) {
            android.widget.Toast.makeText(this, "无法打开链接", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void showSupportDialog() {
        LinearLayout box = dialogShell();
        box.addView(textView(tr("支持作者", "Support the author"), 20, text, true));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        addSupportQr(row, "WeChat", "donate_wechat", 0);
        addSupportQr(row, "Alipay", "donate_alipay", dp(12));
        box.addView(row, margins(0, 12, 0, 0));
        TextView note = textView(tr("感谢支持独立开发。扫码前请核对收款方，量力而行。",
                "Thanks for supporting independent development. Check the payee before scanning; give only what you can."), 12, sub, false);
        note.setLineSpacing(0f, 1.2f);
        box.addView(note, margins(0, 12, 0, 0));
        showTideDialogView(box, tr("关闭", "Close"), null);
    }

    private void addSupportQr(LinearLayout row, String label, String resourceName, int leftMargin) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView title = textView(label, 14, text, true);
        title.setGravity(Gravity.CENTER);
        column.addView(title);
        ImageView image = new ImageView(this);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int resId = getResources().getIdentifier(resourceName, "drawable", getPackageName());
        if (resId != 0) image.setImageResource(resId);
        LinearLayout.LayoutParams imageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        imageLp.topMargin = dp(8);
        column.addView(image, imageLp);
        LinearLayout.LayoutParams columnLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        columnLp.leftMargin = leftMargin;
        row.addView(column, columnLp);
    }

    private void confirmReset() {
        showTideDialog(tr("清空记录和计数？", "Clear records and counts?"),
                tr("会清除重连统计、入站通知处理次数和最近记录。不会改变功能开关、应用名单或 OPPO 系统设置。",
                        "Clears reconnect stats, inbound processing counts and recent records. Feature switches, app lists and OPPO settings stay unchanged."),
                tr("取消", "Cancel"), null, tr("清空", "Clear"), () -> {
                    try {
                        getContentResolver().call(BRIDGE, "reset_history", null, null);
                    } catch (Throwable ignored) {
                    }
                    renderCurrent(true);
                });
    }

    // ------------------------------------------------------------------ hero + nav

    private void addHero(Snapshot s) {
        heroCard = new LinearLayout(this);
        heroCard.setOrientation(LinearLayout.VERTICAL);
        heroCard.setPadding(dp(24), dp(23), dp(24), dp(24));
        // Glass depth comes from the rim and inner shading; a default grey elevation
        // shadow under a translucent card looks muddy against the blurred backdrop.
        heroCard.setElevation(0f);
        TextView eyebrow = textView("APPLE WATCH  ·  OPPO 健康", 11, Color.argb(225, 255, 255, 255), true);
        eyebrow.setLetterSpacing(0.08f);
        heroCard.addView(eyebrow);
        heroStatus = textView("", 29, Color.WHITE, true);
        heroCard.addView(heroStatus, margins(0, 13, 0, 0));
        heroDetail = textView("", 13, Color.argb(225, 255, 255, 255), false);
        heroDetail.setLineSpacing(0f, 1.16f);
        heroCard.addView(heroDetail, margins(0, 11, 0, 0));
        content.addView(heroCard);
        applyHero(s);
    }

    private void applyHero(Snapshot s) {
        if (heroCard == null || heroStatus == null) return;
        long age = s.updatedAt <= 0L ? Long.MAX_VALUE : System.currentTimeMillis() - s.updatedAt;
        String title;
        int start, end;
        if (age > 20000L) {
            title = tr("还没有收到连接状态", "No connection status yet");
            start = dark ? Color.rgb(86, 112, 143) : Color.rgb(107, 128, 155);
            end = dark ? Color.rgb(61, 83, 113) : Color.rgb(72, 93, 125);
            heroDetail.setText(tr("请在 LSPosed 中为 OPPO 健康启用汐渡，然后打开一次 OPPO 健康",
                    "Enable Tidecross for OPPO Health in LSPosed, then open OPPO Health once"));
        } else if ("CONNECTED".equals(s.state)) {
            title = tr("Apple Watch 已连接", "Apple Watch connected");
            start = Color.rgb(8, 184, 154); end = Color.rgb(29, 107, 222);
            heroDetail.setText(tr("状态稳定 · 最近变化 ", "Stable · changed ") + clock.format(new Date(s.stateChangedAt))
                    + tr(" · 最近上报 ", " · last report ") + ago(age));
        } else if ("CONNECTING".equals(s.state)) {
            title = tr("正在连接 Apple Watch…", "Connecting to Apple Watch…");
            start = Color.rgb(248, 159, 52); end = Color.rgb(232, 96, 71);
            heroDetail.setText(tr("OPPO 原生连接流程进行中 · 最近上报 ", "OPPO native connection in progress · last report ") + ago(age));
        } else if ("DISCONNECTED".equals(s.state)) {
            start = Color.rgb(239, 99, 137); end = Color.rgb(184, 54, 112);
            if (!s.autoReconnect) {
                title = tr("Apple Watch 已断开", "Apple Watch disconnected");
                heroDetail.setText(tr("自动重连已关闭 · 最近上报 ", "Auto-reconnect is off · last report ") + ago(age));
            } else if (s.attempts >= WatchGuard.MAX_ATTEMPTS) {
                title = tr("Apple Watch 已断开 · 本轮重试已用完", "Apple Watch disconnected · retries used up");
                heroDetail.setText(tr("已重试 ", "Retried ") + s.attempts
                        + tr(" 次仍未连接 · 最近上报 ", " times without success · last report ") + ago(age));
            } else {
                title = tr("已断开 · 自动重连中", "Disconnected · auto-reconnecting");
                heroDetail.setText(tr("自动重连 ", "Auto-reconnect ") + s.attempts + " / " + WatchGuard.MAX_ATTEMPTS
                        + tr(" 次 · 最近上报 ", " · last report ") + ago(age));
            }
        } else {
            title = tr("等待 OPPO 健康上报", "Waiting for OPPO Health");
            start = Color.rgb(94, 121, 151); end = Color.rgb(76, 108, 164);
            heroDetail.setText(tr("模块已连接本地 Provider · 最近上报 ", "Module connected to local provider · last report ") + ago(age));
        }
        heroStatus.setText(title);
        heroCard.setBackground(TideVisuals.hero(this, start, end));
        applyIphoneHero(s);
    }

    /** iPhone status hero, same visual language as the Apple Watch hero. */
    private void v2IphoneHero(Snapshot s) {
        iphoneHeroCard = new LinearLayout(this);
        iphoneHeroCard.setOrientation(LinearLayout.VERTICAL);
        iphoneHeroCard.setPadding(dp(24), dp(22), dp(24), dp(22));
        iphoneHeroCard.setElevation(0f);
        TextView eyebrow = textView(tr("IPHONE · OPPO 互联", "IPHONE · OPPO LINKER"), 11, Color.argb(225, 255, 255, 255), true);
        eyebrow.setLetterSpacing(0.08f);
        iphoneHeroCard.addView(eyebrow);
        iphoneHeroStatus = textView("", 28, Color.WHITE, true);
        iphoneHeroCard.addView(iphoneHeroStatus, margins(0, 12, 0, 0));
        iphoneHeroDetail = textView("", 13, Color.argb(225, 255, 255, 255), false);
        iphoneHeroDetail.setLineSpacing(0f, 1.16f);
        iphoneHeroCard.addView(iphoneHeroDetail, margins(0, 10, 0, 0));
        content.addView(iphoneHeroCard);
        applyIphoneHero(s);
    }

    private void applyIphoneHero(Snapshot s) {
        String raw = "";
        int attempts = 0;
        long time = 0L;
        try {
            JSONObject record = new JSONObject(s.iphoneLinkJson);
            raw = record.optString("state", "");
            time = record.optLong("time", 0L);
            attempts = record.optInt("attempts", 0);
        } catch (Throwable ignored) {
        }
        long now = System.currentTimeMillis();
        long age = time <= 0L ? Long.MAX_VALUE : Math.max(0L, now - time);
        String resolved = TideGuardMonitor.iphoneLinkState(!raw.isEmpty() && time > 0L, time,
                TideGuardMonitor.STATE_CONNECTED.equals(raw), now);
        String title;
        String detail;
        int start, end;
        if (TideGuardMonitor.STATE_UNKNOWN.equals(resolved)) {
            title = tr("等待 OPPO 互联上报", "Waiting for OPPO Linker");
            detail = tr("请在 LSPosed 中为 OPPO 互联启用汐渡，然后打开一次 OPPO 互联",
                    "Enable Tidecross for OPPO Linker in LSPosed, then open OPPO Linker once");
            start = dark ? Color.rgb(86, 112, 143) : Color.rgb(107, 128, 155);
            end = dark ? Color.rgb(61, 83, 113) : Color.rgb(72, 93, 125);
        } else if (TideGuardMonitor.STATE_STALE.equals(resolved)) {
            title = tr("iPhone 连接状态待确认", "iPhone connection status pending");
            detail = tr("超过 60 秒未收到 OPPO 互联上报 · 最近上报 ", "No report from OPPO Linker for over 60s · last report ")
                    + ago(age);
            start = Color.rgb(94, 121, 151); end = Color.rgb(76, 108, 164);
        } else if (TideGuardMonitor.STATE_CONNECTED.equals(resolved)) {
            title = tr("iPhone 已连接", "iPhone connected");
            detail = tr("OPPO 互联实时状态 · 最近上报 ", "Live OPPO Linker status · last report ") + ago(age);
            start = Color.rgb(8, 184, 154); end = Color.rgb(29, 107, 222);
        } else if (TideGuardMonitor.STATE_CONNECTING.equals(raw)) {
            title = tr("iPhone 正在重连…", "Reconnecting to iPhone…");
            detail = tr("OPPO 互联正在发起连接 · 第 " + Math.max(1, attempts)
                    + " 次 · 最近上报 ",
                    "OPPO Linker is reconnecting · attempt " + Math.max(1, attempts)
                            + " · last report ") + ago(age);
            start = Color.rgb(248, 159, 52); end = Color.rgb(232, 96, 71);
        } else if (TideGuardMonitor.STATE_DISCONNECTED.equals(resolved)) {
            if (s.iphoneAutoReconnect) {
                title = tr("iPhone 已断开 · 自动重连中", "iPhone disconnected · auto-reconnecting");
                detail = tr("自动重连会持续尝试 · 最近上报 ", "Auto-reconnect keeps trying · last report ")
                        + ago(age);
            } else {
                title = tr("iPhone 未连接", "iPhone not connected");
                detail = tr("自动重连已关闭 · 最近上报 ", "Auto-reconnect is off · last report ") + ago(age);
            }
            start = Color.rgb(239, 99, 137); end = Color.rgb(184, 54, 112);
        } else {
            title = tr("iPhone 未连接", "iPhone not connected");
            detail = tr("最近上报 ", "Last report ") + ago(age);
            start = Color.rgb(239, 99, 137); end = Color.rgb(184, 54, 112);
        }
        if (iphoneHeroCard != null && iphoneHeroStatus != null && iphoneHeroDetail != null) {
            iphoneHeroStatus.setText(title);
            iphoneHeroDetail.setText(detail);
            iphoneHeroCard.setBackground(TideVisuals.hero(this, start, end));
        }
        if (heroIphoneStatus != null) heroIphoneStatus.setText(title);
        if (heroIphoneDetail != null) heroIphoneDetail.setText(detail);
    }

    /** Parsed iPhone link state: CONNECTED / DISCONNECTED / STALE / UNKNOWN. */
    private String iphoneLinkState(Snapshot s, long now) {
        String state = "";
        long time = 0L;
        try {
            JSONObject record = new JSONObject(s.iphoneLinkJson);
            state = record.optString("state", "");
            time = record.optLong("time", 0L);
        } catch (Throwable ignored) {
        }
        return TideGuardMonitor.iphoneLinkState(!state.isEmpty() && time > 0L, time,
                TideGuardMonitor.STATE_CONNECTED.equals(state), now);
    }

    private String iphoneLinkLabel(Snapshot s) {
        String raw = "";
        long time = 0L;
        try {
            JSONObject record = new JSONObject(s.iphoneLinkJson);
            raw = record.optString("state", "");
            time = record.optLong("time", 0L);
        } catch (Throwable ignored) {
        }
        long now = System.currentTimeMillis();
        String state = TideGuardMonitor.iphoneLinkState(!raw.isEmpty() && time > 0L, time,
                TideGuardMonitor.STATE_CONNECTED.equals(raw), now);
        if (TideGuardMonitor.STATE_CONNECTED.equals(state)) return tr("iPhone 已连接", "iPhone connected");
        if (TideGuardMonitor.STATE_STALE.equals(state)) return tr("iPhone 连接状态待确认", "iPhone connection status pending");
        if (TideGuardMonitor.STATE_UNKNOWN.equals(state)) return tr("iPhone 连接：等待 OPPO 互联上报", "iPhone connection: waiting for OPPO Linker");
        if (TideGuardMonitor.STATE_CONNECTING.equals(raw)) return tr("iPhone 正在重连…", "Reconnecting to iPhone…");
        if (s.iphoneAutoReconnect) return tr("iPhone 已断开 · 自动重连中", "iPhone disconnected · auto-reconnecting");
        return tr("iPhone 未连接", "iPhone not connected");
    }

    private int iphoneLinkColor(Snapshot s) {
        String state = iphoneLinkState(s, System.currentTimeMillis());
        if (TideGuardMonitor.STATE_CONNECTED.equals(state)) return green;
        if (TideGuardMonitor.STATE_STALE.equals(state) || TideGuardMonitor.STATE_UNKNOWN.equals(state)) return sub;
        return orange;
    }

    /** Timestamp (ms) of the last iPhone link report, or 0 when there is none yet. */
    private long iphoneLinkReportTime(Snapshot s) {
        try {
            return new JSONObject(s.iphoneLinkJson).optLong("time", 0L);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    /** Latest heartbeat timestamp (ms) of a guard package, or 0 when it never reported. */
    private long processHeartbeat(Snapshot s, String pkg) {
        try {
            JSONObject all = new JSONObject(s.processAliveJson);
            JSONObject record = all.optJSONObject(pkg);
            return record == null ? 0L : record.optLong("time", 0L);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    /** Changes whenever a guard goes online/offline or the iPhone link state changes, so the
     *  one-second poller knows to rebuild the cards instead of only refreshing the hero. */
    private String guardSignature(Snapshot s) {
        long now = System.currentTimeMillis();
        return iphoneLinkState(s, now) + ":" + s.iphoneLinkJson + ":" + s.iphoneAutoReconnect
                + "|" + TideGuardMonitor.isOnline(processHeartbeat(s, "com.heytap.health"), now)
                + "|" + TideGuardMonitor.isOnline(processHeartbeat(s, "com.oplus.linker"), now)
                + "|" + TideGuardMonitor.isOnline(processHeartbeat(s, "com.android.incallui"), now);
    }

    private LinearLayout v2GuardCard(Snapshot s) {
        LinearLayout c = card();
        long now = System.currentTimeMillis();
        addGuardRow(c, tr("OPPO 健康 · 手表守护", "OPPO Health · watch guard"),
                processHeartbeat(s, "com.heytap.health"), now, false);
        addDivider(c);
        addGuardRow(c, tr("OPPO 互联 · 通知与 iPhone 守护", "OPPO Linker · alerts & iPhone guard"),
                processHeartbeat(s, "com.oplus.linker"), now, false);
        addDivider(c);
        addGuardRow(c, tr("电话 · 来电保护", "Phone · call guard"),
                processHeartbeat(s, "com.android.incallui"), now, true);
        TextView note = textView(tr("守护进程每 15 秒自动更新一次状态；超过 45 秒没有更新，会显示为未在线。",
                "Each guard refreshes its status every 15 seconds; shown as offline after 45 seconds without an update."), 12, sub, false);
        note.setLineSpacing(0f, 1.2f);
        c.addView(note, margins(2, 8, 2, 0));
        return c;
    }

    private void addGuardRow(LinearLayout parent, String label, long heartbeatMs, long now, boolean callGuard) {
        boolean online = TideGuardMonitor.isOnline(heartbeatMs, now);
        String value;
        int color;
        if (online) {
            value = tr("在线 · ", "Online · ") + ago(now - heartbeatMs);
            color = green;
        } else if (callGuard) {
            value = tr("来电时启动", "Starts on next call");
            color = sub;
        } else {
            value = heartbeatMs > 0L ? tr("未在线", "Offline") : tr("尚未上报", "No report yet");
            color = heartbeatMs > 0L ? orange : sub;
        }
        addInfoRow(parent, label, value, color);
    }

    private void buildNav() {
        nav.removeAllViews();
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int index = i;
            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER);
            tab.setClickable(true);
            tab.setFocusable(true);
            tab.setPadding(dp(4), dp(4), dp(4), dp(4));
            if (i == currentTab) tab.setBackground(TideVisuals.glass(this, dark, 23f, accent));
            TideVisuals.GlyphView icon = new TideVisuals.GlyphView(this, i, i == currentTab ? accent : sub);
            tab.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));
            TextView label = textView(tabLabel(i), 10.5f, i == currentTab ? accent : sub, i == currentTab);
            label.setGravity(Gravity.CENTER);
            label.setLetterSpacing(0.04f);
            tab.addView(label, margins(0, 3, 0, 0));
            tab.setOnClickListener(v -> {
                if (currentTab == index) {
                    renderCurrent(false);
                    return;
                }
                currentTab = index;
                renderCurrent(false);
            });
            nav.addView(tab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
    }

    // ------------------------------------------------------------------ events

    private boolean isExpanded(String key) {
        return expandedSections.contains(key);
    }

    private void toggleExpanded(String key) {
        if (!expandedSections.remove(key)) expandedSections.add(key);
        renderCurrent(true);
    }

    /** Long lists stay behind a compact toggle so a first-level page remains short. */
    /** Accordion row: the whole row is tappable, label on the left and a ▾/▴ indicator on the right. */
    private void addCollapseToggle(LinearLayout parent, String key, String expandText,
                                   String collapseText, int topMarginDp) {
        boolean expanded = isExpanded(key);
        String title = titleFromCollapse(expanded ? collapseText : expandText);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setFocusable(true);
        row.setPadding(dp(2), dp(10), dp(2), dp(10));
        TextView label = textView(title, 14.5f, expanded ? accent : text, true);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(label, tlp);
        TextView chevron = textView(expanded ? "▴" : "▾", 17, accent, true);
        chevron.setPadding(dp(10), 0, dp(4), 0);
        row.addView(chevron);
        row.setOnClickListener(v -> toggleExpanded(key));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(Math.max(1, topMarginDp));
        parent.addView(row, lp);
    }

    private String titleFromCollapse(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        for (String prefix : new String[]{"展开", "收起", "查看"}) {
            if (t.startsWith(prefix)) {
                t = t.substring(prefix.length()).trim();
                break;
            }
        }
        return t;
    }

    private void addEvents(LinearLayout parent, List<Event> events) {
        for (int i = 0; i < events.size(); i++) {
            Event e = events.get(i);
            if (i > 0) addDivider(parent);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(2), dp(11), dp(2), dp(11));
            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(eventColor(e));
            dot.setBackground(dotBg);
            row.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = dp(11);
            row.addView(texts, tlp);
            TextView title = textView(eventDisplayLabel(e), 14, text, true);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);
            if (!TextUtils.isEmpty(e.detail)) {
                TextView detail = textView(e.detail, 12, sub, false);
                detail.setMaxLines(2);
                detail.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(detail, margins(0, 3, 0, 0));
            }
            TextView when = textView(eventTime(e.time), 11, sub, false);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wlp.leftMargin = dp(8);
            row.addView(when, wlp);
            parent.addView(row);
        }
    }

    private int eventColor(Event e) {
        String kind = e.kind == null ? "" : e.kind;
        if (kind.equals("connected")) return green;
        if (kind.equals("disconnected")) return red;
        if (kind.equals("retry")) return orange;
        if (kind.equals("connecting")) return accent;
        if (kind.startsWith("inbound_forced")) return accent;
        if (kind.startsWith("inbound_native")) return green;
        if (kind.endsWith("_blocked")) return red;
        return sub;
    }

    private void emptyState(LinearLayout parent, String text) {
        TextView t = textView(text, 13, sub, false);
        t.setLineSpacing(0f, 1.25f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), dp(16), dp(8), dp(16));
        parent.addView(t);
    }

    private String eventTime(long time) {
        Date d = new Date(time);
        Date now = new Date();
        boolean sameDay = new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(d)
                .equals(new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(now));
        return sameDay ? clock.format(d) : dateClock.format(d);
    }

    private List<Event> events(Snapshot s, String category, int limit) {
        List<Event> result = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = s.events.length() - 1; i >= 0 && result.size() < limit; i--) {
            JSONObject o = s.events.optJSONObject(i);
            if (o == null) continue;
            Event e = new Event();
            e.time = o.optLong("time", 0L);
            if (TideHistoryPolicy.isExpired(e.time, now)) continue;
            e.category = o.optString("category", "");
            e.kind = o.optString("kind", "");
            e.label = o.optString("label", "");
            e.detail = o.optString("detail", "");
            e.forced = o.optBoolean("forced", false);
            e.label = legacyLabel(e.label);
            e.detail = legacyDetail(e.detail);
            if ("notification".equals(category)) {
                if (!"in".equals(e.category) && !"out".equals(e.category)) continue;
            } else if (category != null && category.contains("|")) {
                boolean wanted = false;
                for (String c : category.split("\\|")) if (c.equals(e.category)) wanted = true;
                if (!wanted) continue;
            } else if (category != null && !category.equals(e.category)) continue;
            result.add(e);
        }
        return result;
    }

    private List<Event> filterEvents(List<Event> all, String query, int windowDays) {
        List<Event> result = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Event e : all) {
            if (!TideHistoryPolicy.inWindow(e.time, now, windowDays)) continue;
            if (!TideHistoryPolicy.matchesQuery(eventDisplayLabel(e), e.detail, e.kind, query)) continue;
            result.add(e);
        }
        return result;
    }

    /** Shared filter bar for local histories: keyword box + trailing time-window chips. */
    private void addHistoryFilterBar(LinearLayout parent, boolean archive) {
        final boolean isArchive = archive;
        String currentQuery = archive ? archiveQuery : eventQuery;
        int currentWindow = archive ? archiveWindowDays : eventWindowDays;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.EditText input = new android.widget.EditText(this);
        input.setHint(archive ? tr("搜索标题 / 正文 / 来源", "Search title / body / source")
                : tr("搜索应用 / 结果", "Search app / result"));
        input.setText(currentQuery);
        input.setTextSize(13);
        input.setTextColor(text);
        input.setHintTextColor(sub);
        input.setSingleLine(true);
        input.setBackground(rounded(surfaceAlt, 14));
        input.setPadding(dp(12), 0, dp(12), 0);
        row.addView(input, new LinearLayout.LayoutParams(0, dp(42), 1f));
        Button apply = new Button(this);
        apply.setText(tr("筛选", "Filter"));
        apply.setTextSize(13);
        apply.setAllCaps(false);
        apply.setTextColor(accent);
        apply.setBackground(rounded(accentSoft, 14));
        apply.setPadding(dp(12), 0, dp(12), 0);
        apply.setOnClickListener(v -> {
            String q = input.getText().toString();
            if (isArchive) archiveQuery = q; else eventQuery = q;
            renderCurrent(true);
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        alp.leftMargin = dp(8);
        row.addView(apply, alp);
        parent.addView(row, fullRow(2, 10, 2, 0));
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        int[] windows = {TideHistoryPolicy.WINDOW_ALL, TideHistoryPolicy.WINDOW_DAY,
                TideHistoryPolicy.WINDOW_WEEK, TideHistoryPolicy.WINDOW_MONTH};
        for (int i = 0; i < windows.length; i++) {
            final int w = windows[i];
            Button chip = new Button(this);
            chip.setText(w == TideHistoryPolicy.WINDOW_DAY ? tr("24 小时内", "24 hours")
                    : (w == TideHistoryPolicy.WINDOW_WEEK ? tr("近 7 天", "7 days")
                    : (w == TideHistoryPolicy.WINDOW_MONTH ? tr("近 30 天", "30 days") : tr("全部", "All"))));
            chip.setTextSize(12);
            chip.setAllCaps(false);
            boolean selected = w == currentWindow;
            chip.setTextColor(selected ? accent : sub);
            chip.setBackground(rounded(selected ? accentSoft : surfaceAlt, 14));
            chip.setPadding(0, 0, 0, 0);
            chip.setOnClickListener(v -> {
                String q = input.getText().toString();
                if (isArchive) {
                    archiveQuery = q;
                    archiveWindowDays = w;
                } else {
                    eventQuery = q;
                    eventWindowDays = w;
                }
                renderCurrent(true);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            if (i > 0) lp.leftMargin = dp(6);
            chips.addView(chip, lp);
        }
        parent.addView(chips, fullRow(2, 8, 2, 0));
    }

    /** Old entries stored technical wording; show them in the same plain language without rewriting data. */
    private String legacyLabel(String label) {
        if ("调用 OPPO 原生重连".equals(label) || "重新连接 Apple Watch".equals(label)) {
            return tr("重新连接 Apple Watch", "Reconnecting Apple Watch");
        }
        if ("Apple Watch 连接断开".equals(label)) return tr("Apple Watch 连接断开", "Apple Watch disconnected");
        if ("Apple Watch 已重新连接".equals(label)) return tr("Apple Watch 已重新连接", "Apple Watch reconnected");
        if ("Apple Watch 已连接".equals(label)) return tr("Apple Watch 已连接", "Apple Watch connected");
        if ("正在连接 Apple Watch".equals(label)) return tr("正在连接 Apple Watch", "Connecting to Apple Watch");
        return label;
    }

    private String legacyDetail(String detail) {
        if (TextUtils.isEmpty(detail)) return "";
        if (!TideLang.english()) return legacyDetailZh(detail);
        if (detail.startsWith("第 ") && detail.contains(" 次自动重连")) {
            return "Reconnect attempt " + detail.replace("第 ", "").replace(" 次自动重连", "").trim();
        }
        String[][] pairs = {
                {"已放行并显示", "Allowed and shown"},
                {"按 OPPO 默认规则放行", "Allowed by OPPO default rules"},
                {"被 OPPO 默认规则拦截", "Blocked by OPPO default rules"},
                {"累计恢复 ", "Total recoveries "}
        };
        for (String[] pair : pairs) {
            if (detail.equals(pair[0])) return pair[1];
            if (detail.startsWith(pair[0])) return pair[1] + detail.substring(pair[0].length());
        }
        return detail;
    }

    private String legacyDetailZh(String detail) {
        String[][] pairs = {
                {"已绕过 OPPO 本地拦截并展示", "已放行并显示"},
                {"OPPO 原生允许", "按 OPPO 默认规则放行"},
                {"被 OPPO 拦截", "被 OPPO 默认规则拦截"},
                {"已绕过本机名单拦截并交给 OPPO 代理", "已放行，交给 OPPO 发送"},
                {"OPPO 代理已接收", "OPPO 已接收发送请求"},
                {"本机名单拦截", "被应用名单拦截"}
        };
        for (String[] pair : pairs) {
            if (detail.equals(pair[0])) return pair[1];
            if (detail.startsWith(pair[0] + " · ")) return pair[1] + detail.substring(pair[0].length());
        }
        if (detail.startsWith("第 ") && detail.contains(" 次累计原生重试")) {
            return detail.replace(" 次累计原生重试", " 次自动重连");
        }
        return detail;
    }

    // ------------------------------------------------------------------ actions

    private void setFlag(String method, boolean enabled) {
        try {
            Bundle request = new Bundle();
            request.putBoolean("enabled", enabled);
            getContentResolver().call(BRIDGE, method, null, request);
        } catch (Throwable ignored) {
        }
    }

    private void setWatchLiveEnabled(boolean enabled) {
        setFlag("set_watch_live_enabled", enabled);
    }

    private void setAppRule(String direction, String key, boolean allowed) {
        try {
            Bundle request = new Bundle();
            request.putString("direction", direction);
            request.putString("key", key);
            request.putBoolean("allowed", allowed);
            getContentResolver().call(BRIDGE, "set_allow_app", null, request);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ generic view helpers

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(9), dp(18), dp(9));
        card.setBackground(TideVisuals.glass(this, dark, 25f, 0));
        return card;
    }

    private View switchRow(String title, String description, boolean checked,
                           android.widget.CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(9), dp(2), dp(9));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = textView(title, 16, text, true);
        texts.addView(t);
        if (!TextUtils.isEmpty(description)) {
            TextView d = textView(description, 12, sub, false);
            d.setLineSpacing(0f, 1.18f);
            texts.addView(d, margins(0, 4, dp(12), 0));
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(checked);
        TideVisuals.styleSwitch(sw, dark, accent);
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void addInfoRow(LinearLayout parent, String label, String value, int valueColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(13), dp(2), dp(13));
        TextView left = textView(label, 14, sub, false);
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView right = textView(value, 14, valueColor, true);
        right.setGravity(Gravity.END);
        right.setMaxLines(3);
        right.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(right);
        parent.addView(row);
    }

    private void addDivider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(TideVisuals.alphaColor(divider, 28));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        p.leftMargin = dp(2);
        p.rightMargin = dp(2);
        parent.addView(line, p);
    }

    private void addLabel(String value) {
        TextView t = textView(value, 14, sub, true);
        t.setLetterSpacing(0.02f);
        content.addView(t, margins(20, 0, 4, 8));
    }

    private void addSpace(int dp) {
        content.addView(new Space(this), new LinearLayout.LayoutParams(1, dp(dp)));
    }

    private TextView textView(String value, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private LinearLayout.LayoutParams margins(int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = dp(left); p.topMargin = dp(top); p.rightMargin = dp(right); p.bottomMargin = dp(bottom);
        return p;
    }

    /** Full-width row parameters; required for rows that contain weighted (0dp + weight) children. */
    private LinearLayout.LayoutParams fullRow(int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = dp(left); p.topMargin = dp(top); p.rightMargin = dp(right); p.bottomMargin = dp(bottom);
        return p;
    }

    private LinearLayout.LayoutParams weighted(float weight, int left, int right) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        p.leftMargin = dp(left); p.rightMargin = dp(right);
        return p;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String ago(long millis) {
        long s = Math.max(0L, millis / 1000L);
        if (s < 2) return tr("刚刚", "just now");
        if (s < 60) return tr(s + " 秒前", s + "s ago");
        if (s < 3600) return tr((s / 60) + " 分钟前", (s / 60) + "m ago");
        return clock.format(new Date(System.currentTimeMillis() - millis));
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("tide_tab", currentTab);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_NOTIFY || pendingNotifyRequest == REQUEST_NONE) return;
        int target = pendingNotifyRequest;
        pendingNotifyRequest = REQUEST_NONE;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (target == REQUEST_LIVE) startLiveProbe();
            else postProbeNotification();
        } else {
            if (target == REQUEST_LIVE) liveDenied = true;
            else probeDenied = true;
            renderCurrent(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        handler.removeCallbacks(poller);
        handler.post(poller);
        scheduleDockRefresh();
        if (TideRootGuard.isEnabled(this) && !TideRootGuard.busy()) {
            TideRootGuard.refreshAsync(this, () -> runOnUiThread(() -> {
                if (resumed && currentTab == 3) renderCurrent(true);
            }));
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(poller);
        handler.removeCallbacks(dockRefresher);
        dockRefreshPending = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(poller);
        handler.removeCallbacks(dockRefresher);
        dockRefreshPending = false;
        if (updateDownloadCancel != null) updateDownloadCancel.set(true);
        if (updateInstallReceiver != null) {
            try { unregisterReceiver(updateInstallReceiver); } catch (Throwable ignored) {}
            updateInstallReceiver = null;
        }
        if (dockGlass != null) dockGlass.releaseSnapshot();
        super.onDestroy();
    }


    // ================================================================== v2 UI (compact, bilingual)

    private static String tr(String zh, String en) {
        return TideLang.pick(zh, en);
    }

    private String tabLabel(int index) {
        switch (index) {
            case 0: return tr("首页", "Home");
            case 1: return tr("手表", "Watch");
            case 2: return tr("iPhone", "iPhone");
            default: return tr("设置", "Settings");
        }
    }

    private void v2Section(String zh, String en) {
        addSpace(15);
        addLabel(tr(zh, en));
    }

    private void v2Header() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TideVisuals.BrandMarkView mark = new TideVisuals.BrandMarkView(this, dark);
        row.addView(mark, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(textView("汐渡", 29, text, true));
        TextView latin = textView("TIDECROSS", 9, accent, true);
        latin.setLetterSpacing(0.24f);
        titles.addView(latin, margins(1, 2, 0, 0));
        String subline;
        switch (currentTab) {
            case 0: subline = tr("设备连接与通知守护", "Device links & alerts"); break;
            case 1: subline = tr("自动重连与连接记录", "Auto-reconnect & history"); break;
            case 2: subline = tr("iPhone 连接守护与通知", "iPhone guard & notifications"); break;
            default: subline = tr("语言、外观与应用信息", "Language, appearance & app info"); break;
        }
        titles.addView(textView(subline, 12, sub, false), margins(1, 5, 0, 0));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        row.addView(titles, tlp);
        TextView badge = textView(VERSION_LABEL, 11, accent, true);
        badge.setPadding(dp(10), dp(6), dp(10), dp(6));
        badge.setBackground(TideVisuals.glass(this, dark, 16f, accent));
        badge.setClickable(true);
        badge.setOnClickListener(v -> onVersionBadgeTap());
        row.addView(badge);
        content.addView(row);
        content.addView(new Space(this), new LinearLayout.LayoutParams(1, dp(12)));
    }

    private void v2Hero(Snapshot s) {
        heroCard = new LinearLayout(this);
        heroCard.setOrientation(LinearLayout.VERTICAL);
        heroCard.setPadding(dp(24), dp(22), dp(24), dp(22));
        heroCard.setElevation(0f);
        TextView eyebrow = textView(tr("连接状态 · APPLE WATCH / iPHONE", "LINK STATUS · APPLE WATCH / iPHONE"), 11, Color.argb(225, 255, 255, 255), true);
        eyebrow.setLetterSpacing(0.08f);
        heroCard.addView(eyebrow);
        TextView watchLabel = textView(tr("APPLE WATCH · OPPO 健康", "APPLE WATCH · OPPO HEALTH"), 10.5f, Color.argb(205, 255, 255, 255), true);
        heroCard.addView(watchLabel, margins(0, 14, 0, 0));
        heroStatus = textView("", 26, Color.WHITE, true);
        heroCard.addView(heroStatus, margins(0, 6, 0, 0));
        heroDetail = textView("", 13, Color.argb(225, 255, 255, 255), false);
        heroDetail.setLineSpacing(0f, 1.16f);
        heroCard.addView(heroDetail, margins(0, 8, 0, 0));
        heroCard.addView(new Space(this), new LinearLayout.LayoutParams(1, dp(14)));
        TextView iphoneLabel = textView(tr("iPHONE · OPPO 互联", "iPHONE · OPPO LINKER"), 10.5f, Color.argb(205, 255, 255, 255), true);
        heroCard.addView(iphoneLabel);
        heroIphoneStatus = textView("", 22, Color.WHITE, true);
        heroCard.addView(heroIphoneStatus, margins(0, 6, 0, 0));
        heroIphoneDetail = textView("", 13, Color.argb(225, 255, 255, 255), false);
        heroIphoneDetail.setLineSpacing(0f, 1.16f);
        heroCard.addView(heroIphoneDetail, margins(0, 8, 0, 0));
        content.addView(heroCard);
        applyHero(s);
    }

    private LinearLayout v2Stats(Snapshot s) {
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.addView(statTile(String.valueOf(s.totalRetries), tr("重试", "Retries"), orange), weighted(1f, 0, 0));
        stats.addView(statTile(String.valueOf(s.totalRecoveries), tr("恢复", "Recovered"), green), weighted(1f, 4, 0));
        stats.addView(statTile(String.valueOf(s.totalDisconnects), tr("断开", "Drops"), red), weighted(1f, 4, 0));
        return stats;
    }

    private void v2Overview(Snapshot s) {
        v2Hero(s);

        v2Section("快捷开关", "Quick controls");
        LinearLayout quick = card();
        quick.addView(switchRow(tr("Apple Watch 断线自动重连", "Apple Watch auto-reconnect"),
                tr("断开后先等待 5 秒，再由 OPPO 健康发起重连，最多 8 次", "After a drop, wait 5s then let OPPO Health reconnect, up to 8 times"),
                s.autoReconnect, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_auto_reconnect", checked);
                    renderCurrent(true);
                }));
        addDivider(quick);
        quick.addView(switchRow(tr("iPhone 断线自动重连", "iPhone auto-reconnect"),
                tr("断开后等待 5 秒，由 OPPO 互联发起重连，并持续自动重试", "After a drop, wait 5s then let OPPO Linker reconnect and keep retrying"),
                s.iphoneAutoReconnect, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_iphone_auto_reconnect", checked);
                    renderCurrent(true);
                }));
        addDivider(quick);
        quick.addView(switchRow(tr("补充放行 iPhone 通知", "Supplemental iPhone alerts"),
                tr("只影响 iPhone → OPPO，官方开关仍优先", "iPhone → OPPO only; native settings still win"),
                s.inbound, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_notification_unlock", checked);
                    renderCurrent(true);
                }));
        addDivider(quick);
        quick.addView(switchRow(tr("iPhone 骚扰来电保护", "iPhone spam-call guard"),
                tr("复用 OPPO 电话的号码识别与骚扰拦截规则", "Uses OPPO Phone's own spam rules"),
                s.callGuardEnabled, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_call_guard_enabled", checked);
                    renderCurrent(true);
                }));
        addDivider(quick);
        quick.addView(switchRow(tr("Apple Watch 连接实况", "Watch Live Update"),
                tr("断开/恢复时显示流体云实况", "Native Live Update on drop / recovery"),
                s.watchLive, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setWatchLiveEnabled(checked);
                    renderCurrent(true);
                }));
        content.addView(quick);

        v2Section("连接统计", "Connection stats");
        content.addView(v2Stats(s));
        long nowMs = System.currentTimeMillis();
        boolean freshReport = s.updatedAt > 0L && nowMs - s.updatedAt < 120000L;
        if (s.updatedAt > 0L && !freshReport) {
            TextView stale = textView(tr("超过 2 分钟未收到上报：请打开一次汐渡，并在应用信息中允许自启动/后台运行。",
                    "No report for over 2 minutes: open Tidecross once and allow background running."), 12, orange, false);
            stale.setLineSpacing(0f, 1.2f);
            content.addView(stale, margins(4, 8, 4, 0));
        }

        v2Section("进程守护", "Process guard");
        content.addView(v2GuardCard(s));

        v2Section("最近动态", "Recent activity");
        LinearLayout recent = card();
        List<Event> watchEvents = events(s, "watch|iphone", 5);
        if (watchEvents.isEmpty()) {
            emptyState(recent, tr("暂无动态。触发一次 Apple Watch 或 iPhone 连接变化后会出现在这里。",
                    "No activity yet. Watch or iPhone connection changes will appear here."));
        } else {
            addEvents(recent, watchEvents);
        }
        content.addView(recent);
    }

    private void v2Watch(Snapshot s) {
        v2Hero(s);

        v2Section("Apple Watch 断线自动重连", "Apple Watch auto-reconnect");
        LinearLayout guard = card();
        guard.addView(switchRow(tr("断线后自动重连", "Reconnect after a drop"),
                tr("断开后先等待 5 秒，让 OPPO 尝试自行恢复；若未恢复，再由 OPPO 健康发起重连，最多 8 次。",
                        "After a drop, wait 5 seconds for OPPO to recover; if it does not, OPPO Health reconnects, up to 8 times."),
                s.autoReconnect, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_auto_reconnect", checked);
                    renderCurrent(true);
                }));
        addDivider(guard);
        LinearLayout.LayoutParams statsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statsLp.topMargin = dp(6);
        statsLp.leftMargin = dp(2);
        statsLp.rightMargin = dp(2);
        guard.addView(v2Stats(s), statsLp);
        content.addView(guard);

        v2Section("连接实况", "Live Update");
        LinearLayout live = card();
        live.addView(switchRow(tr("断开/恢复时显示实况", "Show Live Update on drop / recovery"),
                tr("显示「已断开」/「恢复中」，连上后自动收起；默认关闭。",
                        "Shows Disconnected / Recovering and clears after reconnect; off by default."),
                s.watchLive, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setWatchLiveEnabled(checked);
                    renderCurrent(true);
                }));
        if (!NativeLiveNotifications.canPostPromoted(this)) {
            addDivider(live);
            Button grant = new Button(this);
            grant.setText(tr("打开实时活动显示设置", "Open Live Update settings"));
            grant.setTextSize(13);
            grant.setTextColor(accent);
            grant.setAllCaps(false);
            grant.setBackground(rounded(accentSoft, 14));
            grant.setOnClickListener(v -> openLivePromotionSettings());
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
            glp.topMargin = dp(8);
            glp.leftMargin = dp(2);
            glp.rightMargin = dp(2);
            live.addView(grant, glp);
        }
        content.addView(live);

        v2Section("策略与记录", "Strategy & history");
        LinearLayout details = card();
        boolean expanded = isExpanded("watch_details");
        addCollapseToggle(details, "watch_details",
                expanded ? tr("收起重连策略与连接记录", "Hide reconnect strategy & history")
                        : tr("展开重连策略与连接记录", "Show reconnect strategy & history"),
                tr("收起重连策略与连接记录", "Hide reconnect strategy & history"), 4);
        if (expanded) {
            addDivider(details);
            addInfoRow(details, tr("第一次等待", "First wait"), tr("5 秒", "5 s"), text);
            addDivider(details);
            addInfoRow(details, tr("失败后等待", "Backoff"), "15 / 30 / 60 / 120 / 300 " + tr("秒", "s"), text);
            addDivider(details);
            addInfoRow(details, tr("最多尝试", "Max tries"), WatchGuard.MAX_ATTEMPTS + tr(" 次", " times"), text);
            addDivider(details);
            addInfoRow(details, tr("单次等待上限", "Per-attempt wait"), tr("约 45 秒", "~45 s"), text);
            addDivider(details);
            List<Event> watchEvents = events(s, "watch", 24);
            if (watchEvents.isEmpty()) {
                emptyState(details, tr("还没有连接记录。", "No connection history yet."));
            } else {
                addEvents(details, watchEvents);
                details.addView(textView(tr("仅显示最近 24 条；累计数字不受列表长度影响。",
                        "Showing the latest 24; totals are not limited by this list."), 12, sub, false), margins(2, 8, 2, 4));
            }
            TextView foot = textView(tr("统计口径：重试是汐渡请求 OPPO 健康重连的次数；恢复是断开后重新连上的次数（含 OPPO 自己恢复）。",
                    "Stats: retries = Tidecross requests to OPPO Health; recovered = reconnects after a drop (including OPPO's own)."), 12, sub, false);
            foot.setLineSpacing(0f, 1.25f);
            details.addView(foot, margins(2, 10, 2, 4));
        }
        content.addView(details);
    }


    private void v2Notifications(Snapshot s) {
        v2IphoneHero(s);
        v2Section("iPhone 连接守护", "iPhone connection guard");
        LinearLayout iphoneGuard = card();
        long linkTime = iphoneLinkReportTime(s);
        addInfoRow(iphoneGuard, tr("最近上报", "Last report"),
                linkTime > 0L ? ago(System.currentTimeMillis() - linkTime) : tr("尚未上报", "No report yet"), sub);
        addDivider(iphoneGuard);
        iphoneGuard.addView(switchRow(tr("iPhone 断线自动重连", "iPhone auto-reconnect"),
                tr("断开后等待 5 秒，由 OPPO 互联发起重连，并持续自动重试", "After a drop, wait 5s then let OPPO Linker reconnect and keep retrying"),
                s.iphoneAutoReconnect, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_iphone_auto_reconnect", checked);
                    renderCurrent(true);
                }));
        content.addView(iphoneGuard);

        v2Section("iPhone 连接记录", "iPhone connection history");
        LinearLayout iphoneHistory = card();
        List<Event> iphoneEvents = events(s, "iphone", 24);
        boolean iphoneHistoryExpanded = isExpanded("iphone_events");
        addCollapseToggle(iphoneHistory, "iphone_events",
                iphoneHistoryExpanded ? tr("收起连接记录", "Hide connection history")
                        : tr("展开连接记录（" + iphoneEvents.size() + " 条）",
                        "Show connection history (" + iphoneEvents.size() + ")"),
                tr("收起连接记录", "Hide connection history"), 4);
        if (iphoneHistoryExpanded) {
            addDivider(iphoneHistory);
            if (iphoneEvents.isEmpty()) {
                emptyState(iphoneHistory, tr("还没有连接记录。iPhone 断开或重连后会出现在这里。",
                        "No connection history yet. iPhone disconnects and reconnects will appear here."));
            } else {
                addEvents(iphoneHistory, iphoneEvents);
                iphoneHistory.addView(textView(tr("仅显示最近 24 条。", "Showing the latest 24."), 12, sub, false), margins(2, 8, 2, 4));
            }
        }
        content.addView(iphoneHistory);

        v2Section("通知放行", "Notification access");
        LinearLayout official = card();
        official.addView(textView(tr("OPPO → iPhone 通知由 OPPO 互联官方控制", "OPPO → iPhone notifications are controlled by OPPO Linker"),
                15, text, true), margins(2, 6, 2, 0));
        official.addView(textView(tr("汐渡不修改官方主开关与逐应用名单；下方只补充 iPhone → OPPO。",
                "Tidecross leaves the native master switch and per-app list alone; below only supplements iPhone → OPPO."), 12, sub, false), margins(2, 6, 2, 0));
        Button openLinker = new Button(this);
        openLinker.setText(tr("打开 OPPO 互联应用信息", "Open OPPO Linker app info"));
        openLinker.setTextSize(13);
        openLinker.setTextColor(accent);
        openLinker.setAllCaps(false);
        openLinker.setBackground(rounded(accentSoft, 14));
        openLinker.setOnClickListener(v -> openAppInfo("com.oplus.linker"));
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        olp.topMargin = dp(8);
        olp.leftMargin = dp(2);
        olp.rightMargin = dp(2);
        official.addView(openLinker, olp);
        content.addView(official);

        v2Section("iPhone → OPPO 补充放行", "Supplemental iPhone → OPPO");
        LinearLayout gate = card();
        gate.addView(switchRow(tr("放行 iPhone 通知", "Allow iPhone notifications"),
                tr("当 OPPO 默认规则拦截部分 iPhone 通知时，允许 OPPO 继续显示；图标与应用名称仍由 OPPO 提供。",
                        "Let OPPO display iPhone notifications its default rules would block; icons and names stay native."),
                s.inbound, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_notification_unlock", checked);
                    renderCurrent(true);
                }));
        addDivider(gate);
        gate.addView(textView(tr("累计放行 " + s.totalInboundAllowed + " · 强制放行 " + s.totalInboundForced,
                "Allowed " + s.totalInboundAllowed + " · forced " + s.totalInboundForced), 12, sub, false), margins(2, 10, 2, 2));
        addDivider(gate);
        gate.addView(switchRow(tr("只放行我勾选的应用", "Only selected apps"),
                tr("开启后，仅对下方勾选的应用补充放行；其他应用继续遵循 OPPO 互联的默认规则。",
                        "When on, only checked apps are forced; others keep OPPO's default rules."),
                s.inboundOnly, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_inbound_allowlist_only", checked);
                    renderCurrent(true);
                }));
        Map<String, Integer> observed = observedApps(s);
        for (String saved : s.inboundAllow) {
            if (!observed.containsKey(saved)) observed.put(saved, 0);
        }
        boolean appsExpanded = isExpanded("in_apps");
        addDivider(gate);
        addCollapseToggle(gate, "in_apps",
                appsExpanded ? tr("收起应用名单（" + observed.size() + " 个，已选 " + s.inboundAllow.size() + " 个）",
                        "Hide app list (" + observed.size() + " seen, " + s.inboundAllow.size() + " selected)")
                        : tr("应用名单（" + observed.size() + " 个，已选 " + s.inboundAllow.size() + " 个）",
                        "App list (" + observed.size() + " seen, " + s.inboundAllow.size() + " selected)"),
                tr("收起应用名单（" + observed.size() + " 个，已选 " + s.inboundAllow.size() + " 个）",
                        "Hide app list (" + observed.size() + " seen, " + s.inboundAllow.size() + " selected)"), 4);
        if (appsExpanded) {
            if (observed.isEmpty()) {
                emptyState(gate, tr("还没有记录到应用。收到一次通知后会出现在这里。",
                        "No apps seen yet. They will appear here after a notification arrives."));
            } else {
                for (Map.Entry<String, Integer> entry : observed.entrySet()) {
                    String rawId = entry.getKey();
                    String shownName = appDisplayName(rawId);
                    String title = shownName.equals(rawId) ? rawId : shownName + " · " + rawId;
                    String desc = entry.getValue() == 0 ? tr("已选择 · 暂无计数", "Selected · no count yet")
                            : tr("已看到 " + entry.getValue() + " 次", "Seen " + entry.getValue() + " times");
                    addDivider(gate);
                    gate.addView(switchRow(title, desc, s.inboundAllow.contains(rawId),
                            (buttonView, checked) -> {
                                if (updatingSwitch) return;
                                setAppRule("in", rawId, checked);
                                renderCurrent(true);
                            }));
                }
            }
        }
        content.addView(gate);

        v2Section("处理记录", "Processing history");
        content.addView(v2HistoryCard(s));

        v2Section("通知内容历史", "Notification content history");
        content.addView(v2ArchiveCard());

        v2Section("通知图标包", "Notification icon pack");
        content.addView(v2IconCard());
    }

    private LinearLayout v2HistoryCard(Snapshot s) {
        LinearLayout history = card();
        List<Event> all = events(s, "in", TideHistoryPolicy.MAX_ENTRIES);
        List<Event> filtered = filterEvents(all, eventQuery, eventWindowDays);
        boolean expanded = isExpanded("notif_history");
        if (all.isEmpty()) {
            emptyState(history, tr("还没有记录。只记录应用和结果，不保存通知文字。",
                    "No records yet. Only app and result are stored, never the notification text."));
            return history;
        }
        addCollapseToggle(history, "notif_history",
                expanded ? tr("收起处理记录", "Hide processing history")
                        : tr("展开处理记录（" + filtered.size() + " 条" + (filtered.size() == all.size() ? "" : " · 共 " + all.size()) + "）",
                        "Show processing history (" + filtered.size() + (filtered.size() == all.size() ? "" : " of " + all.size()) + ")"),
                tr("收起处理记录", "Hide processing history"), 4);
        if (expanded) {
            addDivider(history);
            addHistoryFilterBar(history, false);
            if (filtered.isEmpty()) {
                emptyState(history, tr("没有符合筛选条件的处理记录。", "No processing records match the filter."));
            } else {
                int show = Math.min(filtered.size(), 50);
                addEvents(history, filtered.subList(0, show));
                if (filtered.size() > show) {
                    history.addView(textView(tr("仅显示前 " + show + " 条匹配记录；可缩小关键词或时间范围。",
                            "Showing the first " + show + " matches; narrow the keyword or time range."), 12, sub, false), margins(2, 8, 2, 0));
                }
            }
            TextView note = textView(tr("仅记录时间、应用与处理结果，不含通知内容；最多保留 300 条，30 天后自动清除。",
                    "Stores only time, app and result, up to 300 entries / 30 days; no notification text."), 12, sub, false);
            note.setLineSpacing(0f, 1.2f);
            history.addView(note, margins(2, 10, 2, 4));
        }
        return history;
    }

    private LinearLayout v2ArchiveCard() {
        LinearLayout c = card();
        final boolean enabled = TideContentArchive.isEnabled(this);
        final boolean access = TideContentArchive.hasListenerAccess(this);
        final org.json.JSONArray entries = TideContentArchive.entries(this);
        c.addView(switchRow(tr("保存通知文字（仅本机）", "Save notification text (local only)"),
                tr("使用前需授予通知使用权。最多保存 300 条，30 天后自动清除；手机号、证件号、银行卡号及验证码数字会先脱敏，仅保存在本机，不上传、不导出。",
                        "Grant notification access first. Up to 300 entries / 30 days; phone, ID/bank card and OTP digits are masked first; never uploaded or exported."),
                enabled, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    if (checked && !TideContentArchive.hasListenerAccess(this)) {
                        android.widget.Toast.makeText(this, tr("请先授予通知使用权，再回来开启", "Grant notification access first, then enable this"), android.widget.Toast.LENGTH_LONG).show();
                        TideContentArchive.openListenerAccessSettings(this);
                        renderCurrent(true);
                        return;
                    }
                    if (checked) {
                        showTideDialog(tr("开启通知内容历史？", "Enable notification content history?"),
                                tr("开启后会在本机保存 OPPO 互联原生显示的 iPhone 通知文字。手机号、证件/银行卡号和验证码数字会先遮挡；最多 300 条、30 天自动清除，只保存在本机，不上传、不导出，可随时关闭或清空。",
                                        "Stores notification text natively shown by OPPO Linker on this device. Phone, ID/bank card and OTP digits are masked first; up to 300 entries, auto-cleared after 30 days; local only, no upload or export, can be disabled or cleared anytime."),
                                tr("取消", "Cancel"), () -> renderCurrent(true), tr("开启", "Enable"), () -> {
                                    TideContentArchive.setEnabled(this, true);
                                    renderCurrent(true);
                                });
                        return;
                    }
                    TideContentArchive.setEnabled(this, false);
                    try {
                        NotificationManager nm = getSystemService(NotificationManager.class);
                        if (nm != null) nm.cancel(ARCHIVE_TEST_ID);
                    } catch (Throwable ignored) {
                    }
                    renderCurrent(true);
                }));
        addDivider(c);
        c.addView(textView(tr("通知使用权：", "Notification access: ") + (access ? tr("已授权", "granted") : tr("未授权", "not granted"))
                + " · " + tr("已保存 " + entries.length() + " / 300 条", entries.length() + " / 300 saved"), 12, sub, false), margins(2, 8, 2, 0));
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button accessButton = new Button(this);
        accessButton.setText(tr("打开通知使用权设置", "Notification access"));
        accessButton.setTextSize(13);
        accessButton.setTextColor(text);
        accessButton.setAllCaps(false);
        accessButton.setBackground(rounded(surfaceAlt, 15));
        accessButton.setOnClickListener(v -> TideContentArchive.openListenerAccessSettings(this));
        actions.addView(accessButton, new LinearLayout.LayoutParams(0, dp(42), 1f));
        if (developerMode) {
            Button testButton = new Button(this);
            testButton.setText(tr("发送本地测试", "Send local test"));
            testButton.setTextSize(13);
            testButton.setTextColor(text);
            testButton.setAllCaps(false);
            testButton.setBackground(rounded(surfaceAlt, 15));
            testButton.setEnabled(enabled && access);
            testButton.setAlpha(enabled && access ? 1f : 0.45f);
            testButton.setOnClickListener(v -> postArchiveTestNotification());
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            rp.leftMargin = dp(6);
            actions.addView(testButton, rp);
        }
        c.addView(actions, fullRow(2, 12, 2, 2));

        if (entries.length() == 0) {
            TextView empty = textView(enabled
                            ? tr("还没有保存到通知文字。收到通知后会出现在这里。", "Nothing saved yet. Notifications will appear here.")
                            : tr("开启后可以在这里筛选与清空保存的通知文字。", "Enable it to filter and clear saved notification text here."),
                    12, sub, false);
            empty.setLineSpacing(0f, 1.2f);
            c.addView(empty, margins(2, 10, 2, 4));
            return c;
        }
        addDivider(c);
        boolean archiveExpanded = isExpanded("archive_entries");
        addCollapseToggle(c, "archive_entries",
                archiveExpanded ? tr("收起已保存的通知文字", "Hide saved notification text")
                        : tr("查看已保存的通知文字（" + entries.length() + " 条）", "Show saved notification text (" + entries.length() + ")"),
                tr("收起已保存的通知文字", "Hide saved notification text"), 6);
        if (archiveExpanded) {
            addHistoryFilterBar(c, true);
            long now = System.currentTimeMillis();
            List<JSONObject> matched = new ArrayList<>();
            for (int i = entries.length() - 1; i >= 0; i--) {
                JSONObject item = entries.optJSONObject(i);
                if (item == null) continue;
                if (!TideHistoryPolicy.inWindow(item.optLong("time", 0L), now, archiveWindowDays)) continue;
                if (!TideHistoryPolicy.matchesQuery(item.optString("title", ""), item.optString("text", ""),
                        item.optString("source", ""), archiveQuery)) continue;
                matched.add(item);
            }
            if (matched.isEmpty()) {
                emptyState(c, tr("没有符合筛选条件的通知记录。", "No notification records match the filter."));
            } else {
                int show = Math.min(matched.size(), 50);
                for (int i = 0; i < show; i++) {
                    JSONObject item = matched.get(i);
                    TextView title = textView(item.optString("title", tr("(无标题)", "(No title)")), 14, text, true);
                    title.setMaxLines(2);
                    title.setEllipsize(TextUtils.TruncateAt.END);
                    c.addView(title, margins(2, 10, 2, 0));
                    String bodyText = item.optString("text", "");
                    if (!TextUtils.isEmpty(bodyText)) {
                        TextView body = textView(bodyText, 12, sub, false);
                        body.setMaxLines(3);
                        body.setEllipsize(TextUtils.TruncateAt.END);
                        body.setLineSpacing(0f, 1.18f);
                        c.addView(body, margins(2, 4, 2, 0));
                    }
                    String source = item.optString("source", "");
                    String meta = dateClock.format(new Date(item.optLong("time", 0L)))
                            + (item.optBoolean("masked", false) ? tr(" · 已遮挡", " · masked") : "")
                            + ("test".equals(source) ? tr(" · 本地测试", " · local test")
                            : ("iphone".equals(source) ? tr(" · 收到的", " · received") : ""));
                    c.addView(textView(meta, 11, sub, false), margins(2, 4, 2, 0));
                }
                if (matched.size() > show) {
                    c.addView(textView(tr("仅显示前 " + show + " 条匹配记录；可缩小关键词或时间范围，或清空全部。",
                            "Showing the first " + show + " matches; narrow the keyword/time range or clear all."), 11, sub, false), margins(2, 8, 2, 0));
                } else if (entries.length() != matched.size()) {
                    c.addView(textView(tr("当前匹配 " + matched.size() + " / 共 " + entries.length() + " 条。",
                            matched.size() + " of " + entries.length() + " records match."), 11, sub, false), margins(2, 8, 2, 0));
                }
            }
        }
        Button clear = new Button(this);
        clear.setText(tr("清空通知内容历史", "Clear notification content history"));
        clear.setTextSize(14);
        clear.setTextColor(red);
        clear.setAllCaps(false);
        clear.setBackground(rounded(redSoft, 16));
        clear.setOnClickListener(v -> confirmClearArchive());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        clp.topMargin = dp(10);
        c.addView(clear, clp);
        return c;
    }

    private LinearLayout v2IconCard() {
        LinearLayout c = card();
        final boolean enabled = TideIconPack.isEnabled(this);
        final int count = TideIconPack.count(this);
        c.addView(switchRow(tr("使用自定义图标", "Use custom icons"),
                tr("只替换通知大图标；未匹配的应用继续使用原生图标。",
                        "Replaces only the notification large icon; unmatched apps keep native icons."),
                enabled, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    TideIconPack.setEnabled(this, checked);
                    renderCurrent(true);
                }));
        addDivider(c);
        c.addView(textView(count == 0 ? tr("当前未导入图标包。", "No icon pack imported.")
                : tr("已导入 " + count + " 个图标。", count + " icons imported."), 12, sub, false), margins(2, 8, 2, 0));
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button importButton = new Button(this);
        importButton.setText(tr("导入图标包（ZIP）", "Import icon pack (ZIP)"));
        importButton.setTextSize(14);
        importButton.setTextColor(accent);
        importButton.setAllCaps(false);
        importButton.setBackground(rounded(accentSoft, 15));
        importButton.setOnClickListener(v -> pickIconPack());
        Button clearButton = new Button(this);
        clearButton.setText(tr("清除图标包", "Clear icon pack"));
        clearButton.setTextSize(14);
        clearButton.setTextColor(count > 0 ? red : sub);
        clearButton.setAllCaps(false);
        clearButton.setBackground(rounded(count > 0 ? redSoft : surfaceAlt, 15));
        clearButton.setEnabled(count > 0);
        clearButton.setAlpha(count > 0 ? 1f : 0.5f);
        clearButton.setOnClickListener(v -> confirmClearIconPack());
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        ilp.rightMargin = dp(4);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        clp.leftMargin = dp(4);
        actions.addView(importButton, ilp);
        actions.addView(clearButton, clp);
        c.addView(actions, fullRow(2, 12, 2, 4));
        boolean helpExpanded = isExpanded("icon_help");
        addCollapseToggle(c, "icon_help",
                helpExpanded ? tr("收起图标包说明", "Hide icon pack help") : tr("图标包说明", "Icon pack help"),
                tr("收起图标包说明", "Hide icon pack help"), 6);
        if (helpExpanded) {
            TextView hint = textView(tr("ZIP 内的图片文件名使用 iPhone 应用的 Bundle ID（例如 com.tencent.xin.png），支持 PNG/JPG/WebP；图标只保存在本机。",
                    "Name images inside the ZIP with the iPhone app's Bundle ID (for example com.tencent.xin.png); PNG/JPG/WebP are supported. Icons stay on this device."), 12, sub, false);
            hint.setLineSpacing(0f, 1.2f);
            c.addView(hint, margins(2, 8, 2, 0));
            List<String> ids = TideIconPack.listIds(this);
            if (!ids.isEmpty()) {
                StringBuilder imported = new StringBuilder();
                for (int i = 0; i < ids.size() && i < 16; i++) {
                    if (i > 0) imported.append(", ");
                    imported.append(ids.get(i));
                }
                if (ids.size() > 16) imported.append(" …");
                c.addView(textView(imported.toString(), 12, sub, false), margins(2, 6, 2, 0));
            }
        }
        return c;
    }


    private LinearLayout v2RootGuardCard() {
        LinearLayout c = card();
        boolean enabled = TideRootGuard.isEnabled(this);
        long now = System.currentTimeMillis();
        String status;
        int color;
        if (!enabled) {
            status = tr("未开启", "Off");
            color = sub;
        } else if (TideRootGuard.busy() || !TideRootGuard.checked()) {
            status = tr("检查中…", "Checking…");
            color = sub;
        } else if (TideRootGuard.rootDenied()) {
            status = tr("root 不可用", "Root unavailable");
            color = orange;
        } else if (TideRootGuard.running()) {
            status = tr("运行中", "Running") + " · PID " + TideRootGuard.pid();
            color = green;
        } else {
            status = tr("未运行", "Not running");
            color = orange;
        }
        addInfoRow(c, tr("运行状态", "Status"), status, color);
        addDivider(c);
        long checkedAt = TideRootGuard.lastCheckAt();
        addInfoRow(c, tr("最近检查", "Last check"),
                checkedAt > 0L ? ago(Math.max(0L, now - checkedAt)) : tr("尚未检查", "Not yet"), sub);
        addDivider(c);
        c.addView(switchRow(tr("Root 守护", "Root guard"),
                tr("首次开启需授权 root；每分钟轻量检查，进程消失或 5 分钟没有状态更新时重新拉起。",
                        "Root access is requested on first enable; a light once-a-minute check restarts a missing process or one with no status update for 5 minutes."),
                enabled, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    if (checked) {
                        updatingSwitch = true;
                        buttonView.setChecked(false);
                        updatingSwitch = false;
                        showTideDialog(tr("开启 Root 守护？", "Enable root guard?"),
                                tr("开启后，Root 守护会在 OPPO 健康或 OPPO 互联进程消失、或模块超过 5 分钟没有状态更新时，用 root 重新拉起或强停并重启对应进程。通话中会延后，不会重启手机、切换蓝牙或清除数据。\n\n守护脚本每分钟检查一次，不持有唤醒锁，也不常驻 Java 进程。",
                                        "When enabled, root restarts OPPO Health or OPPO Linker if the process disappears or its module status has not updated for 5 minutes. It defers during calls and never reboots, toggles Bluetooth or clears data.\n\nThe script checks once a minute, holds no wake lock and runs no Java daemon."),
                                tr("开启", "Enable"), () -> {
                                    TideRootGuard.enableAsync(this, () -> runOnUiThread(() -> {
                                        if (TideRootGuard.rootDenied()) {
                                            android.widget.Toast.makeText(this,
                                                    tr("root 授权失败，无法启动守护", "Root permission was not granted; guard not started"),
                                                    android.widget.Toast.LENGTH_LONG).show();
                                        }
                                        if (resumed) renderCurrent(true);
                                    }));
                                });
                    } else {
                        TideRootGuard.disableAsync(this, () -> runOnUiThread(() -> {
                            if (TideRootGuard.rootDenied()) {
                                android.widget.Toast.makeText(this,
                                        tr("未能停止：root 不可用", "Could not stop: root unavailable"),
                                        android.widget.Toast.LENGTH_LONG).show();
                            }
                            if (resumed) renderCurrent(true);
                        }));
                    }
                }));
        addDivider(c);
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button check = new Button(this);
        check.setText(tr("检查状态", "Check status"));
        check.setTextSize(13);
        check.setTextColor(accent);
        check.setAllCaps(false);
        check.setBackground(rounded(accentSoft, 15));
        check.setOnClickListener(v -> {
            if (!TideRootGuard.isEnabled(this)) {
                android.widget.Toast.makeText(this, tr("请先开启 Root 守护", "Enable the root guard first"),
                        android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            TideRootGuard.refreshAsync(this, () -> runOnUiThread(() -> {
                if (resumed) renderCurrent(true);
            }));
        });
        Button log = new Button(this);
        log.setText(tr("查看日志", "View log"));
        log.setTextSize(13);
        log.setTextColor(text);
        log.setAllCaps(false);
        log.setBackground(rounded(surfaceAlt, 15));
        log.setOnClickListener(v -> {
            if (!TideRootGuard.isEnabled(this)) {
                android.widget.Toast.makeText(this, tr("请先开启 Root 守护", "Enable the root guard first"),
                        android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            showRootGuardLog();
        });
        LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        checkLp.rightMargin = dp(4);
        actions.addView(check, checkLp);
        LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        logLp.leftMargin = dp(4);
        actions.addView(log, logLp);
        c.addView(actions, margins(2, 10, 2, 0));
        TextView note = textView(tr("只检测并恢复 OPPO 健康 / OPPO 互联；每分钟仅检查进程和状态更新，不持有唤醒锁。",
                "Only monitors and restarts OPPO Health / OPPO Linker; each minute checks process and status freshness only, with no wake lock."), 12, sub, false);
        note.setLineSpacing(0f, 1.2f);
        c.addView(note, margins(2, 8, 2, 0));
        return c;
    }

    private void showRootGuardLog() {
        TideRootGuard.readLogAsync(this, 80, logText -> runOnUiThread(() -> {
            LinearLayout box = dialogShell();
            box.addView(textView(tr("Root 守护日志", "Root guard log"), 20, text, true));
            TextView body = textView(logText == null || logText.isEmpty() ? tr("暂无日志", "No log yet") : logText,
                    11, sub, false);
            body.setTypeface(Typeface.MONOSPACE);
            body.setLineSpacing(0f, 1.1f);
            ScrollView scroll = new ScrollView(this);
            scroll.addView(body);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(280));
            slp.topMargin = dp(12);
            box.addView(scroll, slp);
            showTideDialogView(box, null, null, tr("关闭", "Close"), null);
        }));
    }

    private void v2Settings(Snapshot s) {
        v2Section("运行检查", "Run check");
        content.addView(v2HealthCard(s));

        v2Section("Root 守护", "Root guard");
        content.addView(v2RootGuardCard());

        v2Section("语言与外观", "Language & appearance");
        content.addView(v2AppearanceCard());

        v2Section("iPhone 来电保护", "iPhone call guard");
        content.addView(v2CallGuardCard(s));

        v2Section("应用名称", "App names");
        content.addView(v2AppNamesCard());

        boolean more = isExpanded("settings_more");
        addSpace(15);
        LinearLayout toggle = card();
        addCollapseToggle(toggle, "settings_more",
                more ? tr("收起更新、教程与关于", "Hide updates, guides & about")
                        : tr("更新、教程与关于", "Updates, guides & about"),
                tr("收起更新、教程与关于", "Hide updates, guides & about"), 4);
        content.addView(toggle);
        if (!more) return;

        v2Section("本机记录", "On-device records");
        LinearLayout data = card();
        addInfoRow(data, tr("最近记录", "Recent entries"), s.events.length() + " / " + TideHistoryPolicy.MAX_ENTRIES + tr(" 条", " entries"), text);
        addDivider(data);
        addInfoRow(data, tr("自动重连累计", "Auto-reconnects"), s.totalRetries + tr(" 次", ""), text);
        addDivider(data);
        addInfoRow(data, tr("已处理通知累计", "Notifications handled"), String.valueOf(s.totalInboundAllowed) + tr(" 条", ""), text);
        addDivider(data);
        Button reset = new Button(this);
        reset.setText(tr("清空记录和计数", "Clear records and counts"));
        reset.setTextSize(14);
        reset.setTextColor(red);
        reset.setAllCaps(false);
        reset.setBackground(rounded(redSoft, 16));
        reset.setOnClickListener(v -> confirmReset());
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        rp.topMargin = dp(10);
        rp.leftMargin = dp(2);
        rp.rightMargin = dp(2);
        data.addView(reset, rp);
        content.addView(data);

        v2Section("检查更新", "Check for updates");
        content.addView(v2UpdateCard());

        v2Section("应用信息", "App info");
        LinearLayout info = card();
        addInfoRow(info, tr("应用", "App"), "Tidecross", text);
        addDivider(info);
        addInfoRow(info, tr("版本", "Version"), VERSION_LABEL + " · build " + BUILD_NUMBER, text);
        addDivider(info);
        addInfoRow(info, tr("包名", "Package"), getPackageName(), text);
        addDivider(info);
        addInfoRow(info, "LSPosed: OPPO Health", "com.heytap.health", text);
        addDivider(info);
        addInfoRow(info, "LSPosed: OPPO Linker", "com.oplus.linker", text);
        addDivider(info);
        addInfoRow(info, tr("来电保护：电话", "Call guard: Phone"), "com.android.incallui", text);
        Button env = new Button(this);
        env.setText(tr("查看环境信息（反馈用）", "Show environment info"));
        env.setTextSize(13);
        env.setTextColor(accent);
        env.setAllCaps(false);
        env.setBackground(rounded(accentSoft, 15));
        env.setOnClickListener(v -> showEnvironmentInfo(s));
        LinearLayout.LayoutParams envLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        envLp.topMargin = dp(10);
        envLp.leftMargin = dp(2);
        envLp.rightMargin = dp(2);
        info.addView(env, envLp);
        content.addView(info);

        v2Section("教程与支持", "Guides & support");
        LinearLayout links = card();
        Button usage = new Button(this);
        usage.setText(tr("使用教程", "Usage guide"));
        usage.setTextSize(14);
        usage.setTextColor(accent);
        usage.setAllCaps(false);
        usage.setBackground(rounded(accentSoft, 15));
        usage.setOnClickListener(v -> startActivity(new Intent(this, GuideActivity.class)
                .putExtra(GuideActivity.EXTRA_SECTION, "usage")));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        ulp.leftMargin = dp(2);
        ulp.rightMargin = dp(2);
        links.addView(usage, ulp);
        Button keep = new Button(this);
        keep.setText(tr("保活教程", "Background guide"));
        keep.setTextSize(14);
        keep.setTextColor(text);
        keep.setAllCaps(false);
        keep.setBackground(rounded(surfaceAlt, 15));
        keep.setOnClickListener(v -> startActivity(new Intent(this, GuideActivity.class)
                .putExtra(GuideActivity.EXTRA_SECTION, "keepalive")));
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        klp.topMargin = dp(8);
        klp.leftMargin = dp(2);
        klp.rightMargin = dp(2);
        links.addView(keep, klp);
        Button github = new Button(this);
        github.setText("GitHub");
        github.setTextSize(14);
        github.setTextColor(accent);
        github.setAllCaps(false);
        github.setBackground(rounded(accentSoft, 15));
        github.setOnClickListener(v -> openExternalUrl(GITHUB_URL));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        glp.topMargin = dp(8);
        glp.leftMargin = dp(2);
        glp.rightMargin = dp(2);
        links.addView(github, glp);
        Button sponsor = new Button(this);
        sponsor.setText(tr("支持作者", "Support the author"));
        sponsor.setTextSize(14);
        sponsor.setTextColor(text);
        sponsor.setAllCaps(false);
        sponsor.setBackground(rounded(surfaceAlt, 15));
        sponsor.setOnClickListener(v -> showSupportDialog());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        slp.topMargin = dp(8);
        slp.leftMargin = dp(2);
        slp.rightMargin = dp(2);
        links.addView(sponsor, slp);
        content.addView(links);

    }

    private LinearLayout v2HealthCard(Snapshot s) {
        LinearLayout c = card();
        final boolean fresh = isGuardFresh(s);
        addCheckRow(c, tr("手表守护", "Watch guard"), fresh ? tr("正在工作", "Working") : tr("未收到状态", "No status"),
                fresh ? green : orange, fresh ? null : tr("打开 OPPO 健康", "Open OPPO Health"), () -> {
                    try {
                        Intent launch = getPackageManager().getLaunchIntentForPackage("com.heytap.health");
                        if (launch != null) startActivity(launch);
                    } catch (Throwable ignored) {
                    }
                });
        addDivider(c);
        final boolean notifyAllowed = !notificationPermissionMissing();
        addCheckRow(c, tr("通知权限", "Notifications"), notifyAllowed ? tr("已允许", "Allowed") : tr("未允许", "Not allowed"),
                notifyAllowed ? green : orange, notifyAllowed ? null : tr("去设置", "Settings"),
                notifyAllowed ? null : () -> openSelfNotificationSettings());
        addDivider(c);
        final boolean liveCapable = NativeLiveNotifications.isPlatformCapable();
        final boolean liveAllowed = liveCapable && NativeLiveNotifications.canPostPromoted(this);
        addCheckRow(c, tr("连接实况显示权限", "Live Update permission"),
                !liveCapable ? tr("当前系统不支持", "Not supported") : (liveAllowed ? tr("已允许", "Allowed") : tr("未允许", "Not allowed")),
                !liveCapable ? sub : (liveAllowed ? green : orange),
                liveCapable && !liveAllowed ? tr("去开启", "Enable") : null, () -> {
                    if (!NativeLiveNotifications.openPromotionSettings(this)) {
                        android.widget.Toast.makeText(this,
                                tr("系统没有可用的设置入口，请在应用通知设置里手动允许", "No settings entry available; allow it manually in app notification settings"),
                                android.widget.Toast.LENGTH_LONG).show();
                    }
                });
        addDivider(c);
        final boolean archiveEnabled = TideContentArchive.isEnabled(this);
        final boolean archiveAccess = TideContentArchive.hasListenerAccess(this);
        addCheckRow(c, tr("通知内容历史", "Content history"),
                !archiveEnabled ? tr("未开启（可选）", "Off (optional)") : (archiveAccess ? tr("已授权", "Granted") : tr("未授权", "Not granted")),
                !archiveEnabled ? sub : (archiveAccess ? green : orange),
                archiveEnabled && !archiveAccess ? tr("去授权", "Grant") : null,
                archiveEnabled && !archiveAccess ? () -> TideContentArchive.openListenerAccessSettings(this) : null);
        addDivider(c);
        v2HookRows(c, s);
        if (!fresh) {
            addDivider(c);
            TextView hint = textView(tr("还没收到手表状态：请在 LSPosed 中为 OPPO 健康启用汐渡，然后打开一次 OPPO 健康。",
                    "No watch status yet: enable Tidecross for OPPO Health in LSPosed, then open OPPO Health once."), 12, orange, false);
            hint.setLineSpacing(0f, 1.2f);
            c.addView(hint, margins(2, 8, 2, 4));
        }
        return c;
    }

    private void v2HookRows(LinearLayout parent, Snapshot s) {
        parent.addView(textView(tr("模块适配（仅支持已验证的版本）", "Module compatibility (verified versions only)"), 12, sub, true), margins(2, 8, 2, 2));
        for (int i = 0; i < HOOK_PACKAGES.length; i++) {
            JSONObject record = s.hookStatus == null ? null : s.hookStatus.optJSONObject(HOOK_PACKAGES[i]);
            String label = i == 0 ? tr("OPPO 健康", "OPPO Health") : (i == 1 ? tr("OPPO 互联", "OPPO Linker") : tr("电话", "Phone"));
            String line;
            int color;
            if (record == null) {
                line = label + " · " + tr("等待上报", "waiting for report");
                color = sub;
            } else {
                String gate = record.optString("gate_status", "");
                String shown = record.optString("installed_version", "");
                if (shown.isEmpty()) shown = tr("未知版本", "unknown");
                String verified = record.optString("verified_version", "");
                int ok = record.optInt("installed", 0);
                int miss = record.optInt("missed", 0);
                if (HookVersionGate.STATUS_VERIFIED.equals(gate)) {
                    if (ok > 0 && miss == 0) {
                        line = label + " " + shown + " · " + tr("已适配（" + ok + " 项）", "adapted (" + ok + ")");
                        color = green;
                    } else if (ok > 0) {
                        line = label + " " + shown + " · " + tr("部分命中（已装 " + ok + " / 未命中 " + miss + "）", "partial (" + ok + " installed / " + miss + " missed)");
                        color = orange;
                    } else {
                        line = label + " " + shown + " · " + tr("适配失败（" + miss + " 项），请反馈版本信息", "adaptation failed (" + miss + "), please report the version info");
                        color = orange;
                    }
                } else if (HookVersionGate.STATUS_UNTESTED.equals(gate)) {
                    line = label + " " + shown + " · " + tr("版本未验证（仅支持 " + verified + "），未启用模块功能", "untested version (supported: " + verified + "); module features skipped");
                    color = orange;
                } else if (HookVersionGate.STATUS_MISSING.equals(gate)) {
                    line = label + " · " + tr("读不到版本，未安装 Hook", "version unavailable, hooks skipped");
                    color = orange;
                } else {
                    line = label + " " + shown + " · " + tr("未适配", "not supported");
                    color = orange;
                }
            }
            TextView row = textView(line, 12, color, false);
            row.setLineSpacing(0f, 1.15f);
            parent.addView(row, margins(2, 4, 2, 4));
        }
    }

    private LinearLayout v2AppearanceCard() {
        LinearLayout c = card();
        c.addView(textView(tr("语言", "Language"), 14, text, true), margins(2, 6, 2, 0));
        final String langPref = TideLang.languagePref(this);
        String[] lkeys = {TideLang.SYSTEM, TideLang.ZH, TideLang.EN};
        String[] llabels = {tr("跟随系统", "System"), "简体中文", "English"};
        LinearLayout lrow = new LinearLayout(this);
        lrow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < lkeys.length; i++) {
            final String key = lkeys[i];
            boolean selected = key.equals(langPref);
            Button button = new Button(this);
            button.setText(llabels[i]);
            button.setTextSize(13);
            button.setTextColor(selected ? accent : text);
            button.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            button.setAllCaps(false);
            button.setBackground(rounded(selected ? accentSoft : surfaceAlt, 15));
            button.setOnClickListener(v -> {
                if (key.equals(TideLang.languagePref(this))) return;
                TideLang.setLanguage(this, key);
                recreate();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (i > 0) lp.leftMargin = dp(6);
            lrow.addView(button, lp);
        }
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(8);
        llp.leftMargin = dp(2);
        llp.rightMargin = dp(2);
        c.addView(lrow, llp);
        addDivider(c);
        c.addView(textView(tr("主题", "Theme"), 14, text, false), margins(2, 9, 2, 0));
        String mode = TideVisuals.themeMode(this);
        String[] keys = {TideVisuals.THEME_SYSTEM, TideVisuals.THEME_LIGHT, TideVisuals.THEME_DARK};
        String[] labels = {tr("跟随系统", "System"), tr("浅色", "Light"), tr("深色", "Dark")};
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i];
            boolean selected = key.equals(mode);
            Button button = new Button(this);
            button.setText(labels[i]);
            button.setTextSize(13);
            button.setTextColor(selected ? accent : text);
            button.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            button.setAllCaps(false);
            button.setBackground(rounded(selected ? accentSoft : surfaceAlt, 15));
            button.setOnClickListener(v -> {
                if (key.equals(TideVisuals.themeMode(this))) return;
                getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                        .putString(TideVisuals.PREF_THEME, key).apply();
                recreate();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (i > 0) lp.leftMargin = dp(6);
            row.addView(button, lp);
        }
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(8);
        rowLp.leftMargin = dp(2);
        rowLp.rightMargin = dp(2);
        c.addView(row, rowLp);
        addDivider(c);
        c.addView(switchRow(tr("减少模糊效果（更省电）", "Reduce blur (saves power)"),
                tr("关闭底部栏实时模糊与背景模糊，保留玻璃配色；立即生效。",
                        "Turns off live dock and backdrop blur while keeping glass colors; applies immediately."),
                reduceEffects, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                            .putBoolean(PREF_REDUCE_EFFECTS, checked).apply();
                    recreate();
                }));
        return c;
    }

    private LinearLayout v2CallGuardCard(Snapshot s) {
        LinearLayout c = card();
        c.addView(switchRow(tr("自动挂断 iPhone 骚扰来电", "Auto-reject iPhone spam calls"),
                tr("复用 OPPO 电话的号码标记与骚扰拦截规则；只对 iPhone 来电生效，不新建号码库、不上传号码。",
                        "Reuses OPPO Phone's caller-ID labels and spam rules; iPhone calls only; no number database, no upload."),
                s.callGuardEnabled, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    if (!checked) {
                        setFlag("set_call_guard_enabled", false);
                        renderCurrent(true);
                        return;
                    }
                    showTideDialog(tr("开启自动挂断？", "Enable auto-reject?"),
                            tr("iPhone 来电若被 OPPO 标记为诈骗、骚扰、广告推销或房产中介，并命中系统骚扰拦截规则，会直接自动挂断。\n\n需要「电话」(com.android.incallui) 在 LSPosed 作用域内，且系统「电话 → 骚扰拦截」里的号码识别和对应拦截类型已开启。iPhone 来电没有 SIM 槽位时按 SIM 1 的规则判断。\n\n普通 SIM 来电仍由 OPPO 自己处理。",
                                    "iPhone calls labeled by OPPO as fraud, spam, telemarketing or real-estate and matching the enabled system blocking categories are rejected automatically.\n\nRequires Phone (com.android.incallui) in LSPosed scope, with caller ID and the matching blocking categories enabled in Phone → Harassment blocking. Calls without a SIM slot use SIM 1 rules.\n\nOrdinary SIM calls are still handled by OPPO."),
                            tr("取消", "Cancel"), () -> renderCurrent(true), tr("开启", "Enable"), () -> {
                                setFlag("set_call_guard_enabled", true);
                                renderCurrent(true);
                            });
                }));
        addDivider(c);
        c.addView(textView(s.callGuardEnabled
                        ? tr("当前已开启。若没有自动挂断，请检查 LSPosed 的「电话」作用域与系统骚扰拦截设置。",
                        "Enabled. If calls are not rejected, check the Phone LSPosed scope and system blocking settings.")
                        : tr("当前未开启；普通 SIM 来电、联系人和白名单号码不受影响。",
                        "Off. Ordinary SIM calls, contacts and whitelisted numbers are unaffected."),
                12, s.callGuardEnabled ? green : sub, false), margins(2, 8, 2, 6));
        return c;
    }

    private LinearLayout v2AppNamesCard() {
        LinearLayout c = card();
        final boolean enabled = TideAppNames.isOnlineLookupEnabled(this);
        c.addView(switchRow(tr("联网补全应用名称", "Online app-name lookup"),
                tr("只把缺少名称的 iPhone 应用 Bundle ID 发给 Apple 公共接口；不发送通知文字、号码、账号或设备标识。",
                        "Sends only missing iPhone app Bundle IDs to Apple's public lookup; no notification text, numbers, accounts or device identifiers."),
                enabled, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    TideAppNames.setOnlineLookupEnabled(this, checked);
                    renderCurrent(true);
                }));
        addDivider(c);
        String state = enabled
                ? tr("本机已缓存 " + TideAppNames.cachedCount(this) + " 个应用名称；OPPO 名称优先，查不到则显示原始标识。",
                TideAppNames.cachedCount(this) + " app names cached; OPPO names win, missing ones show the raw ID.")
                : tr("已关闭，不再发起新查询；已缓存名称仍会显示。", "Off; no new lookups. Cached names still show.");
        c.addView(textView(state, 12, sub, false), margins(2, 8, 2, 6));
        return c;
    }

    private LinearLayout v2UpdateCard() {
        LinearLayout c = card();
        addInfoRow(c, tr("当前版本", "Current version"), VERSION_LABEL + " · build " + BUILD_NUMBER, text);
        addDivider(c);
        c.addView(textView(tr("仅在你主动检查时访问 GitHub 官方发布接口。发现新版本后，可在应用内下载并校验签名，再交由系统确认安装；也可打开发布页手动下载。不会自动检查或静默安装。",
                "Queries the official GitHub Release API only when tapped. When newer, you can download in-app (signature verified, then handed to the system installer with your confirmation) or open the Release page. Never a silent install."), 12, sub, false), margins(2, 8, 2, 0));
        String state;
        int stateColor = sub;
        if (updateCheckInFlight) {
            state = tr("正在检查最新版本…", "Checking for updates…");
        } else if (updateResult == null) {
            state = tr("尚未检查。", "Not checked yet.");
        } else if (!updateResult.ok) {
            state = updateResult.message;
            stateColor = orange;
        } else if (updateResult.available) {
            state = tr("发现新版本 " + updateResult.tag + "，可下载更新。", "New version " + updateResult.tag + " available to download.");
            stateColor = accent;
        } else {
            state = tr("无需更新：当前版本 " + VERSION_LABEL + "，GitHub 最新发布 " + updateResult.tag + "。",
                    "Up to date: current " + VERSION_LABEL + ", GitHub latest " + updateResult.tag + ". ");
            stateColor = green;
        }
        c.addView(textView(state, 12, stateColor, false), margins(2, 8, 2, 0));

        Button check = new Button(this);
        check.setText(updateCheckInFlight ? tr("正在检查…", "Checking…") : tr("检查更新", "Check for updates"));
        check.setTextSize(14);
        check.setTextColor(accent);
        check.setAllCaps(false);
        check.setBackground(rounded(accentSoft, 16));
        check.setEnabled(!updateCheckInFlight && !updateDownloadInFlight);
        check.setAlpha(updateCheckInFlight || updateDownloadInFlight ? 0.6f : 1f);
        check.setOnClickListener(v -> checkForUpdates());
        LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        checkLp.topMargin = dp(10);
        checkLp.leftMargin = dp(2);
        checkLp.rightMargin = dp(2);
        c.addView(check, checkLp);

        boolean hasAsset = updateResult != null && updateResult.ok && !updateResult.assetUrl.isEmpty();
        boolean downloadable = updateResult != null && updateResult.ok && updateResult.available && hasAsset;
        boolean devTest = developerMode && updateResult != null && updateResult.ok && hasAsset;

        if (downloadable || devTest) {
            if (hasAsset) {
                addDivider(c);
                c.addView(switchRow(tr("国内镜像优先", "Prefer domestic mirror"),
                        tr("下载时优先尝试国内镜像，无法连接时自动回退到 GitHub 官方；镜像仅转发公开安装包。",
                                "Try domestic mirrors first; fall back to GitHub official. Mirrors are third-party forwarding of the public APK only."),
                        updateMirrorFirst, (buttonView, checked) -> {
                            if (updatingSwitch) return;
                            updateMirrorFirst = checked;
                            getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                                    .putBoolean("update_mirror_first", checked).apply();
                            renderCurrent(true);
                        }));
                String assetInfo = tr("安装包：" + updateResult.assetName, "Package: " + updateResult.assetName)
                        + (updateResult.assetSize > 0 ? " · " + (updateResult.assetSize / 1024L) + " KB" : "");
                c.addView(textView(assetInfo, 12, sub, false), margins(2, 8, 2, 0));
            }

            if (updateDownloadInFlight) {
                updateProgressText = textView(updateProgressLabel(), 12, accent, true);
                c.addView(updateProgressText, margins(2, 10, 2, 0));
                Button cancelBtn = new Button(this);
                cancelBtn.setText(tr("取消下载", "Cancel download"));
                cancelBtn.setTextSize(14);
                cancelBtn.setTextColor(text);
                cancelBtn.setAllCaps(false);
                cancelBtn.setBackground(rounded(surfaceAlt, 16));
                cancelBtn.setOnClickListener(v -> cancelUpdateDownload());
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
                clp.topMargin = dp(8);
                clp.leftMargin = dp(2);
                clp.rightMargin = dp(2);
                c.addView(cancelBtn, clp);
            } else if (!updateDownloadedPath.isEmpty() && updateDownloadError.isEmpty()) {
                String done = tr("下载完成 · 版本 " + updateDownloadedVersionName + "（" + updateDownloadedVersionCode + "）· 签名与当前应用一致 · SHA-256 "
                                + updateDownloadedSha256.substring(0, Math.min(16, updateDownloadedSha256.length())) + "…",
                        "Downloaded · version " + updateDownloadedVersionName + " (" + updateDownloadedVersionCode + ") · signature matches the installed app · SHA-256 "
                                + updateDownloadedSha256.substring(0, Math.min(16, updateDownloadedSha256.length())) + "…");
                TextView okView = textView(done, 12, green, false);
                okView.setLineSpacing(0f, 1.2f);
                c.addView(okView, margins(2, 10, 2, 0));
                if (updateDownloadedVersionCode > BUILD_NUMBER) {
                    Button install = new Button(this);
                    install.setText(tr("安装更新", "Install update"));
                    install.setTextSize(14);
                    install.setTextColor(Color.WHITE);
                    install.setTypeface(Typeface.DEFAULT_BOLD);
                    install.setAllCaps(false);
                    install.setBackground(TideVisuals.accentButton(this,
                            dark ? Color.rgb(35, 156, 235) : Color.rgb(19, 122, 219),
                            dark ? Color.rgb(74, 112, 236) : Color.rgb(22, 87, 190), 16f));
                    install.setOnClickListener(v -> installDownloadedUpdate());
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
                    ilp.topMargin = dp(10);
                    ilp.leftMargin = dp(2);
                    ilp.rightMargin = dp(2);
                    c.addView(install, ilp);
                } else {
                    c.addView(textView(tr("开发测试：下载与签名校验通过；该发布版本不高于当前版本，不提供安装。",
                            "Developer test: download and signature verification passed; this release is not newer, so installing is skipped."), 12, orange, false), margins(2, 8, 2, 0));
                    Button again = new Button(this);
                    again.setText(tr("重新下载测试", "Download again (test)"));
                    again.setTextSize(14);
                    again.setTextColor(accent);
                    again.setAllCaps(false);
                    again.setBackground(rounded(accentSoft, 16));
                    again.setOnClickListener(v -> startUpdateDownload(true));
                    LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
                    alp.topMargin = dp(10);
                    alp.leftMargin = dp(2);
                    alp.rightMargin = dp(2);
                    c.addView(again, alp);
                }
            } else {
                if (!updateDownloadError.isEmpty()) {
                    TextView err = textView(updateDownloadError, 12, orange, false);
                    err.setLineSpacing(0f, 1.2f);
                    c.addView(err, margins(2, 10, 2, 0));
                }
                Button download = new Button(this);
                download.setText(downloadable ? tr("下载更新（国内镜像优先）", "Download update (mirror first)")
                        : tr("测试下载最新发布 APK", "Test download latest release APK"));
                download.setTextSize(14);
                download.setTextColor(accent);
                download.setAllCaps(false);
                download.setBackground(rounded(accentSoft, 16));
                download.setOnClickListener(v -> startUpdateDownload(!downloadable));
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
                dlp.topMargin = dp(10);
                dlp.leftMargin = dp(2);
                dlp.rightMargin = dp(2);
                c.addView(download, dlp);
            }
        }

        if (!updateCheckInFlight && !updateDownloadInFlight && updateResult != null && (!updateResult.ok || updateResult.available)) {
            final String target = updateResult.ok && updateResult.available
                    ? updateResult.htmlUrl : TideUpdateChecker.RELEASES_PAGE;
            Button releases = new Button(this);
            releases.setText(tr("打开发布页", "Open Release page"));
            releases.setTextSize(14);
            releases.setTextColor(text);
            releases.setAllCaps(false);
            releases.setBackground(rounded(surfaceAlt, 16));
            releases.setOnClickListener(v -> openExternalUrl(target));
            LinearLayout.LayoutParams releasesLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
            releasesLp.topMargin = dp(8);
            releasesLp.leftMargin = dp(2);
            releasesLp.rightMargin = dp(2);
            c.addView(releases, releasesLp);
        }
        return c;
    }

    private String updateProgressLabel() {
        if (updateDownloadedPercent >= 0) {
            return tr("正在下载… " + updateDownloadedPercent + "%（" + (updateDownloadedBytes / 1024L) + " / "
                            + (updateDownloadedTotal / 1024L) + " KB）",
                    "Downloading… " + updateDownloadedPercent + "% (" + (updateDownloadedBytes / 1024L) + " / "
                            + (updateDownloadedTotal / 1024L) + " KB)");
        }
        return tr("正在下载… " + (updateDownloadedBytes / 1024L) + " KB", "Downloading… " + (updateDownloadedBytes / 1024L) + " KB");
    }

    private void registerUpdateInstallReceiver() {
        updateInstallReceiver = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || !TideUpdateInstaller.ACTION_RESULT.equals(intent.getAction())) return;
                int status = intent.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS,
                        android.content.pm.PackageInstaller.STATUS_FAILURE);
                if (status == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm != null) {
                        try {
                            startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Throwable ignored) {
                        }
                    }
                } else if (status == android.content.pm.PackageInstaller.STATUS_SUCCESS) {
                    android.widget.Toast.makeText(context, tr("更新已安装", "Update installed"), android.widget.Toast.LENGTH_LONG).show();
                } else {
                    String msg = intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE);
                    android.widget.Toast.makeText(context,
                            tr("安装未完成", "Install not completed") + (msg == null ? "" : " · " + msg),
                            android.widget.Toast.LENGTH_LONG).show();
                }
            }
        };
        try {
            registerReceiver(updateInstallReceiver, new android.content.IntentFilter(TideUpdateInstaller.ACTION_RESULT),
                    Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable ignored) {
        }
    }

    private void startUpdateDownload(final boolean testMode) {
        if (updateDownloadInFlight || updateResult == null || !updateResult.ok) return;
        if (!testMode && !updateResult.available) return;
        if (updateResult.assetUrl == null || updateResult.assetUrl.isEmpty()) {
            updateDownloadError = tr("该发布没有可下载的 APK 资产，请打开发布页。",
                    "This release has no downloadable APK asset; open the Release page.");
            renderCurrent(true);
            return;
        }
        updateDownloadInFlight = true;
        updateDownloadError = "";
        updateDownloadedPath = "";
        updateDownloadedSha256 = "";
        updateDownloadedBytes = 0L;
        updateDownloadedTotal = 0L;
        updateDownloadedPercent = -1;
        final java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean(false);
        updateDownloadCancel = cancel;
        renderCurrent(true);
        final boolean preferMirror = updateMirrorFirst;
        final String assetUrl = updateResult.assetUrl;
        final String assetName = updateResult.assetName;
        Thread worker = new Thread(() -> {
            try {
                TideUpdateDownloader.Result res = TideUpdateDownloader.download(getApplicationContext(),
                        assetUrl, assetName, preferMirror,
                        (done, total, source) -> runOnUiThread(() -> {
                            updateDownloadedBytes = done;
                            updateDownloadedTotal = total;
                            updateDownloadedPercent = total > 0L ? (int) Math.min(100L, done * 100L / total) : -1;
                            if (!updateDownloadInFlight) return;
                            if (updateProgressText != null) updateProgressText.setText(updateProgressLabel());
                        }), cancel);
                runOnUiThread(() -> {
                    updateDownloadInFlight = false;
                    updateDownloadedPath = res.file.getAbsolutePath();
                    updateDownloadedSha256 = res.sha256;
                    updateDownloadedVersionCode = res.versionCode;
                    updateDownloadedVersionName = res.versionName;
                    updateDownloadedSource = res.source;
                    if (!isFinishing() && !isDestroyed()) renderCurrent(true);
                });
            } catch (Throwable error) {
                runOnUiThread(() -> {
                    updateDownloadInFlight = false;
                    String msg = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
                    updateDownloadError = cancel.get() ? tr("已取消下载。", "Download cancelled.")
                            : tr("下载或校验失败：", "Download or verification failed: ") + msg;
                    if (!isFinishing() && !isDestroyed()) renderCurrent(true);
                });
            }
        }, "TidecrossUpdateDownload");
        worker.setDaemon(true);
        worker.start();
    }

    private void cancelUpdateDownload() {
        if (updateDownloadCancel != null) updateDownloadCancel.set(true);
    }

    private void installDownloadedUpdate() {
        if (updateDownloadedPath == null || updateDownloadedPath.isEmpty()) return;
        java.io.File apk = new java.io.File(updateDownloadedPath);
        if (!apk.isFile()) {
            updateDownloadError = tr("安装文件不存在，请重新下载。", "Update file missing; download again.");
            renderCurrent(true);
            return;
        }
        if (updateDownloadedVersionCode <= BUILD_NUMBER) {
            updateDownloadError = tr("下载的 APK 版本不高于当前版本，不执行安装。",
                    "Downloaded APK is not newer than the current version; install skipped.");
            renderCurrent(true);
            return;
        }
        if (!TideUpdateInstaller.canInstall(this)) {
            showTideDialog(tr("需要允许安装更新", "Allow installing updates"),
                    tr("请在系统设置中允许汐渡安装未知应用，返回后再次点按“安装更新”。",
                            "Allow Tidecross to install unknown apps in system settings, then come back and tap Install update again."),
                    tr("去设置", "Open settings"), () -> TideUpdateInstaller.openPermissionSettings(this));
            return;
        }
        try {
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(this, 0,
                    new Intent(TideUpdateInstaller.ACTION_RESULT).setPackage(getPackageName()),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_MUTABLE);
            TideUpdateInstaller.install(this, apk, pi);
            android.widget.Toast.makeText(this, tr("已提交系统安装，请在系统弹窗中确认。",
                    "Submitted to the system installer; confirm in the system dialog."), android.widget.Toast.LENGTH_LONG).show();
        } catch (Throwable error) {
            updateDownloadError = tr("无法启动安装：", "Cannot start installer: ")
                    + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
            renderCurrent(true);
        }
    }



    // ------------------------------------------------------------------ unified glass dialogs

    private LinearLayout dialogShell() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(20), dp(22), dp(16));
        box.setBackground(rounded(dark ? Color.rgb(24, 36, 54) : Color.rgb(250, 252, 255), 25));
        return box;
    }

    private Button dialogButton(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setPadding(dp(16), 0, dp(16), 0);
        if (primary) {
            b.setTextColor(Color.WHITE);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setBackground(TideVisuals.accentButton(this,
                    dark ? Color.rgb(35, 156, 235) : Color.rgb(19, 122, 219),
                    dark ? Color.rgb(74, 112, 236) : Color.rgb(22, 87, 190), 16f));
        } else {
            b.setTextColor(text_col());
            b.setBackground(rounded(surfaceAlt, 16));
        }
        return b;
    }

    private int text_col() {
        return text;
    }

    private void showTideDialogView(LinearLayout box, String negative, Runnable onNegative) {
        showTideDialogView(box, negative, onNegative, null, null);
    }

    private void showTideDialogView(LinearLayout box, String negative, Runnable onNegative,
                                    String positive, Runnable onPositive) {
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(14);
        final AlertDialog[] holder = new AlertDialog[1];
        if (negative != null) {
            Button nb = dialogButton(negative, false);
            nb.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (onNegative != null) onNegative.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
            lp.rightMargin = dp(8);
            buttons.addView(nb, lp);
        }
        if (positive != null) {
            Button pb = dialogButton(positive, true);
            pb.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (onPositive != null) onPositive.run();
            });
            buttons.addView(pb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)));
        }
        box.addView(buttons, blp);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(box).create();
        holder[0] = dialog;
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int w = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
            dialog.getWindow().setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private void showTideDialog(String title, CharSequence message,
                                String negative, Runnable onNegative, String positive, Runnable onPositive) {
        LinearLayout box = dialogShell();
        box.addView(textView(title, 20, text, true));
        if (message != null && message.length() > 0) {
            TextView body = textView(message.toString(), 14, sub, false);
            body.setLineSpacing(0f, 1.25f);
            box.addView(body, margins(0, 10, 0, 0));
        }
        showTideDialogView(box, negative, onNegative, positive, onPositive);
    }

    private void showTideDialog(String title, CharSequence message, String positive, Runnable onPositive) {
        showTideDialog(title, message, tr("取消", "Cancel"), null, positive, onPositive);
    }

    // ------------------------------------------------------------------ data classes

    private static final class Event {
        long time;
        String category, kind, label, detail;
        boolean forced;
    }

    private static final class Snapshot {
        String state = "UNKNOWN";
        String reason = "";
        long stateChangedAt, lastConnectedAt, updatedAt, retryDispatched;
        int attempts;
        boolean autoReconnect = true, inbound, watchLive, callGuardEnabled;
        boolean iphoneAutoReconnect = true;
        boolean inboundOnly;
        Set<String> inboundAllow = new HashSet<>();
        long totalRetries, totalInboundAllowed, totalInboundForced, totalRecoveries, totalDisconnects;
        long revision;
        JSONArray events = new JSONArray();
        JSONObject hookStatus = new JSONObject();
        String processAliveJson = "{}";
        String iphoneLinkJson = "";

        static Snapshot from(Bundle b) {
            Snapshot s = new Snapshot();
            s.state = b.getString("state", "UNKNOWN");
            s.reason = b.getString("reason", "");
            s.stateChangedAt = b.getLong("state_changed_at", 0L);
            s.lastConnectedAt = b.getLong("last_connected_at", 0L);
            s.updatedAt = b.getLong("updated_at", 0L);
            s.retryDispatched = b.getLong("retry_dispatched", 0L);
            s.attempts = b.getInt("attempts", 0);
            s.autoReconnect = b.getBoolean("auto_reconnect", true);
            s.iphoneAutoReconnect = b.getBoolean("iphone_auto_reconnect", true);
            s.watchLive = b.getBoolean("watch_live_enabled", false);
            s.callGuardEnabled = b.getBoolean("call_guard_enabled", false);
            s.inbound = b.getBoolean("notification_unlock", false);
            s.inboundOnly = b.getBoolean("inbound_allowlist_only", false);
            ArrayList<String> inAllow = b.getStringArrayList("inbound_allow");
            if (inAllow != null) s.inboundAllow.addAll(inAllow);
            s.totalRetries = b.getLong("total_retries", 0L);
            s.totalInboundAllowed = b.getLong("total_inbound_allowed", 0L);
            s.totalInboundForced = b.getLong("total_inbound_forced", 0L);
            s.totalRecoveries = b.getLong("total_recoveries", 0L);
            s.totalDisconnects = b.getLong("total_disconnects", 0L);
            s.revision = b.getLong("events_revision", 0L);
            try {
                s.events = new JSONArray(b.getString("events_json", "[]"));
            } catch (Throwable ignored) {
                s.events = new JSONArray();
            }
            try {
                s.hookStatus = new JSONObject(b.getString("hook_status_json", "{}"));
            } catch (Throwable ignored) {
                s.hookStatus = new JSONObject();
            }
            s.processAliveJson = b.getString("process_alive_json", "{}");
            if (s.processAliveJson == null) s.processAliveJson = "{}";
            s.iphoneLinkJson = b.getString("iphone_link_json", "");
            if (s.iphoneLinkJson == null) s.iphoneLinkJson = "";
            return s;
        }
    }
}
