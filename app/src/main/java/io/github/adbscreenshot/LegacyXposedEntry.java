package io.github.adbscreenshot;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Legacy Xposed API (API 82) entry point for LSPatch (+ Shizuku) and older Xposed frameworks.
 * Modern LSPosed (API 101/102) uses {@link AdbScreenshotModule} via {@code META-INF/xposed/java_init.list}.
 */
public final class LegacyXposedEntry implements IXposedHookLoadPackage {
    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!lpparam.isFirstApplication) {
            return;
        }
        String packageName = lpparam.packageName;
        if ("io.github.adbscreenshot".equals(packageName) || "android".equals(packageName)) {
            return;
        }
        LegacyHookBridge bridge = new LegacyHookBridge();
        AppCaptureHooks.install(bridge, lpparam.classLoader);
        bridge.logInfo("Installed legacy app-level capture bypass hooks in " + packageName);
    }
}
