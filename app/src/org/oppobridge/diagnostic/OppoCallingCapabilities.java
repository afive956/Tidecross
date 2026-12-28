package org.oppobridge.diagnostic;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;

import java.util.List;

/**
 * Read-only probing for the experimental OPPO/iPhone calling features.
 *
 * <p>OPPO's Bluetooth HFP Client PhoneAccount can receive relayed iPhone calls. To offer an
 * outgoing "iPhone line" in a third-party dialer, OPPO must expose a call-capable account with
 * {@link PhoneAccount#CAPABILITY_CALL_PROVIDER}. We never create or modify an account here and
 * never place a call. Only account counts and capability booleans leave this class; subscriber
 * identifiers, line labels, call logs, contacts and message content are deliberately ignored.</p>
 */
final class OppoCallingCapabilities {
    static final String HFP_PACKAGE = "com.android.bluetooth";
    static final String HFP_CLASS = "com.android.bluetooth.hfpclient.HfpClientConnectionService";
    static final String LINKER_PACKAGE = "com.oplus.linker";

    private OppoCallingCapabilities() {
    }

    static boolean hasPhoneStatePermission(Context context) {
        return context != null
                && context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
                == PackageManager.PERMISSION_GRANTED;
    }

    static String linkerVersion(Context context) {
        if (context == null) return "";
        try {
            String version = context.getPackageManager()
                    .getPackageInfo(LINKER_PACKAGE, 0).versionName;
            return version == null ? "" : version;
        } catch (Throwable ignored) {
            return "";
        }
    }

    static Result inspect(Context context) {
        Result result = new Result();
        result.permissionGranted = hasPhoneStatePermission(context);
        result.linkerVersion = linkerVersion(context);
        if (!result.permissionGranted || context == null) return result;
        try {
            TelecomManager telecom = context.getSystemService(TelecomManager.class);
            if (telecom == null) {
                result.error = "telecom unavailable";
                return result;
            }
            result.telecomAvailable = true;
            List<PhoneAccountHandle> handles = telecom.getCallCapablePhoneAccounts();
            if (handles == null) return result;
            result.callCapableAccounts = handles.size();
            for (PhoneAccountHandle handle : handles) {
                if (handle == null || handle.getComponentName() == null) continue;
                String pkg = handle.getComponentName().getPackageName();
                String cls = handle.getComponentName().getClassName();
                PhoneAccount account = null;
                try {
                    account = telecom.getPhoneAccount(handle);
                } catch (Throwable ignored) {
                }
                int capabilities = account == null ? 0 : account.getCapabilities();
                if ((capabilities & PhoneAccount.CAPABILITY_CALL_PROVIDER) != 0) {
                    result.outgoingCapableAccounts++;
                }
                if (HFP_PACKAGE.equals(pkg) && HFP_CLASS.equals(cls)) {
                    result.hfpListed = true;
                    if ((capabilities & PhoneAccount.CAPABILITY_CALL_PROVIDER) != 0) {
                        result.hfpOutgoing = true;
                    }
                }
            }
        } catch (SecurityException denied) {
            result.permissionGranted = false;
            result.error = "permission";
        } catch (Throwable error) {
            result.error = error.getClass().getSimpleName();
        }
        return result;
    }

    static final class Result {
        boolean permissionGranted;
        boolean telecomAvailable;
        int callCapableAccounts;
        int outgoingCapableAccounts;
        boolean hfpListed;
        boolean hfpOutgoing;
        String linkerVersion = "";
        String error = "";
    }
}
