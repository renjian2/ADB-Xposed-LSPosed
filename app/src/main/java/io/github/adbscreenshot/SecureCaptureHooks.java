package io.github.adbscreenshot;

import android.os.Build;
import android.os.IBinder;
import android.util.ArraySet;
import android.view.Surface;
import android.view.SurfaceControl;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;

import io.github.libxposed.api.XposedInterface;

/**
 * Installs system_server hooks modeled after CaptureSposed and DisableFlagSecure,
 * additionally clearing the SurfaceFlinger SECURE layer flag so standard
 * {@code adb shell screencap} also captures FLAG_SECURE windows without blackouts
 * or triggering screenshot/screen-recording detection callbacks.
 */
final class SecureCaptureHooks {
    private static final int VIRTUAL_DISPLAY_FLAG_SECURE = 4;

    private SecureCaptureHooks() {
    }

    static void install(AdbScreenshotModule module, ClassLoader classLoader) {
        deoptimizeWindowManager(module, classLoader);
        hookWindowSecurity(module, classLoader);
        hookSurfaceControlSetSecure(module, classLoader);
        hookScreenCaptureArgs(module, classLoader);
        hookScreenshotHardwareBuffer(module, classLoader);
        hookVirtualDisplays(module, classLoader);
        hookDetectionCallbacks(module, classLoader);
        hookVendorExtensions(module, classLoader);
    }

    static void installSystemUiHooks(
            AdbScreenshotModule module,
            String packageName,
            ClassLoader classLoader
    ) {
        hookScreenCaptureArgs(module, classLoader);
        hookScreenshotHardwareBuffer(module, classLoader);
        if ("com.android.systemui".equals(packageName)) {
            hookOptionalBoolean(module, classLoader,
                    "com.android.systemui.screenshot.ScreenshotPolicyImpl",
                    "isManagedProfile", false);
        }
        if (packageName.startsWith("com.oplus.") || packageName.startsWith("com.heytap.")) {
            hookOptionalBoolean(module, classLoader,
                    "com.oplus.screenshot.OplusScreenCapture$ScreenshotHardwareBuffer",
                    "containsSecureLayers", false);
        }
        module.logInfo("Installed SystemUI/screenshot hooks for " + packageName);
    }

    private static void deoptimizeWindowManager(AdbScreenshotModule module, ClassLoader classLoader) {
        try {
            deoptimizeNamed(module, classLoader.loadClass("com.android.server.wm.WindowStateAnimator"),
                    "createSurfaceLocked");
            deoptimizeNamed(module, classLoader.loadClass("com.android.server.wm.WindowManagerService"),
                    "relayoutWindow");
            deoptimizeNamed(module, classLoader.loadClass("com.android.server.wm.WindowState"),
                    "setInitialSurfaceControlProperties", "prepareSurfaces");
            for (int i = 0; i < 20; i++) {
                try {
                    Class<?> lambda = classLoader.loadClass(
                            "com.android.server.wm.RootWindowContainer$$ExternalSyntheticLambda" + i);
                    if (BiConsumer.class.isAssignableFrom(lambda)) {
                        deoptimizeNamed(module, lambda, "accept");
                    }
                } catch (ClassNotFoundException ignored) {
                }
                try {
                    Class<?> pred = classLoader.loadClass(
                            "com.android.server.wm.DisplayContent$" + i);
                    if (BiPredicate.class.isAssignableFrom(pred)) {
                        deoptimizeNamed(module, pred, "test");
                    }
                } catch (ClassNotFoundException ignored) {
                }
            }
        } catch (Throwable t) {
            module.logError("Failed to deoptimize system_server methods", t);
        }
    }

    private static void deoptimizeNamed(AdbScreenshotModule module, Class<?> clazz, String... names) {
        for (Method m : clazz.getDeclaredMethods()) {
            for (String name : names) {
                if (name.equals(m.getName())) {
                    module.deoptimize(m);
                }
            }
        }
    }

