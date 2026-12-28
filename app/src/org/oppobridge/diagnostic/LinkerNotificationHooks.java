package org.oppobridge.diagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;

/**
 * Experimental cross-device notification gates for the real OPPO Linker ("OPPO 互联") app.
 * Independent new implementation for com.oplus.linker 17.25.6; each direction is off by default.
 *
 * Observed in the device APK:
 *   - IPhoneConnectionManager receives ANCS notification data from the iPhone;
 *   - IPhoneNotificationManager.getIosAppNotifyEnable(Context, iOS bundle id) rejects apps
 *     not enabled in OPPO's per-app list;
 *   - when allowed, IPhoneNotificationManager.showAncsNotification posts the local notification.
 * The reverse OPPO -> iPhone direction has a separate opt-in switch and hooks the two LOCAL
 * pre-upload checks only. It does not generate notifications or bypass any remote-side policy.
 * Incoming and outgoing experiments are not intended to be enabled together yet (echo risk).
 * This code never parses/logs notification content.
 */
final class LinkerNotificationHooks {
    private static final String TAG = "OPPOWatchBridge";
    private static final String MANAGER = "com.oplus.linker.feature.ios.client.notification.IPhoneNotificationManager";
    private static final String SETTINGS = "com.oplus.linker.feature.ios.client.utils.SettingsUtils";
    private static final String REMOTE_HELPER = "com.oplus.linker.feature.ios.client.utils.IphoneRemotePhase2Helper";
    private static final String REMOTE_REPOSITORY = "com.oplus.linker.feature.ios.client.repository.NotificationFromRemoteRepository";
    private static final String LISTENER = "com.oplus.linker.feature.ios.client.connection.notification.IosNotificationListenerService";
    private static final Uri BRIDGE = Uri.parse("content://" + BridgeProvider.AUTHORITY);
    private static final ThreadLocal<String> INBOUND_DECISION = new ThreadLocal<>();
    private static final ThreadLocal<String> INBOUND_APP_ID = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> INBOUND_MASTER_FORCED = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> INBOUND_EXPERIMENT = new ThreadLocal<>();
    private static final ThreadLocal<String> OUTBOUND_DECISION = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> OUTBOUND_MASTER_FORCED = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> OUTBOUND_EXPERIMENT = new ThreadLocal<>();
    private static final Map<String, Bitmap> ICON_CACHE = new HashMap<>();
    private static volatile Method IOS_APP_NAME_METHOD;
    private static volatile Object IOS_APP_NAME_INSTANCE;

    private LinkerNotificationHooks() {
    }

    static void install(XposedModule module, ClassLoader cl, String process) {
        try {
            Class<?> owner = Class.forName(MANAGER, false, cl);
            prepareIosAppNameLookup(cl);
            hookAppEnable(module, owner);
            hookShow(module, owner);
            hookNotificationIcon(module, owner);
            hookMasterEnable(module, cl);
            hookOutboundMaster(module, cl);
            hookOutboundAppEnable(module, cl);
            hookOutboundPosted(module, cl);
            WatchDiagnosticModule.guardLog(Log.INFO, "[linker] notification hooks installed process=" + process
                    + " inbound=4 outbound=3", null);
        } catch (Throwable error) {
            WatchDiagnosticModule.guardLog(Log.WARN, "[linker] hook installation failed safely", error);
        }
    }

