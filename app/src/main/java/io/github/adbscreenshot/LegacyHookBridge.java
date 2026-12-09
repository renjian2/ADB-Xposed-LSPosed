package io.github.adbscreenshot;

import android.util.Log;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * {@link HookBridge} backed by legacy {@code de.robv.android.xposed.XposedBridge} (API 82),
 * used by LSPatch and older Xposed frameworks.
 */
final class LegacyHookBridge implements HookBridge {
    @Override
    public void hook(Method method, String id, Callback callback) {
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                boolean[] proceeded = {false};
                Invocation invocation = new Invocation() {
                    @Override
                    public Object getThisObject() {
                        return param.thisObject;
                    }

                    @Override
                    public Object getArg(int index) {
                        return param.args[index];
                    }

                    @Override
                    public Object[] getArgs() {
                        return param.args != null ? param.args.clone() : new Object[0];
                    }

                    @Override
                    public Object proceed() {
                        proceeded[0] = true;
                        return null;
                    }

                    @Override
                    public Object proceed(Object[] args) {
                        proceeded[0] = true;
                        if (args != null && param.args != null) {
                            System.arraycopy(args, 0, param.args, 0,
                                    Math.min(args.length, param.args.length));
                        }
                        return null;
                    }
                };
                Object result = callback.handle(invocation);
                if (!proceeded[0]) {
                    param.setResult(result);
                }
            }
        });
    }

    @Override
    public void logInfo(String msg) {
        Log.i(AdbScreenshotModule.TAG, msg);
        XposedBridge.log("[" + AdbScreenshotModule.TAG + "] " + msg);
    }

    @Override
    public void logError(String msg, Throwable t) {
        Log.e(AdbScreenshotModule.TAG, msg, t);
        XposedBridge.log("[" + AdbScreenshotModule.TAG + "] ERROR: " + msg);
        if (t != null) {
            XposedBridge.log(t);
        }
    }
}
