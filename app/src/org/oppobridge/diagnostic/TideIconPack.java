package org.oppobridge.diagnostic;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Local-only notification icon pack for the large icon of OPPO Linker's iPhone notifications.
 *
 * Icons are imported from a user-selected ZIP whose image files are named after the iPhone
 * application identifier (for example com.tencent.xin.png). They are decoded, centre-cropped and
 * re-encoded as small PNGs inside this app's private storage. The Linker hook asks the local
 * BridgeProvider for one icon at a time; unknown identifiers keep OPPO's native icon.
 */
final class TideIconPack {
    private static final String DIR = "icon_pack";
    private static final String PREFS = "tidecross_icon_pack";
    private static final String KEY_REV = "revision";
    private static final String KEY_ENABLED = "enabled";
    private static final int ICON_SIZE = 192;
    private static final int MAX_ENTRIES = 300;
    private static final int MAX_ENTRY_BYTES = 3 * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 32L * 1024 * 1024;
    private static final long MAX_SOURCE_PIXELS = 40_000_000L;
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static final AtomicBoolean CANCEL = new AtomicBoolean(false);

    private TideIconPack() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    static long revision(Context context) {
        return prefs(context).getLong(KEY_REV, 0L);
    }

    private static void bump(Context context) {
        SharedPreferences p = prefs(context);
        p.edit().putLong(KEY_REV, p.getLong(KEY_REV, 0L) + 1L).apply();
    }