    /**
     * OPPO Linker already owns the localized iPhone app-name list. Remember its lookup method so
     * event metadata can carry the native name without copying OPPO's resource table. Missing or
     * changed internals simply leave the name empty; the event and icon/allowlist logic still work.
     */
    private static void prepareIosAppNameLookup(ClassLoader cl) {
        try {
            Class<?> owner = Class.forName(
                    "com.oplus.linker.feature.ios.client.utils.IosAppMappingUtil", false, cl);
            Method method = owner.getDeclaredMethod("getAppNameForIosId", Context.class, String.class);
            method.setAccessible(true);
            Object instance = null;
            if (!Modifier.isStatic(method.getModifiers())) {
                Field field = owner.getDeclaredField("INSTANCE");
                field.setAccessible(true);
                instance = field.get(null);
                if (instance == null) throw new NoSuchFieldException("IosAppMappingUtil.INSTANCE");
            }
            IOS_APP_NAME_INSTANCE = instance;
            IOS_APP_NAME_METHOD = method;
            WatchDiagnosticModule.guardLog(Log.INFO, "[linker] app-name lookup ready", null);
        } catch (Throwable error) {
            IOS_APP_NAME_METHOD = null;
            IOS_APP_NAME_INSTANCE = null;
            WatchDiagnosticModule.guardLog(Log.WARN, "[linker] app-name lookup unavailable", error);
        }
    }

