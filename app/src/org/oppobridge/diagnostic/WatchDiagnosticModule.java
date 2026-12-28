package org.oppobridge.diagnostic;

import android.app.Application;
import android.content.Intent;
import android.util.Log;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

/**
 * Independent libxposed module for Tidecross: OPPO Health Apple Watch guard hooks, OPPO Linker
 * notification gates and the native-number iPhone call guard.
 *
 * This is an independently written reimplementation informed by observed behavior; it is not a
 * formal clean-room process because the original project's source was studied for analysis.
 * It does not copy MiLink Bridge code. Diagnostic interceptors call the original method and only
 * record which candidate callback the installed OPPO Health build actually executes; the later
 * WatchGuard feature only performs explicit user-enabled reconnection and state reporting.
 *
 * Candidate names come from offline analysis of com.heytap.health 6.11.10_611314d_261125.
 * Newer builds may rename them; misses are expected and must be re-mapped on the real device.
 */
public final class WatchDiagnosticModule extends XposedModule {
    private static final String TAG = "OPPOWatchBridge";
    private static final String TARGET_PACKAGE = "com.heytap.health";
    private static final String LINKER_PACKAGE = "com.oplus.linker";
    private static final String INCALLUI_PACKAGE = "com.android.incallui";
    private static volatile WatchDiagnosticModule instance;
    private int installed;
    private int missed;

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        try {
            instance = this;
            if (!param.isFirstPackage()) return;
            ClassLoader cl = param.getDefaultClassLoader();
            String process = Application.getProcessName();
            if (LINKER_PACKAGE.equals(param.getPackageName())) {
                emit("module loaded package=" + LINKER_PACKAGE + " process=" + process);
                LinkerNotificationHooks.install(this, cl, process);
                return;
            }
            if (INCALLUI_PACKAGE.equals(param.getPackageName())) {
                emit("module loaded package=" + INCALLUI_PACKAGE + " process=" + process);
                CallGuardHooks.install(this, cl, process);
                return;
            }
            if (!TARGET_PACKAGE.equals(param.getPackageName())) return;
            emit("module loaded package=" + TARGET_PACKAGE + " process=" + process);
            if (process == null || !process.endsWith(":transport")) {
                emit("idle non-transport process=" + process);
                return;
            }

            // OPPO Wearable LinkService SDK callbacks used by OPPO Health's WatchController.
            hookAll(cl, "com.heytap.health.linkage.watch.m", "onPeerConnected", 1, Arg.GENERIC);
            hookAll(cl, "com.heytap.health.linkage.watch.m", "onPeerDisconnected", 1, Arg.GENERIC);

            // PantaConnect callback owned by the Apple Watch (iWatch) connector.
            // onConnectionInitiated(DisplayDevice) has one parameter in 6.11.10 and 6.13.3.
            hookAll(cl, "com.heytap.health.oaf.impl.h", "onConnectionInitiated", 1, Arg.CONNECTION);
            hookAll(cl, "com.heytap.health.oaf.impl.h", "onConnectionSuccess", 2, Arg.CONNECTION);
            hookAll(cl, "com.heytap.health.oaf.impl.h", "onConnectionFailure", 2, Arg.CONNECTION);

            // Native Apple Watch request/timeout-path methods. Observe only; never call f() ourselves.
            String appleConnector = "com.heytap.health.oaf.impl.i";
            hookAll(cl, appleConnector, "f", 3, Arg.GENERIC);
            hookAll(cl, appleConnector, "g", 2, Arg.GENERIC);
            hookAll(cl, appleConnector, "b", 1, Arg.GENERIC);
            hookAll(cl, appleConnector, "e", 2, Arg.GENERIC);
            hookAll(cl, appleConnector, "d", 1, Arg.GENERIC);

            // Native OAF reconnect broadcast. Logs the action and remoteDeviceId only.
            hookAll(cl, "com.heytap.health.oaf.OafReconnectReceiver", "onReceive", 2, Arg.INTENT);

            emit("hook summary installed=" + installed + " missed=" + missed + " process=" + process);
            WatchGuard.start(null);
        } catch (Throwable error) {
            emitError("onPackageLoaded failed", error);
        }
    }

    private enum Arg { GENERIC, CONNECTION, INTENT }

    private interface Describer {
        String describe(Object[] args, Object result, Throwable failure);
    }

    private void hookAll(ClassLoader cl, String className, String methodName, int parameterCount, Arg kind) {
        try {
            Class<?> owner = Class.forName(className, false, cl);
            int found = 0;
            for (Method method : owner.getDeclaredMethods()) {
                if (!methodName.equals(method.getName()) || method.getParameterCount() != parameterCount) continue;
                found++;
                try {
                    hook(method).intercept(chain -> {
                        long started = android.os.SystemClock.elapsedRealtime();
                        Object result = null;
                        Throwable failure = null;
                        try {
                            result = chain.proceed();
                        } catch (Throwable error) {
                            failure = error;
                            throw error;
                        } finally {
                            try {
                                List<Object> chainArgs = chain.getArgs();
                                Object[] args = chainArgs.toArray(new Object[0]);
                                String detail = describeArgs(kind, args, result, failure);
                                emit(methodName + " " + detail + " elapsedMs="
                                        + (android.os.SystemClock.elapsedRealtime() - started));
                                WatchGuard.observe(className, methodName, args, result, failure);
                            } catch (Throwable logError) {
                                emitError("arg logging failed for " + methodName, logError);
                            }
                        }
                        return result;
                    });
                    installed++;
                    emit("hook-ok " + className + "#" + methodName + "/" + parameterCount
                            + " static=" + Modifier.isStatic(method.getModifiers()));
                } catch (Throwable error) {
                    emitError("hook-fail " + className + "#" + methodName, error);
                    missed++;
                }
            }
            if (found == 0) {
                missed++;
                emit("hook-miss " + className + "#" + methodName + "/" + parameterCount + " not found");
            }
        } catch (Throwable error) {
            missed++;
            emit("hook-miss " + className + " (" + error.getClass().getSimpleName() + ")");
        }
    }

    private static String describeArgs(Arg kind, Object[] args, Object result, Throwable failure) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < args.length; i++) {
            if (i > 0) out.append(' ');
            out.append("arg").append(i).append('=').append(describeOne(kind, args[i]));
        }
        if (failure != null) {
            out.append(" threw=").append(failure.getClass().getName());
            if (failure.getMessage() != null) out.append(" msg=").append(shorten(failure.getMessage(), 160));
        } else {
            out.append(" result=").append(describeOne(Arg.GENERIC, result));
        }
        return out.toString();
    }

    private static String describeOne(Arg kind, Object value) {
        if (value == null) return "null";
        try {
            if (kind == Arg.INTENT && value instanceof Intent) {
                Intent intent = (Intent) value;
                return "Intent{action=" + intent.getAction() + ", remoteDeviceId="
                        + shorten(intent.getStringExtra("remoteDeviceId"), 160) + "}";
            }
            if (value instanceof Boolean || value instanceof Number) return String.valueOf(value);
            if (value instanceof String) return "\"" + shorten((String) value, 160) + "\"";
            if (value instanceof Throwable) {
                Throwable t = (Throwable) value;
                return "Throwable{" + t.getClass().getName() + ", msg=" + shorten(t.getMessage(), 200) + "}";
            }
            // Node objects appear in link-service callbacks. Read only public getters; never log getExtra()
            // because it contains PantaConnect keys/secrets.
            if (value.getClass().getSimpleName().equals("Node")) {
                return "Node{nodeId=" + shorten(callString(value, "getNodeId"), 140)
                        + ", errorCode=" + callString(value, "getErrorCode")
                        + ", name=" + shorten(callString(value, "getDisplayName"), 100) + "}";
            }
            if (value instanceof Class) return "Class{" + ((Class<?>) value).getName() + "}";
            // Avoid toString() on framework objects: it may include device ids or credentials.
            if (kind == Arg.CONNECTION) return "ConnArg{" + value.getClass().getName() + "}";
            return "Object{" + value.getClass().getName() + "}";
        } catch (Throwable error) {
            return "Unprintable{" + value.getClass().getSimpleName() + "}";
        }
    }

    private static String callString(Object target, String methodName) {
        try {
            Method method = target.getClass().getMethod(methodName);
            method.setAccessible(true);
            Object value = method.invoke(target);
            return value == null ? "null" : shorten(String.valueOf(value), 160);
        } catch (Throwable error) {
            return "?";
        }
    }

    private static String shorten(String value, int max) {
        if (value == null) return "null";
        String singleLine = value.replace('\n', ' ').replace('\r', ' ');
        return singleLine.length() <= max ? singleLine : singleLine.substring(0, max) + "…";
    }

    private void emit(String message) {
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {
        }
        try {
            log(Log.INFO, TAG, message);
        } catch (Throwable ignored) {
        }
    }

    private void emitError(String message, Throwable error) {
        try {
            Log.e(TAG, message, error);
        } catch (Throwable ignored) {
        }
        try {
            log(Log.ERROR, TAG, message, error);
        } catch (Throwable ignored) {
        }
    }

    /** Log through the module instance as well, so guard events appear in both logcat and LSPosed logs. */
    static void guardLog(int priority, String message, Throwable error) {
        WatchDiagnosticModule module = instance;
        if (module == null) return;
        if (error == null) module.emit(message);
        else module.emitError(message, error);
    }
}
