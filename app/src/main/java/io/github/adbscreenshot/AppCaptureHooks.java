package io.github.adbscreenshot;

import android.app.Activity;
import android.os.Build;
import android.view.SurfaceView;
import android.view.Window;
import android.view.WindowManager;

import java.lang.reflect.Method;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * App-process hooks that strip {@link WindowManager.LayoutParams#FLAG_SECURE} and suppress
 * in-app screenshot / screen-recording callbacks. Works when injected into a target app via
 * rootless LSPatch (+ Shizuku) or when scoped directly in LSPosed, enabling offline
 * Power + Volume Down screenshots (and unrooted {@code adb shell screencap}) on patched apps.
 */
final class AppCaptureHooks {
    private static final int FLAG_SECURE = WindowManager.LayoutParams.FLAG_SECURE;

    private AppCaptureHooks() {
    }

    static void install(HookBridge bridge, ClassLoader classLoader) {
        hookWindowFlags(bridge);
        hookWindowManagerGlobal(bridge, classLoader);
        hookSurfaceView(bridge);
        hookInAppDetection(bridge);
    }

    private static void hookWindowFlags(HookBridge bridge) {
        try {
            Method setFlags = Window.class.getDeclaredMethod("setFlags", int.class, int.class);
            bridge.hook(setFlags, "Window.setFlags", chain -> {
                int flags = (int) chain.getArg(0);
                int mask = (int) chain.getArg(1);
                if ((flags & FLAG_SECURE) != 0 || (mask & FLAG_SECURE) != 0) {
                    Object[] args = chain.getArgs();
                    args[0] = flags & ~FLAG_SECURE;
                    args[1] = mask & ~FLAG_SECURE;
                    return chain.proceed(args);
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            bridge.logError("Failed to hook Window.setFlags", t);
        }

        try {
            Method setAttributes = Window.class.getDeclaredMethod(
                    "setAttributes", WindowManager.LayoutParams.class);
            bridge.hook(setAttributes, "Window.setAttributes", chain -> {
                Object arg = chain.getArg(0);
                if (arg instanceof WindowManager.LayoutParams lp) {
                    lp.flags &= ~FLAG_SECURE;
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            bridge.logError("Failed to hook Window.setAttributes", t);
        }
    }

    private static void hookWindowManagerGlobal(HookBridge bridge, ClassLoader classLoader) {
        try {
            Class<?> wmg = classLoader.loadClass("android.view.WindowManagerGlobal");
            HookBridge.Callback stripParamsHooker = chain -> {
                for (Object arg : chain.getArgs()) {
                    if (arg instanceof WindowManager.LayoutParams lp) {
                        lp.flags &= ~FLAG_SECURE;
                    }
                }
                return chain.proceed();
            };
            for (Method m : wmg.getDeclaredMethods()) {
                String name = m.getName();
                if ("addView".equals(name) || "updateViewLayout".equals(name)) {
                    bridge.hook(m, "WindowManagerGlobal." + name, stripParamsHooker);
                }
            }
        } catch (Throwable t) {
            bridge.logError("Failed to hook WindowManagerGlobal", t);
        }
    }

    private static void hookSurfaceView(HookBridge bridge) {
        try {
            Method setSecure = SurfaceView.class.getDeclaredMethod("setSecure", boolean.class);
            bridge.hook(setSecure, "SurfaceView.setSecure", chain -> {
                if (Boolean.TRUE.equals(chain.getArg(0))) {
                    Object[] args = chain.getArgs();
                    args[0] = Boolean.FALSE;
                    return chain.proceed(args);
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            bridge.logError("Failed to hook SurfaceView.setSecure", t);
        }
    }

    private static void hookInAppDetection(HookBridge bridge) {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                Method reg = Activity.class.getDeclaredMethod(
                        "registerScreenCaptureCallback",
                        Executor.class,
                        Activity.ScreenCaptureCallback.class
                );
                bridge.hook(reg, "Activity.registerScreenCaptureCallback", chain -> null);
            } catch (Throwable t) {
                bridge.logError("Failed to hook Activity.registerScreenCaptureCallback", t);
            }
        }

        if (Build.VERSION.SDK_INT >= 35) {
            try {
                Class<?> wmi = Class.forName("android.view.WindowManagerImpl");
                Method addCb = wmi.getDeclaredMethod(
                        "addScreenRecordingCallback", Executor.class, Consumer.class);
                bridge.hook(addCb, "WindowManagerImpl.addScreenRecordingCallback", chain -> 0);
            } catch (Throwable t) {
                bridge.logError("Failed to hook WindowManagerImpl.addScreenRecordingCallback", t);
            }
        }
    }
}
