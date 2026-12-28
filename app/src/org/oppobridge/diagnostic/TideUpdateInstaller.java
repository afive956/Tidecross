package org.oppobridge.diagnostic;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.provider.Settings;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Hands a verified APK to the system PackageInstaller session. The user must still confirm the
 * install in the system dialog; REQUEST_INSTALL_PACKAGES ("install unknown apps") is checked
 * first and the system settings page is opened when it is not granted.
 */
final class TideUpdateInstaller {
    static final String ACTION_RESULT = "io.github.afive956.tidecross.UPDATE_INSTALL_RESULT";

    private TideUpdateInstaller() {
    }

    static boolean canInstall(Context context) {
        try {
            return context.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void openPermissionSettings(Context context) {
        try {
            context.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + context.getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) {
        }
    }

    static void install(Context context, File apk, PendingIntent resultIntent) throws Exception {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        if (installer == null) throw new IllegalStateException("installer unavailable");
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setSize(apk.length());
        params.setAppPackageName(context.getPackageName());
        int id = installer.createSession(params);
        PackageInstaller.Session session = null;
        try {
            session = installer.openSession(id);
            try (InputStream in = new FileInputStream(apk);
                 OutputStream out = session.openWrite("base.apk", 0, apk.length())) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
                session.fsync(out);
            }
            session.commit(resultIntent.getIntentSender());
        } catch (Exception error) {
            try {
                if (session != null) session.abandon();
            } catch (Throwable ignored) {
            }
            throw error;
        } finally {
            try {
                if (session != null) session.close();
            } catch (Throwable ignored) {
            }
        }
    }
}