    private static String appNameForEvent(Context context, String category, String id) {
        if (context == null || id == null || id.isEmpty()) return "";
        try {
            if ("in".equals(category)) {
                Method method = IOS_APP_NAME_METHOD;
                if (method == null) return "";
                Object value = method.invoke(IOS_APP_NAME_INSTANCE, context, id);
                return value instanceof String ? (String) value : "";
            }
            if ("out".equals(category)) {
                android.content.pm.ApplicationInfo info =
                        context.getPackageManager().getApplicationInfo(id, 0);
                CharSequence label = context.getPackageManager().getApplicationLabel(info);
                return label == null ? "" : label.toString();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** OPPO's master switch lives in Settings.System and is checked before showAncsNotification. */
    private static void hookMasterEnable(XposedModule module, ClassLoader cl) {
        try {
            Class<?> owner = Class.forName(SETTINGS, false, cl);
            Method method = owner.getDeclaredMethod("getNotificationEnable", Context.class);
            method.setAccessible(true);
            module.hook(method).intercept(chain -> {
                Object original = chain.proceed();
                boolean originalEnabled = Boolean.TRUE.equals(original);
                Context context = chain.getArg(0) instanceof Context ? (Context) chain.getArg(0) : null;
                boolean force = configEnabled(context, "notification_unlock");
                INBOUND_EXPERIMENT.set(force);
                INBOUND_MASTER_FORCED.set(!originalEnabled && force);
                WatchDiagnosticModule.guardLog(Log.INFO,
                        "[linker] masterEnable original=" + originalEnabled + " force=" + force, null);
                return force ? Boolean.TRUE : original;
            });
            WatchDiagnosticModule.guardLog(Log.INFO, "[linker] hook-ok getNotificationEnable", null);
        } catch (Throwable error) {
            WatchDiagnosticModule.guardLog(Log.WARN, "[linker] hook-miss getNotificationEnable", error);
        }
    }

    private static void hookAppEnable(XposedModule module, Class<?> owner) throws Exception {
        Method method = owner.getDeclaredMethod("getIosAppNotifyEnable", Context.class, String.class);
        method.setAccessible(true);
        module.hook(method).intercept(chain -> {
            Object original = null;
            try {
                original = chain.proceed();
            } catch (Throwable error) {
                WatchDiagnosticModule.guardLog(Log.WARN, "[linker] original getIosAppNotifyEnable threw", error);
                throw error;
            }
            boolean originalEnabled = Boolean.TRUE.equals(original);
            String appId = String.valueOf(chain.getArg(1));
            Context context = chain.getArg(0) instanceof Context ? (Context) chain.getArg(0) : null;
            boolean experiment = configEnabled(context, "notification_unlock");
            boolean only = configEnabled(context, "inbound_allowlist_only");
            java.util.Set<String> directAllow = TideModulePrefs.readStringSet("inbound_allow");
            java.util.ArrayList<String> allow;
            if (directAllow != null) {
                allow = new java.util.ArrayList<>(directAllow);
            } else {
                Bundle cfg = getConfig(context);
                allow = cfg == null ? null : cfg.getStringArrayList("inbound_allow");
            }
            boolean listed = allow != null && allow.contains(appId);
            boolean force = experiment && (!only || listed);
            boolean masterForced = Boolean.TRUE.equals(INBOUND_MASTER_FORCED.get());
            boolean result = originalEnabled || force;
            // If our master hook opened a normally-closed gate, an app outside a selective allowlist
            // must still stay blocked; native allows with the original master left untouched are preserved.
            if (masterForced && only && !listed) result = false;
            boolean bypassed = force && (!originalEnabled || masterForced);
            String decision = !result ? "blocked" : (bypassed ? "forced" : "native");
            INBOUND_EXPERIMENT.set(experiment);
            INBOUND_DECISION.set(decision);
            INBOUND_APP_ID.set(appId);
            WatchDiagnosticModule.guardLog(Log.INFO,
                    "[linker] iosAppEnable appId=" + appId + " original=" + originalEnabled + " experiment=" + experiment
                            + " only=" + only + " listed=" + listed + " masterForced=" + masterForced
                            + " result=" + result, null);
            return result ? Boolean.TRUE : Boolean.FALSE;
        });
        WatchDiagnosticModule.guardLog(Log.INFO, "[linker] hook-ok getIosAppNotifyEnable", null);
    }

    private static void hookShow(XposedModule module, Class<?> owner) {
        try {
            Method method = owner.getDeclaredMethod("showAncsNotification", Context.class, byte[].class);
            method.setAccessible(true);
            module.hook(method).intercept(chain -> {
                int bytes = chain.getArg(1) instanceof byte[] ? ((byte[]) chain.getArg(1)).length : -1;
                long started = android.os.SystemClock.elapsedRealtime();
                INBOUND_DECISION.remove();
                INBOUND_APP_ID.remove();
                Object result = chain.proceed();
                Context context = chain.getArg(0) instanceof Context ? (Context) chain.getArg(0) : null;
                WatchDiagnosticModule.guardLog(Log.INFO,
                        "[linker] showAncsNotification entered bytes=" + bytes + " elapsedMs="
                                + (android.os.SystemClock.elapsedRealtime() - started), null);
                String decision = INBOUND_DECISION.get();
                if (decision != null && context != null && Boolean.TRUE.equals(INBOUND_EXPERIMENT.get())) {
                    if ("native".equals(decision) && Boolean.TRUE.equals(INBOUND_MASTER_FORCED.get())) decision = "forced";
                    String appId = INBOUND_APP_ID.get();
                    reportEvent(context, "in", appId == null ? "unknown" : appId, decision);
                }
                INBOUND_DECISION.remove();
                INBOUND_APP_ID.remove();
                INBOUND_MASTER_FORCED.remove();
                INBOUND_EXPERIMENT.remove();
                return result;
            });
            WatchDiagnosticModule.guardLog(Log.INFO, "[linker] hook-ok showAncsNotification", null);
        } catch (Throwable error) {
            WatchDiagnosticModule.guardLog(Log.WARN, "[linker] hook-miss showAncsNotification", error);
        }
    }

    // ---- reverse direction: local OPPO notification -> OPPO's iPhone relay agent ----

    /**
     * Optional custom notification icon pack. Only the large app icon returned by
     * getNotificationLargeIcon(Context, appId) is replaced; OPPO's status-bar icon and all other
     * notification content stay native. Identifiers without an imported icon fall through.
     */
    private static void hookNotificationIcon(XposedModule module, Class<?> owner) {
        try {
            Method method = owner.getDeclaredMethod("getNotificationLargeIcon", Context.class, String.class);
            method.setAccessible(true);
            module.hook(method).intercept(chain -> {
                Context context = chain.getArg(0) instanceof Context ? (Context) chain.getArg(0) : null;
                String appId = chain.getArg(1) instanceof String ? (String) chain.getArg(1) : null;
                Bitmap custom = customIcon(context, appId);
                if (custom != null) return custom;
                return chain.proceed();
            });
            WatchDiagnosticModule.guardLog(Log.INFO, "[linker] hook-ok getNotificationLargeIcon", null);
        } catch (Throwable error) {
            WatchDiagnosticModule.guardLog(Log.WARN, "[linker] hook-miss getNotificationLargeIcon", error);
        }
    }

    private static Bitmap customIcon(Context context, String appId) {
        if (context == null || appId == null || appId.isEmpty()) return null;
        try {
            Bundle result = context.getContentResolver().call(BRIDGE, "get_icon_pack_icon", appId, null);
            if (result == null) return null;
            byte[] png = result.getByteArray("png");
            if (png == null || png.length == 0) return null;
            String key = appId + "@" + result.getLong("revision", 0L);
            synchronized (ICON_CACHE) {
                Bitmap cached = ICON_CACHE.get(key);
                if (cached != null && !cached.isRecycled()) return cached;
                Bitmap decoded = BitmapFactory.decodeByteArray(png, 0, png.length);
                if (decoded == null) return null;
                if (ICON_CACHE.size() >= 32) ICON_CACHE.clear();
                ICON_CACHE.put(key, decoded);
                return decoded;
            }
        } catch (Throwable error) {
            return null;
        }
    }

    private static void hookOutboundMaster(XposedModule module, ClassLoader cl) {
        try {
            Class<?> owner = Class.forName(REMOTE_HELPER, false, cl);
            Method method = owner.getDeclaredMethod("getEffectiveNotificationEnable", Context.class);
            method.setAccessible(true);
            module.hook(method).intercept(chain -> {
                Object original = chain.proceed();
                boolean originalEnabled = Boolean.TRUE.equals(original);
                Context context = chain.getArg(0) instanceof Context ? (Context) chain.getArg(0) : null;
                boolean force = configEnabled(context, "outbound_unlock");
                OUTBOUND_EXPERIMENT.set(force);
                OUTBOUND_MASTER_FORCED.set(!originalEnabled && force);
                WatchDiagnosticModule.guardLog(Log.INFO,
                        "[linker] outboundMaster original=" + originalEnabled + " force=" + force, null);
                return force ? Boolean.TRUE : original;
            });
            WatchDiagnosticModule.guardLog(Log.INFO, "[linker] hook-ok getEffectiveNotificationEnable", null);
        } catch (Throwable error) {
            WatchDiagnosticModule.guardLog(Log.WARN, "[linker] hook-miss getEffectiveNotificationEnable", error);
        }
    }

    private static void hookOutboundAppEnable(XposedModule module, ClassLoader cl) {
        try {
            Class<?> owner = Class.forName(REMOTE_REPOSITORY, false, cl);
            Method method = owner.getDeclaredMethod("isAppEnabled", Context.class, String.class);
            method.setAccessible(true);
            module.hook(method).intercept(chain -> {
                Object original = chain.proceed();
                boolean originalEnabled = Boolean.TRUE.equals(original);
                String pkg = String.valueOf(chain.getArg(1));
                Context context = chain.getArg(0) instanceof Context ? (Context) chain.getArg(0) : null;
                boolean experiment = configEnabled(context, "outbound_unlock");
                boolean only = configEnabled(context, "outbound_allowlist_only");
                java.util.Set<String> directAllow = TideModulePrefs.readStringSet("outbound_allow");
                java.util.ArrayList<String> allow;
                if (directAllow != null) {
                    allow = new java.util.ArrayList<>(directAllow);
                } else {
                    Bundle cfg = getConfig(context);
                    allow = cfg == null ? null : cfg.getStringArrayList("outbound_allow");
                }
                boolean listed = allow != null && allow.contains(pkg);
                // Never force OPPO Linker's own internal notifications back through its iPhone agent.
                // Those include locally displayed ANCS notifications; forcing them would create a loop.
                boolean selfPackage = "com.oplus.linker".equals(pkg) || "org.oppobridge.diagnostic".equals(pkg);
                boolean force = experiment && !selfPackage && (!only || listed);
                boolean masterForced = Boolean.TRUE.equals(OUTBOUND_MASTER_FORCED.get());
                boolean result = originalEnabled || force;
                if (masterForced && !force) result = false;
                boolean bypassed = force && (!originalEnabled || masterForced);
                String decision = !result ? "blocked" : (bypassed ? "forced" : "native");
                OUTBOUND_EXPERIMENT.set(experiment);
                OUTBOUND_DECISION.set(decision);
                WatchDiagnosticModule.guardLog(Log.INFO,
                        "[linker] outboundAppEnable pkg=" + pkg + " original=" + originalEnabled + " experiment=" + experiment
                                + " only=" + only + " listed=" + listed + " self=" + selfPackage
                                + " masterForced=" + masterForced + " result=" + result, null);
                return result ? Boolean.TRUE : Boolean.FALSE;
            });
            WatchDiagnosticModule.guardLog(Log.INFO, "[linker] hook-ok isAppEnabled", null);
        } catch (Throwable error) {
            WatchDiagnosticModule.guardLog(Log.WARN, "[linker] hook-miss isAppEnabled", error);
        }
    }

    /** Read-only observation that the native local-notification listener executed. No content is logged. */
    private static void hookOutboundPosted(XposedModule module, ClassLoader cl) {
        try {
            Class<?> owner = Class.forName(LISTENER, false, cl);
            Method target = null;
            for (Method candidate : owner.getDeclaredMethods()) {
                if ("onNotificationPosted".equals(candidate.getName()) && candidate.getParameterCount() == 2) {
                    target = candidate;
                    break;
                }
            }
            if (target == null) throw new NoSuchMethodException("onNotificationPosted/2");
            target.setAccessible(true);
            module.hook(target).intercept(chain -> {
                String pkg = "?";
                try {
                    pkg = String.valueOf(chain.getArg(0).getClass().getMethod("getPackageName").invoke(chain.getArg(0)));
                } catch (Throwable ignored) {
                }
                long started = android.os.SystemClock.elapsedRealtime();
                OUTBOUND_DECISION.remove();
                OUTBOUND_MASTER_FORCED.remove();
                OUTBOUND_EXPERIMENT.remove();
                Object result = chain.proceed();
                WatchDiagnosticModule.guardLog(Log.INFO,
                        "[linker] outboundPosted pkg=" + pkg + " elapsedMs="
                                + (android.os.SystemClock.elapsedRealtime() - started), null);
                // The listener service itself is a Context. Use its application context to reach the provider.
                Context context = chain.getThisObject() instanceof Context ? (Context) chain.getThisObject() : null;
                String decision = OUTBOUND_DECISION.get();
                if (decision == null) decision = "blocked";
                boolean selfPackage = "com.oplus.linker".equals(pkg) || "org.oppobridge.diagnostic".equals(pkg);
                if (context != null && !selfPackage && Boolean.TRUE.equals(OUTBOUND_EXPERIMENT.get())) {
                    reportEvent(context, "out", pkg, decision);
                }
                OUTBOUND_DECISION.remove();
                OUTBOUND_MASTER_FORCED.remove();
                OUTBOUND_EXPERIMENT.remove();
                return result;
            });
            WatchDiagnosticModule.guardLog(Log.INFO, "[linker] hook-ok onNotificationPosted", null);
        } catch (Throwable error) {
            WatchDiagnosticModule.guardLog(Log.WARN, "[linker] hook-miss onNotificationPosted", error);
        }
    }

    private static boolean configEnabled(Context context, String key) {
        Boolean direct = TideModulePrefs.readBoolean(key);
        if (direct != null) return direct;
        Bundle result = getConfig(context);
        return result != null && result.getBoolean(key, false);
    }

    private static Bundle getConfig(Context context) {
        if (context == null) return null;
        try {
            return context.getContentResolver().call(BRIDGE, "get_config", null, null);
        } catch (Throwable error) {
            return null;
        }
    }

    private static void reportEvent(Context context, String category, String key, String status) {
        try {
            Bundle data = new Bundle();
            data.putString("category", category);
            data.putString("key", key);
            data.putString("status", status);
            String appName = appNameForEvent(context, category, key);
            if (!appName.isEmpty()) data.putString("app_name", appName);
            context.getContentResolver().call(BRIDGE, "report_event", null, data);
        } catch (Throwable ignored) {
        }
    }
}
