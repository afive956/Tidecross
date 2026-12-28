package org.oppobridge.diagnostic;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Lets OPPO's own iPhone incoming-call interception path run again.
 *
 * OPPO Phone still receives and displays the native number-recognition result for iPhone/HFP
 * calls, and its late-yellow-page handler already knows how to apply the system harassment rules
 * and reject the call. That handler refuses to act unless the call has a SIM slot and the Telecom
 * "intercept query timeout" flag. HFP calls have neither. With the user's explicit Tidecross
 * switch on, this hook supplies those missing local values only while the native handler runs,
 * then restores them. It never reads or alters a number database, never adds a network request,
 * and never touches non-iPhone calls.
 */
final class CallGuardHooks {
    private static final Uri BRIDGE = Uri.parse("content://" + BridgeProvider.AUTHORITY);
    private static final String HANDLER_CLASS = "g3.c";
    private static final String CALL_CLASS = "com.android.incallui.Call";
    private static final String INFO_CLASS = "g8.b";
    private static final int STATE_INCOMING = 4;
    private static final int STATE_CALL_WAITING = 5;
    private static final int SIM_FALLBACK_SLOT = 0;

    private CallGuardHooks() {
    }

    static void install(XposedModule module, ClassLoader cl, String process) {
        try {
            Class<?> handler = Class.forName(HANDLER_CLASS, false, cl);
            Class<?> callClass = Class.forName(CALL_CLASS, false, cl);
            Class<?> infoClass = Class.forName(INFO_CLASS, false, cl);
            Method target = handler.getDeclaredMethod("i", Context.class, callClass, infoClass);
            target.setAccessible(true);
            module.hook(target).intercept(chain -> {
                Object context = chain.getArg(0);
                Object call = chain.getArg(1);
                Object info = chain.getArg(2);
                Field slotField = null;
                Field timeoutField = null;
                Object contactInfo = null;
                int oldSlot = -1;
                boolean restoreSlot = false;
                boolean changedTimeout = false;
                try {
                    if (context instanceof Context && call != null && info != null
                            && guardEnabled((Context) context)
                            && isRingingIphone(call)) {
                        contactInfo = callNoArgs(call, "getContactInfo");
                        if (contactInfo != null) {
                            Field markTypeField = info.getClass().getField("g");
                            markTypeField.setAccessible(true);
                            int markType = markTypeField.getInt(info);
                            if (markType > 0) {
                                slotField = info.getClass().getField("m");
                                slotField.setAccessible(true);
                                oldSlot = slotField.getInt(info);
                                int slot = ((Number) callNoArgs(call, "getSlotId")).intValue();
                                if (oldSlot != 0 && oldSlot != 1) {
                                    // Let OPPO's c() resolve a real SIM slot (including the
                                    // "SIM 2 uses SIM 1 rules" mapping). Only provide a fallback
                                    // when the HFP call has no SIM slot at all.
                                    restoreSlot = true;
                                    if (slot != 0 && slot != 1) {
                                        slotField.setInt(info, SIM_FALLBACK_SLOT);
                                        slot = SIM_FALLBACK_SLOT;
                                    }
                                }
                                timeoutField = contactInfo.getClass().getField("isQueryTimeOut");
                                timeoutField.setAccessible(true);
                                if (!timeoutField.getBoolean(contactInfo)) {
                                    timeoutField.setBoolean(contactInfo, true);
                                    changedTimeout = true;
                                }
                                WatchDiagnosticModule.guardLog(Log.INFO,
                                        "[callguard] enabling native intercept path for iPhone call type="
                                                + markType + " slot=" + slot, null);
                            }
                        }
                    }
                } catch (Throwable error) {
                    restore(info, slotField, oldSlot, restoreSlot, timeoutField, contactInfo, changedTimeout);
                    restoreSlot = false;
                    changedTimeout = false;
                    WatchDiagnosticModule.guardLog(Log.WARN, "[callguard] prepare failed safely", error);
                }
                try {
                    return chain.proceed();
                } finally {
                    restore(info, slotField, oldSlot, restoreSlot, timeoutField, contactInfo, changedTimeout);
                }
            });
            WatchDiagnosticModule.guardLog(Log.INFO,
                    "[callguard] hook-ok g3.c#i process=" + process, null);
        } catch (Throwable error) {
            WatchDiagnosticModule.guardLog(Log.WARN, "[callguard] hook-miss g3.c#i", error);
        }
    }

    private static boolean guardEnabled(Context context) {
        try {
            Bundle config = context.getContentResolver().call(BRIDGE, "get_config", null, null);
            return config != null && config.getBoolean("call_guard_enabled", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isRingingIphone(Object call) throws Exception {
        Object isIphone = callNoArgs(call, "isIphoneCall");
        if (!Boolean.TRUE.equals(isIphone)) return false;
        int state = ((Number) callNoArgs(call, "getState")).intValue();
        return state == STATE_INCOMING || state == STATE_CALL_WAITING;
    }

    private static Object callNoArgs(Object target, String name) throws Exception {
        Method method = target.getClass().getMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static void restore(Object info, Field slotField, int oldSlot, boolean restoreSlot,
                                Field timeoutField, Object contactInfo, boolean changedTimeout) {
        if (restoreSlot && info != null && slotField != null) {
            try {
                slotField.setInt(info, oldSlot);
            } catch (Throwable ignored) {
            }
        }
        if (changedTimeout && timeoutField != null && contactInfo != null) {
            try {
                timeoutField.setBoolean(contactInfo, false);
            } catch (Throwable ignored) {
            }
        }
    }
}
