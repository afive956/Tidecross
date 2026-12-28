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
 *
 * The entry probes below record only booleans/ints (never numbers, names or text) so a real call
 * can show which native precondition stopped the path.
 */
final class CallGuardHooks {
    private static final Uri BRIDGE = Uri.parse("content://" + BridgeProvider.AUTHORITY);
    private static final String HANDLER_CLASS = "g3.c";
    private static final String CALL_CLASS = "com.android.incallui.Call";
    private static final String INFO_CLASS = "g8.b";
    private static final int STATE_INCOMING = 4;
    private static final int STATE_CALL_WAITING = 5;
    private static final int SIM_FALLBACK_SLOT = 0;
    private static volatile boolean lastKnownGuard = false;
    private static volatile boolean hasKnownGuard = false;
    private static volatile boolean sourceLogged = false;

    private CallGuardHooks() {
    }

    static void install(XposedModule module, ClassLoader cl, String process) {
        try {
            TideGuardBeacon.start("com.android.incallui", "call");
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
                    // Content-free diagnostics: record every entry into the native handler.
                    int markType = info == null ? -2 : readIntField(info, "g", -2);
                    boolean guard = context instanceof Context
                            && guardEnabled((Context) context);
                    Boolean iphone = call == null ? null : readBool(call, "isIphoneCall");
                    int state = call == null ? -1 : readInt(call, "getState", -1);
                    int slot = call == null ? -1 : readInt(call, "getSlotId", -1);
                    boolean contactNull = true;
                    boolean queryTimeout = false;
                    boolean penetrated = false;
                    if (call != null) {
                        try {
                            contactInfo = callNoArgs(call, "getContactInfo");
                        } catch (Throwable probeError) {
                            contactInfo = null;
                        }
                        contactNull = contactInfo == null;
                        if (contactInfo != null) {
                            queryTimeout = readBoolField(contactInfo, "isQueryTimeOut", false);
                            penetrated = readBoolField(contactInfo, "isPenetratedIncomingCall", false);
                        }
                    }
                    WatchDiagnosticModule.guardLog(Log.INFO,
                            "[callguard] enter guard=" + guard + " iphone=" + iphone
                                    + " state=" + state + " slot=" + slot
                                    + " contactNull=" + contactNull + " markType=" + markType
                                    + " timeout=" + queryTimeout + " penetrated=" + penetrated
                                    + " infoSlot=" + (info == null ? -2 : readIntField(info, "m", -2))
                                    + " queryState=" + (info == null ? -2 : readIntField(info, "l", -2)),
                            null);

                    if (guard && Boolean.TRUE.equals(iphone)
                            && (state == STATE_INCOMING || state == STATE_CALL_WAITING)
                            && contactInfo != null) {
                        Field markTypeField = info.getClass().getField("g");
                        markTypeField.setAccessible(true);
                        if (markType > 0) {
                            slotField = info.getClass().getField("m");
                            slotField.setAccessible(true);
                            oldSlot = slotField.getInt(info);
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
                        } else {
                            WatchDiagnosticModule.guardLog(Log.INFO,
                                    "[callguard] skip: markType not positive, type=" + markType, null);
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
            WatchDiagnosticModule.hookOk();
            WatchDiagnosticModule.guardLog(Log.INFO,
                    "[callguard] hook-ok g3.c#i process=" + process, null);
        } catch (Throwable error) {
            WatchDiagnosticModule.hookMiss();
            WatchDiagnosticModule.guardLog(Log.WARN, "[callguard] hook-miss g3.c#i", error);
        }

        // Entry probes: tell "the late path never ran" apart from "the late path ran and a
        // condition failed". Both hooks always call through unchanged and only log counts/flags.
        try {
            Class<?> handler = Class.forName(HANDLER_CLASS, false, cl);
            Class<?> callClass = Class.forName(CALL_CLASS, false, cl);
            Class<?> infoClass = Class.forName(INFO_CLASS, false, cl);

            Method lateResult = handler.getDeclaredMethod("e", infoClass);
            lateResult.setAccessible(true);
            module.hook(lateResult).intercept(chain -> {
                Object info = chain.getArg(0);
                WatchDiagnosticModule.guardLog(Log.INFO,
                        "[callguard] late-result e queryState="
                                + (info == null ? -2 : readIntField(info, "l", -2))
                                + " markType=" + (info == null ? -2 : readIntField(info, "g", -2))
                                + " count=" + (info == null ? -2 : readIntField(info, "h", -2))
                                + " infoSlot=" + (info == null ? -2 : readIntField(info, "m", -2)), null);
                return chain.proceed();
            });

            Method incomingCall = handler.getDeclaredMethod("f", callClass);
            incomingCall.setAccessible(true);
            module.hook(incomingCall).intercept(chain -> {
                Object call = chain.getArg(0);
                WatchDiagnosticModule.guardLog(Log.INFO,
                        "[callguard] incoming-call f iphone="
                                + (call == null ? null : readBool(call, "isIphoneCall"))
                                + " state=" + (call == null ? -1 : readInt(call, "getState", -1)), null);
                return chain.proceed();
            });
            WatchDiagnosticModule.hookOk();
            WatchDiagnosticModule.guardLog(Log.INFO,
                    "[callguard] entry probes ok process=" + process, null);
        } catch (Throwable error) {
            WatchDiagnosticModule.hookMiss();
            WatchDiagnosticModule.guardLog(Log.WARN, "[callguard] entry probes miss", error);
        }

        // Readiness probes: g3.l.i is the contacts/yellow-page/whitelist query callback and
        // g3.l.w is the "all three ready" gate that fires g3.c.e(yellowPageInfo). Recording the
        // query-state integers shows whether an iPhone call ever reaches that gate at all.
        try {
            Class<?> callback = Class.forName("g3.l", false, cl);
            Class<?> entryClass = Class.forName(
                    "com.android.incallui.ContactInfoCache$ContactCacheEntry", false, cl);
            Method queryUpdate = callback.getDeclaredMethod(
                    "i", String.class, entryClass, int.class, boolean.class);
            queryUpdate.setAccessible(true);
            module.hook(queryUpdate).intercept(chain -> {
                Object entry = chain.getArg(1);
                WatchDiagnosticModule.guardLog(Log.INFO,
                        "[callguard] query-update i which=" + chain.getArg(2)
                                + " flag=" + chain.getArg(3) + " entry=" + entryFlags(entry), null);
                return chain.proceed();
            });
            Method readyGate = callback.getDeclaredMethod("w", String.class, entryClass);
            readyGate.setAccessible(true);
            module.hook(readyGate).intercept(chain -> {
                Object entry = chain.getArg(1);
                WatchDiagnosticModule.guardLog(Log.INFO,
                        "[callguard] ready-gate w entry=" + entryFlags(entry), null);
                return chain.proceed();
            });
            WatchDiagnosticModule.hookOk();
            WatchDiagnosticModule.guardLog(Log.INFO,
                    "[callguard] readiness probes ok process=" + process, null);
        } catch (Throwable error) {
            WatchDiagnosticModule.hookMiss();
            WatchDiagnosticModule.guardLog(Log.WARN, "[callguard] readiness probes miss", error);
        }
    }

    /** Query-state integers only: no number, name or text leaves the entry. */
    private static String entryFlags(Object entry) {
        if (entry == null) return "null";
        String contactState = String.valueOf(readIntField(entry, "contactQueryState", -2));
        String yellowState = String.valueOf(readIntField(entry, "yellowPageQueryState", -2));
        String whiteState = String.valueOf(readIntField(entry, "whiteListQueryState", -2));
        String markType = "?";
        String infoQuery = "?";
        try {
            Field infoField = entry.getClass().getField("yellowPageInfo");
            infoField.setAccessible(true);
            Object info = infoField.get(entry);
            if (info != null) {
                markType = String.valueOf(readIntField(info, "g", -2));
                infoQuery = String.valueOf(readIntField(info, "l", -2));
            }
        } catch (Throwable ignored) {
        }
        return "{contactQ=" + contactState + ",yellowQ=" + yellowState
                + ",whiteQ=" + whiteState + ",mark=" + markType + ",markQ=" + infoQuery
                + ",timeout=" + readBoolField(entry, "isQueryTimeOut", false)
                + ",penetrated=" + readBoolField(entry, "isPenetratedIncomingCall", false)
                + ",whiteNumber=" + readBoolField(entry, "isWhiteListNumber", false)
                + ",contact=" + (readIntField(entry, "person_id", -1) != -1) + "}";
    }

    private static boolean guardEnabled(Context context) {
        Boolean direct = TideModulePrefs.readBoolean("call_guard_enabled");
        if (direct != null) {
            lastKnownGuard = direct;
            hasKnownGuard = true;
            logConfigSource("xshared");
            return direct;
        }
        try {
            Bundle config = context.getContentResolver().call(BRIDGE, "get_config", null, null);
            if (config != null) {
                boolean value = config.getBoolean("call_guard_enabled", false);
                lastKnownGuard = value;
                hasKnownGuard = true;
                logConfigSource("provider");
                return value;
            }
        } catch (Throwable ignored) {
        }
        logConfigSource(hasKnownGuard ? "cache" : "unavailable");
        return hasKnownGuard && lastKnownGuard;
    }

    private static void logConfigSource(String source) {
        if (sourceLogged) return;
        sourceLogged = true;
        WatchDiagnosticModule.guardLog(Log.INFO, "[callguard] config source=" + source, null);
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

    /** Never throws; returns null when the probe fails. */
    private static Boolean readBool(Object target, String methodName) {
        try {
            Object value = callNoArgs(target, methodName);
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (Throwable error) {
            return null;
        }
    }

    private static int readInt(Object target, String methodName, int fallback) {
        try {
            Object value = callNoArgs(target, methodName);
            return value instanceof Number ? ((Number) value).intValue() : fallback;
        } catch (Throwable error) {
            return fallback;
        }
    }

    private static int readIntField(Object target, String fieldName, int fallback) {
        try {
            Field field = target.getClass().getField(fieldName);
            field.setAccessible(true);
            return field.getInt(target);
        } catch (Throwable error) {
            return fallback;
        }
    }

    private static boolean readBoolField(Object target, String fieldName, boolean fallback) {
        try {
            Field field = target.getClass().getField(fieldName);
            field.setAccessible(true);
            return field.getBoolean(target);
        } catch (Throwable error) {
            return fallback;
        }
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