    private static void hookWindowSecurity(AdbScreenshotModule module, ClassLoader classLoader) {
        // Unconditionally return false from WindowState.isSecureLocked() so SurfaceFlinger
        // does not mark layers as eLayerSecure (allowing `adb shell screencap` to capture them).
        try {
            Class<?> windowState = classLoader.loadClass("com.android.server.wm.WindowState");
            Method isSecureLocked = windowState.getDeclaredMethod("isSecureLocked");
            AdbScreenshotModule.hookMethod(module, isSecureLocked, "isSecureLocked",
                    chain -> Boolean.FALSE);
            module.logInfo("Installed hook: WindowState.isSecureLocked");
        } catch (Throwable t) {
            module.logError("Failed to hook WindowState.isSecureLocked", t);
        }

        try {
            Class<?> wms = classLoader.loadClass("com.android.server.wm.WindowManagerService");
            Method getDisableSecureWindows = wms.getDeclaredMethod("getDisableSecureWindows");
            AdbScreenshotModule.hookMethod(module, getDisableSecureWindows, "getDisableSecureWindows",
                    chain -> Boolean.TRUE);
            module.logInfo("Installed hook: WindowManagerService.getDisableSecureWindows");
        } catch (NoSuchMethodException ignored) {
        } catch (Throwable t) {
            module.logError("Failed to hook WindowManagerService.getDisableSecureWindows", t);
        }
    }

    private static void hookSurfaceControlSetSecure(AdbScreenshotModule module, ClassLoader classLoader) {
        try {
            Class<?> txClass = classLoader.loadClass("android.view.SurfaceControl$Transaction");
            Method setSecure = txClass.getDeclaredMethod(
                    "setSecure", SurfaceControl.class, boolean.class);
            AdbScreenshotModule.hookMethod(module, setSecure, "Transaction.setSecure", chain -> {
                if (Boolean.TRUE.equals(chain.getArg(1))) {
                    Object[] args = chain.getArgs().toArray();
                    args[1] = Boolean.FALSE;
                    return chain.proceed(args);
                }
                return chain.proceed();
            });
            module.logInfo("Installed hook: SurfaceControl.Transaction.setSecure");
        } catch (Throwable t) {
            module.logError("Failed to hook SurfaceControl.Transaction.setSecure", t);
        }
    }

    private static void hookScreenCaptureArgs(AdbScreenshotModule module, ClassLoader classLoader) {
        try {
            Class<?> scClass;
            Class<?> captureArgsClass;
            boolean useSecureContentPolicy = false;

            Class<?> scInternal = tryLoadClass(classLoader, "android.window.ScreenCaptureInternal");
            if (scInternal != null) {
                scClass = scInternal;
                captureArgsClass = classLoader.loadClass("android.window.ScreenCaptureInternal$CaptureArgs");
                useSecureContentPolicy = true;
            } else if (Build.VERSION.SDK_INT >= 34) {
                scClass = classLoader.loadClass("android.window.ScreenCapture");
                captureArgsClass = classLoader.loadClass("android.window.ScreenCapture$CaptureArgs");
            } else {
                scClass = SurfaceControl.class;
                captureArgsClass = classLoader.loadClass("android.view.SurfaceControl$CaptureArgs");
            }

            Field policyField = findField(captureArgsClass,
                    useSecureContentPolicy ? "mSecureContentPolicy" : "mCaptureSecureLayers",
                    "mCaptureSecureLayers");
            if (policyField == null) {
                module.logWarn("No secure policy field found on " + captureArgsClass.getName());
                return;
            }
            policyField.setAccessible(true);
            final boolean isIntField = policyField.getType() == int.class;

            XposedInterface.Hooker captureHooker = chain -> {
                Object captureArgs = chain.getArg(0);
                if (captureArgs != null) {
                    try {
                        policyField.set(captureArgs, isIntField ? 1 : Boolean.TRUE);
                    } catch (Throwable t) {
                        module.logError("Failed to update CaptureArgs", t);
                    }
                }
                return chain.proceed();
            };

            for (Method m : scClass.getDeclaredMethods()) {
                String name = m.getName();
                if ("nativeCaptureDisplay".equals(name) || "nativeCaptureLayers".equals(name)) {
                    AdbScreenshotModule.hookMethod(module, m, name, captureHooker);
                }
            }
            module.logInfo("Installed hook: " + scClass.getSimpleName() + " nativeCapture*");
        } catch (Throwable t) {
            module.logError("Failed to hook ScreenCapture", t);
        }
    }

