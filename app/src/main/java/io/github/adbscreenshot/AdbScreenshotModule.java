package io.github.adbscreenshot;

import android.app.Activity;
import android.app.AlertDialog;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.List;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * LSPosed module entry point enabling unrestricted ADB screenshots (via both
 * `cmd window screenshot` and standard `screencap`) without triggering capture detection.
 */
public final class AdbScreenshotModule extends XposedModule {
    static final String TAG = "AdbScreenshot";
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
        if (param.isFirstPackage() && "io.github.adbscreenshot".equals(param.getPackageName())) {
            try {
                Method onResume = Activity.class.getDeclaredMethod("onResume");
                hook(onResume).intercept(chain -> {
                    Activity activity = (Activity) chain.getThisObject();
                    if (activity != null) {
                        new AlertDialog.Builder(activity)
                                .setTitle("ADB Screenshot")
                                .setMessage("Incorrect module scope. Remove this app from LSPosed scope and keep only System Framework.")
                                .setCancelable(false)
                                .setPositiveButton("OK", (d, w) -> System.exit(0))
                                .show();
                    }
                    return chain.proceed();
                });
            } catch (Throwable ignored) {
            }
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
