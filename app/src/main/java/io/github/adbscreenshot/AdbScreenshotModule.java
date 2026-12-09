package io.github.adbscreenshot;

import android.app.Activity;
import android.app.AlertDialog;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.libxposed.api.XposedModule;

/**
 * LSPosed / LSPatch module entry point enabling unrestricted screenshots via both
 * ADB ({@code cmd window screenshot} and {@code screencap}) and offline Power + Volume Down
 * without triggering capture detection.
 */
public final class AdbScreenshotModule extends XposedModule {
    static final String TAG = "AdbScreenshot";
    private static final Set<String> SYSTEM_UI_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.systemui",
            "com.miui.screenshot",
            "com.oplus.screenshot",
            "com.oplus.appplatform",
            "com.flyme.systemuiex",
            "com.oplus.screenrecorder"
    ));
    private static volatile AdbScreenshotModule instance;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        instance = this;
        logInfo("Module loaded in " + param.getProcessName()
                + " (systemServer=" + param.isSystemServer()
                + ", api=" + getApiVersion() + ")");
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        instance = this;
        installSystemServerHooks(param.getClassLoader());
    }

    @Override
    public boolean onHotReloading(HotReloadingParam param) {
        return true;
    }

    @Override
    public void onHotReloaded(HotReloadedParam param) {
        instance = this;
        List<HookHandle> oldHandles = param.getOldHookHandles();
        ClassLoader sysClassLoader = null;
        for (HookHandle handle : oldHandles) {
            if (sysClassLoader == null) {
                sysClassLoader = handle.getExecutable().getDeclaringClass().getClassLoader();
            }
            handle.unhook();
        }
        if (!param.isSystemServer()) {
            logWarn("Hot reload skipped: not system_server");
            return;
        }
        if (sysClassLoader == null) {
            sysClassLoader = Thread.currentThread().getContextClassLoader();
        }
        if (sysClassLoader != null) {
            installSystemServerHooks(sysClassLoader);
            logInfo("Hot reload completed successfully");
        } else {
            logError("Hot reload failed: system_server ClassLoader unavailable", null);
        }
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (!param.isFirstPackage()) {
            return;
        }
        String packageName = param.getPackageName();
        if ("io.github.adbscreenshot".equals(packageName)) {
            try {
                Method onResume = Activity.class.getDeclaredMethod("onResume");
                hook(onResume).intercept(chain -> {
                    Activity activity = (Activity) chain.getThisObject();
                    if (activity != null) {
                        new AlertDialog.Builder(activity)
                                .setTitle("ADB Screenshot")
                                .setMessage("Remove this module app from LSPosed scope.")
                                .setCancelable(false)
                                .setPositiveButton("OK", (d, w) -> System.exit(0))
                                .show();
                    }
                    return chain.proceed();
                });
            } catch (Throwable ignored) {
            }
            return;
        }

        if (SYSTEM_UI_PACKAGES.contains(packageName)) {
            SecureCaptureHooks.installSystemUiHooks(this, packageName, param.getClassLoader());
            return;
        }

        if (!"android".equals(packageName)) {
            AppCaptureHooks.install(new ModernHookBridge(this), param.getClassLoader());
            logInfo("Installed app-level capture bypass hooks in " + packageName);
        }
    }

    private void installSystemServerHooks(ClassLoader classLoader) {
        ShellCommandHooks.install(this, classLoader);
        SecureCaptureHooks.install(this, classLoader);
    }

    static HookHandle hookMethod(XposedModule module, Method method, String id, Hooker hooker) {
        HookBuilder builder = module.hook(method);
        if (module.getApiVersion() >= 102 && id != null) {
            builder.setId(id);
        }
        return builder.intercept(hooker);
    }

    void logInfo(String msg) {
        log(Log.INFO, TAG, msg);
    }

    void logWarn(String msg) {
        log(Log.WARN, TAG, msg);
    }

    void logError(String msg, Throwable t) {
        if (t != null) {
            log(Log.ERROR, TAG, msg, t);
        } else {
            log(Log.ERROR, TAG, msg);
        }
    }

    static AdbScreenshotModule getInstance() {
        return instance;
    }
}
