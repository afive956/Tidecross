package org.oppobridge.diagnostic;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * User-initiated download of a GitHub Release APK, with optional domestic mirror first and
 * official GitHub fallback. Every downloaded file is verified before it is reported as usable:
 * package name must match, and its signing certificates must equal the installed app's.
 * Nothing is installed here; TideUpdateInstaller hands the file to the system installer.
 */
final class TideUpdateDownloader {
    interface Progress {
        void onProgress(long done, long total, String source);
    }

    static final class Result {
        final File file;
        final String sha256;
        final long versionCode;
        final String versionName;
        final String source;

        Result(File file, String sha256, long versionCode, String versionName, String source) {
            this.file = file;
            this.sha256 = sha256;
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.source = source;
        }
    }

    static final long MAX_BYTES = 200L * 1024L * 1024L;

    private TideUpdateDownloader() {
    }

    static Result download(Context context, String assetUrl, String assetName, boolean preferMirror,
                           Progress progress, AtomicBoolean cancel) throws Exception {
        String[] urls = TideUpdateMirror.candidates(assetUrl, preferMirror);
        if (urls.length == 0) throw new IOException("no HTTPS download source");
        File dir = new File(context.getCacheDir(), "updates");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("cannot create update cache");
        String fileName = TideUpdateMirror.safeFileName(assetName, "Tidecross-update.apk");
        File part = new File(dir, fileName + ".part");
        Exception last = null;
        for (String url : urls) {
            if (cancel != null && cancel.get()) throw new IOException("cancelled");
            try {
                downloadOne(url, part, progress, cancel);
                PackageInfo archive = verifyPackage(context, part);
                String sha = sha256Hex(part);
                File out = new File(dir, fileName);
                if (out.exists() && !out.delete()) throw new IOException("cannot replace old download");
                if (!part.renameTo(out)) {
                    copyFile(part, out);
                    part.delete();
                }
                return new Result(out, sha, archive.getLongVersionCode(),
                        archive.versionName == null ? "" : archive.versionName, url);
            } catch (Exception error) {
                last = error;
                if (part.exists()) part.delete();
                if (cancel != null && cancel.get()) throw error;
            }
        }
        throw last == null ? new IOException("download failed") : last;
    }

    private static void downloadOne(String url, File target, Progress progress, AtomicBoolean cancel) throws Exception {
        if (!TideUpdateMirror.isHttps(url)) throw new IOException("HTTPS required");
        HttpURLConnection conn = null;
        try {
            URL u = new URL(url);
            conn = (HttpURLConnection) u.openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", "Tidecross-Update/1.2.7 (Android)");
            conn.setRequestProperty("Accept", "application/octet-stream");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            if (!"https".equalsIgnoreCase(conn.getURL().getProtocol())) throw new IOException("non-HTTPS redirect");
            long total = conn.getContentLengthLong();
            if (total > MAX_BYTES) throw new IOException("file too large");
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(target)) {
                byte[] buf = new byte[16 * 1024];
                long done = 0L;
                long lastReport = 0L;
                int n;
                while ((n = in.read(buf)) >= 0) {
                    if (cancel != null && cancel.get()) throw new IOException("cancelled");
                    out.write(buf, 0, n);
                    done += n;
                    if (done > MAX_BYTES) throw new IOException("file too large");
                    if (progress != null && (done - lastReport >= 64 * 1024 || done == total)) {
                        progress.onProgress(done, total, url);
                        lastReport = done;
                    }
                }
                if (progress != null) progress.onProgress(done, total, url);
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static PackageInfo verifyPackage(Context context, File file) throws Exception {
        PackageManager pm = context.getPackageManager();
        int flags = PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo archive = pm.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        if (archive == null) throw new SecurityException("APK unreadable");
        if (!context.getPackageName().equals(archive.packageName)) {
            throw new SecurityException("APK package mismatch");
        }
        PackageInfo installed = pm.getPackageInfo(context.getPackageName(), flags);
        if (!sameSigner(installed, archive)) {
            throw new SecurityException("APK signature does not match the installed app");
        }
        return archive;
    }

    static boolean sameSigner(PackageInfo installed, PackageInfo archive) throws Exception {
        if (installed == null || archive == null) return false;
        SigningInfo a = installed.signingInfo;
        SigningInfo b = archive.signingInfo;
        if (a == null || b == null) return false;
        return sameCerts(a.getApkContentsSigners(), b.getApkContentsSigners());
    }

    private static boolean sameCerts(Signature[] left, Signature[] right) throws Exception {
        if (left == null || right == null || left.length == 0 || right.length == 0) return false;
        List<String> l = new ArrayList<>();
        for (Signature sig : left) l.add(sha256(sig.toByteArray()));
        List<String> r = new ArrayList<>();
        for (Signature sig : right) r.add(sha256(sig.toByteArray()));
        Collections.sort(l);
        Collections.sort(r);
        return l.equals(r);
    }

    private static String sha256(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return hex(digest.digest(data));
    }

    static String sha256Hex(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) >= 0) digest.update(buf, 0, n);
        }
        return hex(digest.digest());
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(Character.forDigit((b >> 4) & 0xF, 16))
                .append(Character.forDigit(b & 0xF, 16));
        return out.toString();
    }

    private static void copyFile(File from, File to) throws IOException {
        try (InputStream in = new FileInputStream(from); FileOutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
        }
    }
}