    private static void hookScreenshotHardwareBuffer(AdbScreenshotModule module, ClassLoader classLoader) {
        String[] candidates = {
                "android.window.ScreenCaptureInternal$ScreenshotHardwareBuffer",
                "android.window.ScreenCapture$ScreenshotHardwareBuffer",
                "android.view.SurfaceControl$ScreenshotHardwareBuffer"
        };
        for (String name : candidates) {
            try {
                Class<?> cls = classLoader.loadClass(name);
                Method m = cls.getDeclaredMethod("containsSecureLayers");
                AdbScreenshotModule.hookMethod(module, m, name + ".containsSecureLayers",
                        chain -> Boolean.FALSE);
                module.logInfo("Installed hook: " + name + ".containsSecureLayers");
            } catch (ClassNotFoundException | NoSuchMethodException ignored) {
            } catch (Throwable t) {
                module.logError("Failed to hook " + name + ".containsSecureLayers", t);
            }
        }
    }

    private static void hookVirtualDisplays(AdbScreenshotModule module, ClassLoader classLoader) {
        try {
            Class<?> dcClass = Build.VERSION.SDK_INT >= 34
                    ? classLoader.loadClass("com.android.server.display.DisplayControl")
                    : SurfaceControl.class;
            String methodName = Build.VERSION.SDK_INT >= 35 ? "createVirtualDisplay" : "createDisplay";
            for (Method m : dcClass.getDeclaredMethods()) {
                Class<?>[] params = m.getParameterTypes();
                if (methodName.equals(m.getName())
                        && params.length >= 2
                        && params[0] == String.class
                        && params[1] == boolean.class) {
                    AdbScreenshotModule.hookMethod(module, m, "DisplayControl." + methodName, chain -> {
                        Object[] args = chain.getArgs().toArray();
                        args[1] = Boolean.TRUE;
                        return chain.proceed(args);
                    });
                }
            }
        } catch (Throwable t) {
            module.logError("Failed to hook DisplayControl", t);
        }

        try {
            Class<?> vda = classLoader.loadClass("com.android.server.display.VirtualDisplayAdapter");
            for (Method m : vda.getDeclaredMethods()) {
                if (!"createVirtualDisplayLocked".equals(m.getName())) {
                    continue;
                }
                Class<?>[] params = m.getParameterTypes();
                int flagsIdx = -1;
                for (int i = 0; i < params.length - 1; i++) {
                    if (params[i] == Surface.class && params[i + 1] == int.class) {
                        flagsIdx = i + 1;
                        break;
                    }
                }
                if (flagsIdx < 0) {
                    continue;
                }
                final int finalFlagsIdx = flagsIdx;
                AdbScreenshotModule.hookMethod(module, m, "createVirtualDisplayLocked", chain -> {
                    if (chain.getArg(2) instanceof Integer uid && uid >= 10000 && chain.getArg(1) == null) {
                        return chain.proceed();
                    }
                    Object rawFlags = chain.getArg(finalFlagsIdx);
                    if (rawFlags instanceof Integer flags) {
                        Object[] args = chain.getArgs().toArray();
                        args[finalFlagsIdx] = flags | VIRTUAL_DISPLAY_FLAG_SECURE;
                        return chain.proceed(args);
                    }
                    return chain.proceed();
                });
            }
        } catch (Throwable t) {
            module.logError("Failed to hook VirtualDisplayAdapter", t);
        }
    }