    static File dir(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), DIR);
    }

    /** Only dot-separated identifier characters; no path separators or traversal. */
    static boolean validAppId(String id) {
        if (id == null) return false;
        int n = id.length();
        if (n < 3 || n > 128) return false;
        boolean dot = false;
        for (int i = 0; i < n; i++) {
            char ch = id.charAt(i);
            boolean ok = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '.' || ch == '_' || ch == '-';
            if (!ok) return false;
            if (i == 0 && !Character.isLetterOrDigit(ch)) return false;
            if (ch == '.') dot = true;
        }
        return dot;
    }

    static List<String> listIds(Context context) {
        List<String> ids = new ArrayList<>();
        File[] files = dir(context).listFiles();
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                if (!file.isFile() || !name.endsWith(".png")) continue;
                String id = name.substring(0, name.length() - 4);
                if (validAppId(id)) ids.add(id);
            }
        }
        Collections.sort(ids);
        return ids;
    }

    static int count(Context context) {
        return listIds(context).size();
    }

    static void clear(Context context) {
        deleteTree(dir(context));
        bump(context);
    }

    /** Returns PNG bytes for the Linker hook, or null to fall back to OPPO's native icon. */
    static byte[] readIconBytes(Context context, String appId) {
        if (!isEnabled(context) || !validAppId(appId)) return null;
        File file = new File(dir(context), appId + ".png");
        if (!file.isFile() || file.length() <= 0 || file.length() > 1024 * 1024) return null;
        try {
            return readAll(file, 1024 * 1024);
        } catch (Throwable error) {
            return null;
        }
    }

    static void importZip(Context context, InputStream input) {
        // Kept for callers that run synchronously; the activity uses importZipReport().
        try {
            importZipReport(context, input);
        } catch (Throwable ignored) {
        }
    }

    /** Imports a ZIP atomically and returns a short user-facing summary. */
    static String importZipReport(Context context, InputStream input) {
        if (!RUNNING.compareAndSet(false, true)) return "已有图标包正在导入，请稍候";
        CANCEL.set(false);
        try {
            return importZipReportInternal(context, input);
        } finally {
            CANCEL.set(false);
            RUNNING.set(false);
        }
    }

    /** Request cancellation of the current import; ignored when no import is running. */
    static void requestCancel() {
        if (RUNNING.get()) CANCEL.set(true);
    }

    private static String importZipReportInternal(Context context, InputStream input) {
        Context app = context.getApplicationContext();
        File base = dir(app);
        File parent = base.getParentFile();
        if (parent == null) return "导入失败：无法创建图标目录";
        File tmp = new File(parent, DIR + "_tmp");
        deleteTree(tmp);
        if (!tmp.mkdirs()) return "导入失败：无法创建图标目录";

        int imported = 0;
        int skipped = 0;
        long total = 0;
        Set<String> seen = new HashSet<>();
        ZipInputStream zip = null;
        try {
            zip = new ZipInputStream(new BufferedInputStream(input));
            ZipEntry entry;
            try {
                while ((entry = zip.getNextEntry()) != null) {
                    if (CANCEL.get()) {
                        deleteTree(tmp);
                        return "已取消导入";
                    }
                    if (entry.isDirectory()) continue;
                    String name = entry.getName();
                    if (name.contains("__MACOSX")) {
                        skipped++;
                        continue;
                    }
                    int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
                    String baseName = slash >= 0 ? name.substring(slash + 1) : name;
                    int dot = baseName.lastIndexOf('.');
                    if (dot <= 0) {
                        skipped++;
                        continue;
                    }
                    String ext = baseName.substring(dot + 1).toLowerCase(Locale.ROOT);
                    if (!("png".equals(ext) || "jpg".equals(ext) || "jpeg".equals(ext) || "webp".equals(ext))) {
                        skipped++;
                        continue;
                    }
                    String appId = baseName.substring(0, dot);
                    if (!validAppId(appId) || seen.contains(appId)) {
                        skipped++;
                        continue;
                    }
                    if (imported >= MAX_ENTRIES) {
                        skipped++;
                        continue;
                    }
                    byte[] data = readEntry(zip, MAX_ENTRY_BYTES);
                    if (CANCEL.get()) {
                        deleteTree(tmp);
                        return "已取消导入";
                    }
                    if (data == null) {
                        skipped++;
                        continue;
                    }
                    total += data.length;
                    if (total > MAX_TOTAL_BYTES) {
                        deleteTree(tmp);
                        return "导入失败：图标包过大（超过 32 MB）";
                    }
                    Bitmap icon = decodeSquare(data);
                    if (icon == null) {
                        skipped++;
                        continue;
                    }
                    ByteArrayOutputStream encoded = new ByteArrayOutputStream();
                    boolean ok = icon.compress(Bitmap.CompressFormat.PNG, 100, encoded);
                    icon.recycle();
                    if (!ok) {
                        skipped++;
                        continue;
                    }
                    File target = new File(tmp, appId + ".png");
                    FileOutputStream out = new FileOutputStream(target);
                    try {
                        out.write(encoded.toByteArray());
                    } finally {
                        out.close();
                    }
                    seen.add(appId);
                    imported++;
                }
            } catch (java.util.zip.ZipException badEntry) {
                // Android rejects unsafe entry names such as ../evil.png. Keep icons that were
                // already validated before the bad entry instead of failing the whole pack.
                if (imported == 0) {
                    deleteTree(tmp);
                    return "导入失败：不是有效的 ZIP 或包含不安全的条目";
                }
                skipped++;
            }
        } catch (Throwable error) {
            deleteTree(tmp);
            return "导入失败：不是有效的 ZIP 或文件读取中断";
        } finally {
            try {
                if (zip != null) zip.close();
            } catch (Throwable ignored) {
            }
        }

        if (imported == 0) {
            deleteTree(tmp);
            return "没有找到可用的图标文件（需要 PNG/JPG/WebP，并用应用标识命名）";
        }
        if (CANCEL.get()) {
            deleteTree(tmp);
            return "已取消导入";
        }
        deleteTree(base);
        if (!tmp.renameTo(base)) {
            deleteTree(tmp);
            return "导入失败：无法保存图标包";
        }
        bump(app);
        return "已导入 " + imported + " 个图标" + (skipped > 0 ? "，跳过 " + skipped + " 个无效条目" : "");
    }

    private static byte[] readEntry(InputStream in, int max) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(buffer)) > 0) {
            total += n;
            if (total > max) return null;
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static Bitmap decodeSquare(byte[] data) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int width = bounds.outWidth;
            int height = bounds.outHeight;
            if (width <= 0 || height <= 0 || (long) width * height > MAX_SOURCE_PIXELS) return null;
            int sample = 1;
            while (width / (sample * 2) >= ICON_SIZE && height / (sample * 2) >= ICON_SIZE) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap source = BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (source == null) return null;
            Bitmap out = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            canvas.drawColor(Color.TRANSPARENT);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            float scale = Math.max(ICON_SIZE / (float) source.getWidth(), ICON_SIZE / (float) source.getHeight());
            float drawW = source.getWidth() * scale;
            float drawH = source.getHeight() * scale;
            RectF dst = new RectF((ICON_SIZE - drawW) / 2f, (ICON_SIZE - drawH) / 2f,
                    (ICON_SIZE + drawW) / 2f, (ICON_SIZE + drawH) / 2f);
            canvas.drawBitmap(source, null, dst, paint);
            source.recycle();
            return out;
        } catch (Throwable error) {
            return null;
        }
    }

    private static byte[] readAll(File file, int max) throws Exception {
        FileInputStream in = new FileInputStream(file);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int n;
            while ((n = in.read(buffer)) > 0) {
                total += n;
                if (total > max) return null;
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void deleteTree(File target) {
        if (target == null || !target.exists()) return;
        if (target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null) {
                for (File child : children) deleteTree(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        target.delete();
    }
}
