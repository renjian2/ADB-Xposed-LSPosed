package io.github.adbscreenshot;

import android.app.Activity;
import android.os.Build;
import android.view.SurfaceView;
import android.view.Window;
import android.view.WindowManager;

import java.lang.reflect.Method;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import io.github.libxposed.api.XposedInterface;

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

    static void install(AdbScreenshotModule module, ClassLoader classLoader) {
        hookWindowFlags(module);
        hookWindowManagerGlobal(module, classLoader);
        hookSurfaceView(module);
        hookInAppDetection(module);
    }

    private static void hookWindowFlags(AdbScreenshotModule module) {
        try {
            Method setFlags = Window.class.getDeclaredMethod("setFlags", int.class, int.class);
            AdbScreenshotModule.hookMethod(module, setFlags, "Window.setFlags", chain -> {
                int flags = (int) chain.getArg(0);
                int mask = (int) chain.getArg(1);
                if ((flags & FLAG_SECURE) != 0 || (mask & FLAG_SECURE) != 0) {
                    Object[] args = chain.getArgs().toArray();
                    args[0] = flags & ~FLAG_SECURE;
                    args[1] = mask & ~FLAG_SECURE;
                    return chain.proceed(args);
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            module.logError("Failed to hook Window.setFlags", t);
        }

        try {
            Method setAttributes = Window.class.getDeclaredMethod(
                    "setAttributes", WindowManager.LayoutParams.class);
            AdbScreenshotModule.hookMethod(module, setAttributes, "Window.setAttributes", chain -> {
                Object arg = chain.getArg(0);
                if (arg instanceof WindowManager.LayoutParams lp) {
                    lp.flags &= ~FLAG_SECURE;
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            module.logError("Failed to hook Window.setAttributes", t);
        }
    }

    private static void hookWindowManagerGlobal(AdbScreenshotModule module, ClassLoader classLoader) {
        try {
            Class<?> wmg = classLoader.loadClass("android.view.WindowManagerGlobal");
            XposedInterface.Hooker stripParamsHooker = chain -> {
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
                    AdbScreenshotModule.hookMethod(module, m, "WindowManagerGlobal." + name,
                            stripParamsHooker);
                }
            }
        } catch (Throwable t) {
            module.logError("Failed to hook WindowManagerGlobal", t);
        }
    }

    private static void hookSurfaceView(AdbScreenshotModule module) {
        try {
            Method setSecure = SurfaceView.class.getDeclaredMethod("setSecure", boolean.class);
            AdbScreenshotModule.hookMethod(module, setSecure, "SurfaceView.setSecure", chain -> {
                if (Boolean.TRUE.equals(chain.getArg(0))) {
                    Object[] args = chain.getArgs().toArray();
                    args[0] = Boolean.FALSE;
                    return chain.proceed(args);
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            module.logError("Failed to hook SurfaceView.setSecure", t);
        }
    }

    private static void hookInAppDetection(AdbScreenshotModule module) {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                Method reg = Activity.class.getDeclaredMethod(
                        "registerScreenCaptureCallback",
                        Executor.class,
                        Activity.ScreenCaptureCallback.class
                );
                AdbScreenshotModule.hookMethod(module, reg,
                        "Activity.registerScreenCaptureCallback", chain -> null);
            } catch (Throwable t) {
                module.logError("Failed to hook Activity.registerScreenCaptureCallback", t);
            }
        }

        if (Build.VERSION.SDK_INT >= 35) {
            try {
                Class<?> wmi = Class.forName("android.view.WindowManagerImpl");
                Method addCb = wmi.getDeclaredMethod(
                        "addScreenRecordingCallback", Executor.class, Consumer.class);
                AdbScreenshotModule.hookMethod(module, addCb,
                        "WindowManagerImpl.addScreenRecordingCallback", chain -> 0);
            } catch (Throwable t) {
                module.logError("Failed to hook WindowManagerImpl.addScreenRecordingCallback", t);
            }
        }
    }
}
