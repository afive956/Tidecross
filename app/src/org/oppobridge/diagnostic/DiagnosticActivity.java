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
    private static final String VERSION_LABEL = "v1.2.2";
    private static final int BUILD_NUMBER = 32;
    private static final Uri BRIDGE = Uri.parse("content://" + BridgeProvider.AUTHORITY);
    private static final String[] TAB_NAMES = {"概览", "手表", "通知", "设置"};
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
    private static final String OUTBOUND_LABEL_PREFIX = "本机通知 → iPhone：";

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
    private boolean shownAuto, shownIn, shownOut;
    private boolean shownAllowBoth, shownInOnly, shownOutOnly;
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

    private LinearLayout heroCard;
    private TextView heroStatus;
    private TextView heroDetail;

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
                        || s.autoReconnect != shownAuto || s.inbound != shownIn || s.outbound != shownOut
                        || s.allowBoth != shownAllowBoth || s.inboundOnly != shownInOnly || s.outboundOnly != shownOutOnly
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
                        || isGuardFresh(s) != shownHookFresh) {
                    renderCurrent(true);
                } else {
                    applyHero(s);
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
        dark = TideVisuals.resolveDark(this);
        SharedPreferences uiPrefs = getSharedPreferences(UI_PREFS, MODE_PRIVATE);
        developerMode = uiPrefs.getBoolean(PREF_DEVELOPER, false);
        reduceEffects = uiPrefs.getBoolean(PREF_REDUCE_EFFECTS, false);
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
        try {
            new AlertDialog.Builder(this)
                    .setTitle("欢迎使用汐渡")
                    .setMessage("• 短信、在 OPPO 上接听 iPhone 电话和通话录音由 OPPO 自带功能完成，汐渡不重复这些功能。\n"
                            + "• 汐渡可以帮你守护 Apple Watch 连接、管理 iPhone 与 OPPO 的通知，并在需要时保存本机通知文字。\n"
                            + "• 通知内容历史默认关闭，只保存在本机并自动遮挡敏感数字，随时可关闭或清空。")
                    .setPositiveButton("知道了", null)
                    .setNeutralButton("使用教程", (dialog, which) ->
                            startActivity(new Intent(this, GuideActivity.class)
                                    .putExtra(GuideActivity.EXTRA_SECTION, "usage")))
                    .setOnDismissListener(dialog -> ui.edit().putBoolean(PREF_ONBOARDING, true).apply())
                    .show();
        } catch (Throwable ignored) {
        }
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
        heroCard = null;
        heroStatus = null;
        heroDetail = null;
        Snapshot s = readSnapshot();
        if (s == null) s = new Snapshot();
        shownTab = currentTab;
        shownRevision = s.revision;
        shownState = s.state;
        shownAuto = s.autoReconnect;
        shownIn = s.inbound;
        shownOut = s.outbound;
        shownAllowBoth = s.allowBoth;
        shownInOnly = s.inboundOnly;
        shownOutOnly = s.outboundOnly;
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

        addHeader();
        switch (currentTab) {
            case 0: buildOverview(s); break;
            case 1: buildWatch(s); break;
            case 2: buildNotifications(s); break;
            default: buildSettings(s); break;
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
                    developerMode ? "测试与诊断开关已显示" : "测试与诊断开关已隐藏",
                    android.widget.Toast.LENGTH_SHORT).show();
            renderCurrent(true);
        }
    }

    // ------------------------------------------------------------------ overview

    private void buildOverview(Snapshot s) {
        addHero(s);

        addSpace(22);
        addLabel("通知处理");
        LinearLayout bridgeRow = new LinearLayout(this);
        bridgeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        left.rightMargin = dp(6);
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        right.leftMargin = dp(6);
        bridgeRow.addView(miniBridge("iPhone → OPPO", s.inbound, s.totalInboundAllowed, s.totalInboundForced, accent, false), left);
        bridgeRow.addView(miniBridge("OPPO → iPhone", s.outbound, s.totalOutboundAllowed, s.totalOutboundForced, orange, true), right);
        content.addView(bridgeRow);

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
        List<Event> events = events(s, null, 5);
        if (events.isEmpty()) emptyState(recent, "暂无动态。触发一次 Apple Watch 连接变化或通知，就会记录在这里。");
        else addEvents(recent, events);
        content.addView(recent);
    }

    private LinearLayout miniBridge(String title, boolean enabled, long allowed, long forced, int tint, boolean outbound) {
        LinearLayout c = card();
        c.setPadding(dp(15), dp(15), dp(15), dp(15));
        TextView name = textView(title, 13, tint, true);
        c.addView(name);
        TextView value = textView(enabled ? (outbound ? "仅选定应用" : "全部普通通知") : "按 OPPO 默认规则", 19, text, true);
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
        boolean both = s.allowBoth;
        LinearLayout notice = new LinearLayout(this);
        notice.setOrientation(LinearLayout.HORIZONTAL);
        notice.setGravity(Gravity.CENTER_VERTICAL);
        notice.setBackground(TideVisuals.glass(this, dark, 20f, both ? green : orange));
        notice.setPadding(dp(16), dp(15), dp(16), dp(15));
        TextView warning = textView(both ? "✓" : "!", 18, both ? green : orange, true);
        warning.setIncludeFontPadding(true);
        notice.addView(warning);
        String noticeString = both
                ? "双向同时运行实验已开启（仅测试）：请留意重复通知；OPPO 互联内部通知始终被排除。"
                : "两个通知方向默认只能开一个；打开一个会自动关闭另一个，避免通知来回重复。";
        int noticeColor = both ? green : (dark ? Color.rgb(255, 211, 149) : Color.rgb(127, 78, 18));
        TextView noticeText = textView(noticeString, 13, noticeColor, false);
        // Keep the font's vertical padding here: with the tighter shared style a wrapped
        // two-line notice loses the lower half of its last line on this font fallback.
        noticeText.setIncludeFontPadding(true);
        noticeText.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = dp(10);
        notice.addView(noticeText, nlp);
        content.addView(notice);

        addSpace(14);
        if (developerMode) {
            LinearLayout bothCard = card();
            bothCard.addView(switchRow("高级实验：允许双向同时运行",
                    "仅测试用途；开启后可以同时启用两个方向。",
                    s.allowBoth, (buttonView, checked) -> {
                        if (updatingSwitch) return;
                        setFlag("set_allow_bidirectional", checked);
                        renderCurrent(true);
                    }));
            content.addView(bothCard);
        }

        addSpace(18);
        addLabel("接收 iPhone 通知");
        content.addView(notificationCard(
                s.inbound,
                "iphone",
                "打开后，被 OPPO 拦截的 iPhone 通知可由 OPPO 自己显示；图标和名称仍由 OPPO 提供。",
                s.totalInboundAllowed, s.totalInboundForced,
                (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_notification_unlock", checked);
                    renderCurrent(true);
                }));
        addSpace(12);
        content.addView(policyCard(s, true));

        addSpace(20);
        addLabel("发送 OPPO 通知到 iPhone");
        content.addView(notificationCard(
                s.outbound,
                "outbound",
                "打开后，本机通知会交给 OPPO 互联发往 iPhone；是否显示仍由 OPPO 和 iPhone 决定。",
                s.totalOutboundAllowed, s.totalOutboundForced,
                (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_outbound_unlock", checked);
                    renderCurrent(true);
                }));
        addSpace(12);
        content.addView(policyCard(s, false));

        addSpace(20);
        addLabel("处理记录");
        LinearLayout history = card();
        List<Event> events = events(s, "notification", 30);
        if (events.isEmpty()) {
            emptyState(history, "还没有记录。收到或处理一条通知后会出现在这里；只记录应用和结果，不保存通知文字。");
        } else {
            boolean expanded = isExpanded("notif_history");
            addCollapseToggle(history, "notif_history",
                    expanded ? "收起处理记录" : "展开处理记录（" + events.size() + " 条）",
                    "收起处理记录", 6);
            if (expanded) {
                addDivider(history);
                addEvents(history, events);
            }
        }
        content.addView(history);

        TextView privacy = textView("处理记录只保存时间、应用和结果，最多 120 条，不含通知文字。", 12, sub, false);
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
                    imported.append(appDisplayWithId(ids.get(i), true));
                }
                if (ids.size() > 16) imported.append(" 等");
                TextView importedView = textView(imported.toString(), 11, sub, false);
                importedView.setLineSpacing(0f, 1.2f);
                c.addView(importedView, margins(2, 8, 2, 0));
            }
            Map<String, Integer> observed = observedApps(s, true);
            if (!observed.isEmpty()) {
                StringBuilder sb = new StringBuilder("最近看到的 iPhone 应用：");
                int i = 0;
                for (String id : observed.keySet()) {
                    if (i >= 8) {
                        sb.append(" 等");
                        break;
                    }
                    if (i > 0) sb.append("、");
                    sb.append(appDisplayWithId(id, true));
                    i++;
                }
                TextView idsView = textView(sb.toString(), 11, sub, false);
                idsView.setLineSpacing(0f, 1.2f);
                c.addView(idsView, margins(2, 8, 2, 0));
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
            android.widget.Toast.makeText(this, "无法打开文件选择器", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmClearIconPack() {
        new AlertDialog.Builder(this)
                .setTitle("清除图标包？")
                .setMessage("清除后，iPhone 通知图标会恢复为 OPPO 原生图标；不影响其他设置或通知内容历史。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清除", (dialog, which) -> {
                    TideIconPack.clear(this);
                    android.widget.Toast.makeText(this, "已清除图标包", android.widget.Toast.LENGTH_SHORT).show();
                    renderCurrent(true);
                })
                .show();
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
                    message = "无法读取所选文件";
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
                message = "导入失败：无法读取 ZIP 文件";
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
                "默认关闭。先授予通知使用权再打开；最多保存 80 条 / 7 天，手机号、证件/银行卡号和验证码数字会先遮挡；仅本机、不上传、不导出。",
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
                                .setMessage("开启后会在本机保存收到的通知文字，以及实际允许发出的通知文字。手机号、证件/银行卡号和验证码数字会先遮挡；最多 80 条、7 天自动清除，只保存在本机，不上传、不导出，可随时关闭或清空。")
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
        c.addView(actions);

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
                int start = Math.max(0, entries.length() - 20);
                for (int i = entries.length() - 1; i >= start; i--) {
                    JSONObject item = entries.optJSONObject(i);
                    if (item == null) continue;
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
                            : ("out".equals(source) ? " · 发出的" : ("iphone".equals(source) ? " · 收到的" : "")));
                    c.addView(textView(meta, 11, sub, false), margins(2, 4, 2, 0));
                }
                if (entries.length() > 20) {
                    c.addView(textView("仅显示最近 20 条；其余仍在本机归档中，可一键清空全部。", 11, sub, false), margins(2, 9, 2, 0));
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
        new AlertDialog.Builder(this)
                .setTitle("清空通知内容历史？")
                .setMessage("只清除这里保存的通知文字，不改变处理记录、开关、名单或系统通知。清空后无法恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (dialog, which) -> {
                    TideContentArchive.clear(this);
                    try {
                        NotificationManager nm = getSystemService(NotificationManager.class);
                        if (nm != null) nm.cancel(ARCHIVE_TEST_ID);
                    } catch (Throwable ignored) {
                    }
                    renderCurrent(true);
                }).show();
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
        String title = "iphone".equals(kind) ? "放行 iPhone 通知" : "放行本机通知到 iPhone";
        c.addView(switchRow(title, enabled ? "已开启 · 按下方规则处理" : "已关闭 · 使用 OPPO 默认规则", enabled, listener));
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

    /** Per-direction selective policy. Observed identifiers come only from metadata history. */
    private LinearLayout policyCard(Snapshot s, boolean inbound) {
        LinearLayout c = card();
        boolean only = inbound ? s.inboundOnly : s.outboundOnly;
        Set<String> allow = inbound ? s.inboundAllow : s.outboundAllow;
        String title = "只放行我勾选的应用";
        createSwitchRow(c, title,
                "关闭：所有普通应用都按上面的开关处理。打开：只强制放行下面勾选的应用，其它应用按 OPPO 默认规则。",
                only, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag(inbound ? "set_inbound_allowlist_only" : "set_outbound_allowlist_only", checked);
                    renderCurrent(true);
                });
        TextView stateLine = textView(only
                ? "已开启：只有清单里勾选的应用会被强制放行；已选 " + allow.size() + " 个。"
                : "当前对所有普通应用生效。先勾选应用，再打开这个开关，就会按名单放行。", 12, only ? accent : sub, false);
        stateLine.setLineSpacing(0f, 1.2f);
        c.addView(stateLine, margins(2, 6, 2, 8));
        Map<String, Integer> observed = observedApps(s, inbound);
        // Keep selected IDs manageable even after history was cleared or their events aged out.
        for (String saved : allow) {
            if (!observed.containsKey(saved)) observed.put(saved, 0);
        }
        if (observed.isEmpty()) {
            emptyState(c, "还没有记录到应用。打开上面的通知开关，收到一次通知后这里会出现应用名称和标识。");
        } else {
            String sectionKey = inbound ? "allow_in" : "allow_out";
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
                String shownName = appDisplayName(rawId, inbound);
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
                    setAppRule(inbound ? "in" : "out", entry.getKey(), checked);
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

    private Map<String, Integer> observedApps(Snapshot s, boolean inbound) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        String prefix = inbound ? INBOUND_LABEL_PREFIX : OUTBOUND_LABEL_PREFIX;
        List<Event> source = events(s, inbound ? "in" : "out", 120);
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
        if (!fresh) {
            addDivider(c);
            TextView hint = textView("还没收到手表状态：请确认 LSPosed 已启用汐渡并勾选 OPPO 健康，然后打开一次 OPPO 健康。",
                    12, orange, false);
            hint.setLineSpacing(0f, 1.2f);
            c.addView(hint, margins(2, 11, 2, 4));
        }
        return c;
    }

    private void addCheckRow(LinearLayout parent, String title, String state, int stateColor,
                             String action, Runnable onAction) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(1), dp(11), dp(1), dp(11));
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
            android.widget.Toast.makeText(this, "无法打开系统通知设置", android.widget.Toast.LENGTH_SHORT).show();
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
            android.widget.Toast.makeText(this, "无法打开应用信息", android.widget.Toast.LENGTH_SHORT).show();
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
        if ("CONNECTED".equals(state)) return "已连接";
        if ("DISCONNECTED".equals(state)) return "已断开";
        if ("CONNECTING".equals(state)) return "连接中";
        return "尚未连接";
    }

    private String environmentInfo(Snapshot s) {
        boolean capable = NativeLiveNotifications.isPlatformCapable();
        boolean allowed = capable && NativeLiveNotifications.canPostPromoted(this);
        boolean archiveEnabled = TideContentArchive.isEnabled(this);
        StringBuilder b = new StringBuilder();
        b.append("汐渡 ").append(VERSION_LABEL).append("（build ").append(BUILD_NUMBER).append("）\n");
        b.append("设备：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        b.append("系统：Android ").append(Build.VERSION.RELEASE)
                .append("（API ").append(Build.VERSION.SDK_INT).append("）\n");
        b.append("系统版本：").append(Build.DISPLAY).append('\n');
        b.append("OPPO 健康：").append(installedVersion("com.heytap.health")).append('\n');
        b.append("OPPO 互联：").append(installedVersion("com.oplus.linker")).append('\n');
        b.append("LSPosed 守护上报：").append(isGuardFresh(s) ? "正常" : "未收到").append('\n');
        b.append("手表状态：").append(friendlyState(s.state)).append('\n');
        b.append("自动重连：").append(s.autoReconnect ? "开" : "关").append('\n');
        b.append("接收 iPhone 通知：").append(s.inbound ? "开" : "关").append('\n');
        b.append("发送 OPPO 通知到 iPhone：").append(s.outbound ? "开" : "关").append('\n');
        b.append("iPhone 骚扰来电自动挂断：").append(s.callGuardEnabled ? "开" : "关").append('\n');
        b.append("实时活动：").append(!capable ? "系统不支持"
                : (allowed ? "支持 · 已允许" : "支持 · 未允许")).append('\n');
        b.append("通知内容历史：").append(!archiveEnabled ? "未开启"
                : "已开启 · 通知使用权" + (TideContentArchive.hasListenerAccess(this) ? "已授权" : "未授权")).append('\n');
        b.append("通知权限：").append(notificationPermissionMissing() ? "未允许" : "已允许");
        return b.toString();
    }

    private void showEnvironmentInfo(Snapshot s) {
        final String info = environmentInfo(s);
        TextView body = textView(info, 13, text, false);
        body.setLineSpacing(0f, 1.28f);
        body.setTextIsSelectable(true);
        body.setPadding(dp(24), dp(8), dp(24), 0);
        ScrollView bodyScroll = new ScrollView(this);
        bodyScroll.addView(body);
        new AlertDialog.Builder(this)
                .setTitle("环境信息（反馈用）")
                .setView(bodyScroll)
                .setNegativeButton("关闭", null)
                .setPositiveButton("复制", (dialog, which) -> {
                    try {
                        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                        if (clipboard != null) {
                            clipboard.setPrimaryClip(ClipData.newPlainText("汐渡环境信息", info));
                            android.widget.Toast.makeText(this, "已复制环境信息", android.widget.Toast.LENGTH_SHORT).show();
                        }
                    } catch (Throwable ignored) {
                        android.widget.Toast.makeText(this, "复制失败，可长按文字手动选择", android.widget.Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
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
        addInfoRow(data, "最近记录", s.events.length() + " / 120 条", text);
        addDivider(data);
        addInfoRow(data, "自动重连累计", s.totalRetries + " 次", text);
        addDivider(data);
        addInfoRow(data, "已处理通知累计", (s.totalInboundAllowed + s.totalOutboundAllowed) + " 条", text);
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
        addInfoRow(info, "包名", "org.oppobridge.diagnostic", text);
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
        TextView body = textView("汐渡 Tidecross 是独立的 ColorOS 工具，非 OPPO、Apple 或小米官方产品。Apple Watch 守护和通知功能复用 OPPO 健康/OPPO 互联自己的连接和发送路径，只调整本地判断。\n\n界面、图标与汐光玻璃为自绘；本项目为独立实现，不包含其他项目的代码或资源。自有代码以 GPL-3.0-only 发布。联网只用于补全应用名称和手动检查更新，不发送通知文字、号码或账号。", 13, sub, false);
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
            state = "发现新版本 " + updateResult.tag + "。请打开 GitHub 发布页下载，并由系统完成安装确认。";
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
            if (!isFinishing() && !isDestroyed()) renderCurrent(true);
        }));
    }

    private void requestAppNameLookup(Snapshot s) {
        if (s == null || !TideAppNames.isOnlineLookupEnabled(this)) return;
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (Event event : events(s, "notification", 120)) {
            if (event.label != null && event.label.startsWith(INBOUND_LABEL_PREFIX)) {
                String id = event.label.substring(INBOUND_LABEL_PREFIX.length());
                if (!id.isEmpty()) ids.add(id);
            }
        }
        ids.addAll(s.inboundAllow);
        ids.addAll(TideIconPack.listIds(this));
        if (ids.isEmpty()) return;
        TideAppNames.resolveMissingAsync(this, ids, () -> {
            if (!isFinishing() && !isDestroyed()) renderCurrent(true);
        });
    }

    private String appDisplayName(String id, boolean inbound) {
        if (id == null) return "";
        String name = inbound ? TideAppNames.nameFor(this, id) : TideAppNames.localName(this, id);
        return name == null || name.isEmpty() ? id : name;
    }

    private String appDisplayWithId(String id, boolean inbound) {
        if (id == null) return "";
        String name = appDisplayName(id, inbound);
        return name.equals(id) ? id : name + "（" + id + "）";
    }

    private String eventDisplayLabel(Event event) {
        String label = event == null || event.label == null ? "" : event.label;
        if (label.startsWith(INBOUND_LABEL_PREFIX)) {
            String id = label.substring(INBOUND_LABEL_PREFIX.length());
            String name = TideAppNames.nameFor(this, id);
            return name.isEmpty() ? label : INBOUND_LABEL_PREFIX + name;
        }
        if (label.startsWith(OUTBOUND_LABEL_PREFIX)) {
            String id = label.substring(OUTBOUND_LABEL_PREFIX.length());
            String name = TideAppNames.localName(this, id);
            return name.isEmpty() ? label : OUTBOUND_LABEL_PREFIX + name;
        }
        return label;
    }

    private void openExternalUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable ignored) {
            android.widget.Toast.makeText(this, "无法打开链接", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void showSupportDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(4));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        addSupportQr(row, "微信", "donate_wechat", 0);
        addSupportQr(row, "支付宝", "donate_alipay", dp(12));
        box.addView(row);
        TextView note = textView("感谢支持独立开发。扫码前请核对收款方，量力而行。", 12, sub, false);
        note.setLineSpacing(0f, 1.2f);
        box.addView(note, margins(2, 14, 2, 4));
        new AlertDialog.Builder(this)
                .setTitle("支持作者")
                .setView(box)
                .setPositiveButton("关闭", null)
                .show();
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
        new AlertDialog.Builder(this)
                .setTitle("清空记录和计数？")
                .setMessage("会清除重连次数、处理通知次数和最近记录。不会改变功能开关、应用名单或 OPPO 系统设置。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (dialog, which) -> {
                    try {
                        getContentResolver().call(BRIDGE, "reset_history", null, null);
                    } catch (Throwable ignored) {
                    }
                    renderCurrent(true);
                }).show();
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
            title = "还没有收到连接状态";
            start = dark ? Color.rgb(86, 112, 143) : Color.rgb(107, 128, 155);
            end = dark ? Color.rgb(61, 83, 113) : Color.rgb(72, 93, 125);
            heroDetail.setText("请检查 LSPosed 中汐渡是否已启用、包含 OPPO 健康，然后打开一次 OPPO 健康");
        } else if ("CONNECTED".equals(s.state)) {
            title = "Apple Watch 已连接";
            start = Color.rgb(8, 184, 154); end = Color.rgb(29, 107, 222);
            heroDetail.setText("状态稳定 · 最近变化 " + clock.format(new Date(s.stateChangedAt)) + " · 心跳 " + ago(age));
        } else if ("CONNECTING".equals(s.state)) {
            title = "正在连接 Apple Watch…";
            start = Color.rgb(248, 159, 52); end = Color.rgb(232, 96, 71);
            heroDetail.setText("OPPO 原生连接流程进行中 · 心跳 " + ago(age));
        } else if ("DISCONNECTED".equals(s.state)) {
            title = s.autoReconnect ? "已断开 · 自动重连接管" : "Apple Watch 已断开";
            start = Color.rgb(239, 99, 137); end = Color.rgb(184, 54, 112);
            heroDetail.setText("连续重试 " + s.attempts + " / " + WatchGuard.MAX_ATTEMPTS + " · 心跳 " + ago(age));
        } else {
            title = "等待 OPPO 健康上报";
            start = Color.rgb(94, 121, 151); end = Color.rgb(76, 108, 164);
            heroDetail.setText("模块已连接本地 Provider · 心跳 " + ago(age));
        }
        heroStatus.setText(title);
        heroDetail.setText(heroDetail.getText());
        heroCard.setBackground(TideVisuals.hero(this, start, end));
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
            TextView label = textView(TAB_NAMES[i], 10.5f, i == currentTab ? accent : sub, i == currentTab);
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
    private void addCollapseToggle(LinearLayout parent, String key, String expandText,
                                   String collapseText, int topMarginDp) {
        Button toggle = new Button(this);
        toggle.setText(isExpanded(key) ? collapseText : expandText);
        toggle.setTextSize(13);
        toggle.setTextColor(accent);
        toggle.setAllCaps(false);
        toggle.setBackground(rounded(accentSoft, 15));
        toggle.setOnClickListener(v -> toggleExpanded(key));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        lp.topMargin = dp(topMarginDp);
        parent.addView(toggle, lp);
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
        if (kind.startsWith("inbound_forced") || kind.startsWith("outbound_forced")) return accent;
        if (kind.startsWith("inbound_native") || kind.startsWith("outbound_native")) return green;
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
        for (int i = s.events.length() - 1; i >= 0 && result.size() < limit; i--) {
            JSONObject o = s.events.optJSONObject(i);
            if (o == null) continue;
            Event e = new Event();
            e.time = o.optLong("time", 0L);
            e.category = o.optString("category", "");
            e.kind = o.optString("kind", "");
            e.label = o.optString("label", "");
            e.detail = o.optString("detail", "");
            e.forced = o.optBoolean("forced", false);
            e.label = legacyLabel(e.label);
            e.detail = legacyDetail(e.detail);
            if ("notification".equals(category)) {
                if (!"in".equals(e.category) && !"out".equals(e.category)) continue;
            } else if (category != null && !category.equals(e.category)) continue;
            result.add(e);
        }
        return result;
    }

    /** Old entries stored technical wording; show them in the same plain language without rewriting data. */
    private String legacyLabel(String label) {
        return "调用 OPPO 原生重连".equals(label) ? "重新连接 Apple Watch" : label;
    }

    private String legacyDetail(String detail) {
        if (TextUtils.isEmpty(detail)) return "";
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
        row.setPadding(dp(1), dp(9), dp(1), dp(9));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = textView(title, 17, text, true);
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
        row.setPadding(dp(1), dp(13), dp(1), dp(13));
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
        line.setBackgroundColor(divider);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        p.leftMargin = dp(1); p.rightMargin = dp(1);
        parent.addView(line, p);
    }

    private void addLabel(String value) {
        TextView t = textView(value, 13, sub, true);
        t.setLetterSpacing(0.03f);
        content.addView(t, margins(4, 0, 4, 9));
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
        if (s < 2) return "刚刚";
        if (s < 60) return s + " 秒前";
        if (s < 3600) return (s / 60) + " 分钟前";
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
        if (dockGlass != null) dockGlass.releaseSnapshot();
        super.onDestroy();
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
        boolean autoReconnect = true, inbound, outbound, watchLive, callGuardEnabled;
        boolean allowBoth, inboundOnly, outboundOnly;
        Set<String> inboundAllow = new HashSet<>(), outboundAllow = new HashSet<>();
        long totalRetries, totalInboundAllowed, totalOutboundAllowed, totalInboundForced, totalOutboundForced, totalRecoveries, totalDisconnects;
        long revision;
        JSONArray events = new JSONArray();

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
            s.watchLive = b.getBoolean("watch_live_enabled", false);
            s.callGuardEnabled = b.getBoolean("call_guard_enabled", false);
            s.inbound = b.getBoolean("notification_unlock", false);
            s.outbound = b.getBoolean("outbound_unlock", false);
            s.allowBoth = b.getBoolean("allow_bidirectional", false);
            s.inboundOnly = b.getBoolean("inbound_allowlist_only", false);
            s.outboundOnly = b.getBoolean("outbound_allowlist_only", false);
            ArrayList<String> inAllow = b.getStringArrayList("inbound_allow");
            if (inAllow != null) s.inboundAllow.addAll(inAllow);
            ArrayList<String> outAllow = b.getStringArrayList("outbound_allow");
            if (outAllow != null) s.outboundAllow.addAll(outAllow);
            s.totalRetries = b.getLong("total_retries", 0L);
            s.totalInboundAllowed = b.getLong("total_inbound_allowed", 0L);
            s.totalOutboundAllowed = b.getLong("total_outbound_allowed", 0L);
            s.totalInboundForced = b.getLong("total_inbound_forced", 0L);
            s.totalOutboundForced = b.getLong("total_outbound_forced", 0L);
            s.totalRecoveries = b.getLong("total_recoveries", 0L);
            s.totalDisconnects = b.getLong("total_disconnects", 0L);
            s.revision = b.getLong("events_revision", 0L);
            try {
                s.events = new JSONArray(b.getString("events_json", "[]"));
            } catch (Throwable ignored) {
                s.events = new JSONArray();
            }
            return s;
        }
    }
}
