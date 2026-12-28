package org.oppobridge.diagnostic;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Display-only app name cache. Raw iOS bundle IDs and Android package names remain the keys used
 * for allowlists and icon-pack filenames. OPPO Linker supplies its own localized names when
 * available; remaining iOS IDs can be completed through Apple's public Lookup endpoint.
 */
final class TideAppNames {
    private static final String PREFS = "tidecross_app_names";
    private static final String KEY_NAMES = "names_json";
    private static final String KEY_ONLINE_LOOKUP = "online_lookup_enabled";
    private static final int MAX_ID_LENGTH = 200;
    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_IDS_PER_BATCH = 16;
    private static final long FAILURE_COOLDOWN_MS = 10L * 60L * 1000L;
    private static final Object LOCK = new Object();
    private static final Set<String> IN_FLIGHT = new HashSet<>();
    private static final Map<String, Long> FAILED_AT = new HashMap<>();
    private static volatile Map<String, String> cache;

    private TideAppNames() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static boolean validId(String id) {
        return id != null && id.length() >= 3 && id.length() <= MAX_ID_LENGTH
                && TideIconPack.validAppId(id);
    }

    private static String cleanName(String name, String id) {
        if (name == null) return "";
        StringBuilder cleaned = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (Character.isWhitespace(ch) || Character.isISOControl(ch)) {
                space = cleaned.length() > 0;
                continue;
            }
            if (space) {
                cleaned.append(' ');
                space = false;
            }
            cleaned.append(ch);
        }
        String value = cleaned.toString().trim();
        if (value.length() > MAX_NAME_LENGTH) value = value.substring(0, MAX_NAME_LENGTH).trim();
        if (value.isEmpty() || value.equals(id)) return "";
        return value;
    }

    private static Map<String, String> loadLocked(Context context) {
        Map<String, String> current = cache;
        if (current != null) return current;
        Map<String, String> loaded = new LinkedHashMap<>();
        try {
            JSONObject object = new JSONObject(prefs(context).getString(KEY_NAMES, "{}"));
            Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String id = keys.next();
                if (!validId(id)) continue;
                String name = cleanName(object.optString(id, ""), id);
                if (!name.isEmpty()) loaded.put(id, name);
            }
        } catch (Throwable ignored) {
        }
        current = Collections.unmodifiableMap(loaded);
        cache = current;
        return current;
    }

    static boolean remember(Context context, String id, String name) {
        if (context == null || !validId(id)) return false;
        String cleaned = cleanName(name, id);
        if (cleaned.isEmpty()) return false;
        synchronized (LOCK) {
            Map<String, String> current = loadLocked(context);
            if (cleaned.equals(current.get(id))) return false;
            Map<String, String> updated = new LinkedHashMap<>(current);
            updated.put(id, cleaned);
            try {
                JSONObject object = new JSONObject();
                for (Map.Entry<String, String> entry : updated.entrySet()) {
                    object.put(entry.getKey(), entry.getValue());
                }
                prefs(context).edit().putString(KEY_NAMES, object.toString()).apply();
            } catch (Throwable ignored) {
                return false;
            }
            cache = Collections.unmodifiableMap(updated);
            FAILED_AT.remove(id);
            return true;
        }
    }

    static String nameFor(Context context, String id) {
        if (context == null || !validId(id)) return "";
        synchronized (LOCK) {
            return loadLocked(context).getOrDefault(id, "");
        }
    }

    static int cachedCount(Context context) {
        if (context == null) return 0;
        synchronized (LOCK) {
            return loadLocked(context).size();
        }
    }

    /** Best-effort native Android label for an OPPO -> iPhone package. */
    static String localName(Context context, String id) {
        if (context == null || !validId(id)) return "";
        String existing = nameFor(context, id);
        if (!existing.isEmpty()) return existing;
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(id, 0);
            String label = cleanName(String.valueOf(pm.getApplicationLabel(info)), id);
            if (!label.isEmpty() && remember(context, id, label)) return label;
        } catch (Throwable ignored) {
        }
        return "";
    }

    static boolean isOnlineLookupEnabled(Context context) {
        if (context == null) return false;
        try {
            return prefs(context).getBoolean(KEY_ONLINE_LOOKUP, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void setOnlineLookupEnabled(Context context, boolean enabled) {
        if (context == null) return;
        prefs(context).edit().putBoolean(KEY_ONLINE_LOOKUP, enabled).apply();
    }

    /**
     * Resolve only missing iOS bundle IDs. No notification text, number, account or device ID is
     * included in the request. Results are cached locally and failures cool down before retry.
     */
    static void resolveMissingAsync(Context context, Collection<String> ids, Runnable onChanged) {
        if (context == null || ids == null || !isOnlineLookupEnabled(context)) return;
        final Context appContext = context.getApplicationContext();
        final List<String> pending = new ArrayList<>();
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            Set<String> unique = new java.util.LinkedHashSet<>();
            for (String id : ids) {
                if (validId(id)) unique.add(id);
            }
            for (String id : unique) {
                if (!loadLocked(appContext).containsKey(id)
                        && !IN_FLIGHT.contains(id)
                        && now - FAILED_AT.getOrDefault(id, 0L) >= FAILURE_COOLDOWN_MS
                        && pending.size() < MAX_IDS_PER_BATCH) {
                    IN_FLIGHT.add(id);
                    pending.add(id);
                }
            }
        }
        if (pending.isEmpty()) return;
        Thread worker = new Thread(() -> {
            boolean changed = false;
            try {
                for (int i = 0; i < pending.size(); i++) {
                    String id = pending.get(i);
                    try {
                        String name = lookupApple(id);
                        String cleaned = cleanName(name, id);
                        if (!cleaned.isEmpty() && remember(appContext, id, cleaned)) {
                            changed = true;
                        } else {
                            synchronized (LOCK) {
                                FAILED_AT.put(id, System.currentTimeMillis());
                            }
                        }
                    } catch (Throwable networkError) {
                        long failedAt = System.currentTimeMillis();
                        synchronized (LOCK) {
                            for (int j = i; j < pending.size(); j++) {
                                FAILED_AT.put(pending.get(j), failedAt);
                            }
                        }
                        break;
                    } finally {
                        synchronized (LOCK) {
                            IN_FLIGHT.remove(id);
                        }
                    }
                }
            } finally {
                synchronized (LOCK) {
                    for (String id : pending) IN_FLIGHT.remove(id);
                }
            }
            if (changed && onChanged != null) {
                new Handler(Looper.getMainLooper()).post(onChanged);
            }
        }, "TidecrossAppNames");
        worker.setDaemon(true);
        worker.start();
    }

    private static String lookupApple(String id) throws Exception {
        String encoded = URLEncoder.encode(id, "UTF-8");
        String[][] storefronts = {
                {"cn", "zh_cn"},
                {"us", "en_us"}
        };
        for (String[] storefront : storefronts) {
            String url = "https://itunes.apple.com/lookup?bundleId=" + encoded
                    + "&country=" + storefront[0] + "&lang=" + storefront[1];
            String body = TideHttp.get(url, 1024 * 1024, 7000, "application/json");
            JSONObject response = new JSONObject(body);
            if (response.optInt("resultCount", 0) <= 0) continue;
            org.json.JSONArray results = response.optJSONArray("results");
            if (results == null) continue;
            for (int i = 0; i < results.length(); i++) {
                JSONObject result = results.optJSONObject(i);
                if (result == null) continue;
                String returnedId = result.optString("bundleId", "");
                if (!returnedId.equalsIgnoreCase(id)) continue;
                String name = result.optString("trackCensoredName", "");
                if (name.isEmpty()) name = result.optString("trackName", "");
                if (!name.isEmpty()) return name;
            }
        }
        return "";
    }
}