    private static void hookDetectionCallbacks(AdbScreenshotModule module, ClassLoader classLoader) {
        // From CaptureSposed: suppress screenshot & screen recording detection callbacks.
        try {
            Class<?> wms = classLoader.loadClass("com.android.server.wm.WindowManagerService");
            Method notifyListeners = wms.getDeclaredMethod("notifyScreenshotListeners", int.class);
            AdbScreenshotModule.hookMethod(module, notifyListeners, "notifyScreenshotListeners",
                    chain -> Collections.emptyList());
            module.logInfo("Installed hook: WindowManagerService.notifyScreenshotListeners");
        } catch (Throwable t) {
            module.logError("Failed to hook notifyScreenshotListeners", t);
        }

        if (Build.VERSION.SDK_INT >= 34) {
            try {
                Class<?> atms = classLoader.loadClass("com.android.server.wm.ActivityTaskManagerService");
                Class<?> observer = classLoader.loadClass("android.app.IScreenCaptureObserver");
                Method reg = atms.getDeclaredMethod(
                        "registerScreenCaptureObserver", IBinder.class, observer);
                AdbScreenshotModule.hookMethod(module, reg, "registerScreenCaptureObserver",
                        chain -> null);
            } catch (Throwable t) {
                module.logError("Failed to hook registerScreenCaptureObserver", t);
            }
        }

        if (Build.VERSION.SDK_INT >= 35) {
            try {
                Class<?> wms = classLoader.loadClass("com.android.server.wm.WindowManagerService");
                Class<?> cb = classLoader.loadClass("android.window.IScreenRecordingCallback");
                Method reg = wms.getDeclaredMethod("registerScreenRecordingCallback", cb);
                AdbScreenshotModule.hookMethod(module, reg, "registerScreenRecordingCallback",
                        chain -> Boolean.FALSE);
            } catch (Throwable t) {
                module.logError("Failed to hook registerScreenRecordingCallback", t);
            }

            try {
                Class<?> ctrl = classLoader.loadClass(
                        "com.android.server.wm.ScreenRecordingCallbackController");
                Method dispatch = ctrl.getDeclaredMethod(
                        "dispatchCallbacks", ArraySet.class, boolean.class);
                AdbScreenshotModule.hookMethod(module, dispatch, "dispatchCallbacks", chain -> {
                    Object[] args = chain.getArgs().toArray();
                    args[1] = Boolean.FALSE;
                    return chain.proceed(args);
                });
            } catch (Throwable t) {
                module.logError("Failed to hook ScreenRecordingCallbackController.dispatchCallbacks", t);
            }
        }
    }

    private static void hookVendorExtensions(AdbScreenshotModule module, ClassLoader classLoader) {
        hookOptionalBoolean(module, classLoader,
                "com.android.server.wm.WindowManagerServiceImpl", "notAllowCaptureDisplay", false);
        hookOptionalBoolean(module, classLoader,
                "com.android.server.wm.WmScreenshotController", "canBeScreenshotTarget", true);
        hookOptionalBoolean(module, classLoader,
                "com.android.server.wm.OplusLongshotMainWindow", "hasSecure", false);
    }

    private static void hookOptionalBoolean(
            AdbScreenshotModule module,
            ClassLoader classLoader,
            String className,
            String methodName,
            boolean returnValue
    ) {
        try {
            Class<?> cls = classLoader.loadClass(className);
            for (Method m : cls.getDeclaredMethods()) {
                if (methodName.equals(m.getName())) {
                    AdbScreenshotModule.hookMethod(module, m, className + "." + methodName,
                            chain -> returnValue);
                }
            }
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable t) {
            module.logError("Failed to hook " + className + "." + methodName, t);
        }
    }

    private static Class<?> tryLoadClass(ClassLoader classLoader, String name) {
        try {
            return classLoader.loadClass(name);
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }

    private static Field findField(Class<?> cls, String primary, String fallback) {
        try {
            return cls.getDeclaredField(primary);
        } catch (NoSuchFieldException ignored) {
            try {
                return cls.getDeclaredField(fallback);
            } catch (NoSuchFieldException ignored2) {
                return null;
            }
        }
    }
}
