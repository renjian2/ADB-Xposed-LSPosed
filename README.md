# ADB-Xposed-LSPosed

An LSPosed module (libxposed API 101/102) for taking screenshots over ADB, including windows protected by `FLAG_SECURE`, without triggering screenshot or screen-recording detection callbacks.

## Features

- **`cmd window screenshot` ADB command** (via `WindowManagerService.onShellCommand`):
  - Captures the display directly inside `system_server` using `ScreenCaptureInternal` (Android 16 QPR1+ / 36.1+), `ScreenCapture` (Android 14–16.0), or `SurfaceControl` (Android < 14) with `SECURE_CONTENT_POLICY_CAPTURE` enabled.
  - Streams PNG bytes to `stdout` (`adb exec-out`) or writes directly to a file path via `ShellCallback.openFile`.
- **Standard `adb shell screencap` support**:
  - Hooks `WindowState.isSecureLocked()`, `WindowManagerService.getDisableSecureWindows()`, and `SurfaceControl.Transaction.setSecure()` so SurfaceFlinger does not mark layers as `SECURE` and `adb shell screencap` / `adb exec-out screencap -p` work without blackouts.
- **Offline hardware-button screenshots (Power + Volume Down)**:
  - Hooks SystemUI (`com.android.systemui`) and OEM screenshot packages (`com.miui.screenshot`, `com.oplus.screenshot`, `com.flyme.systemuiex`, etc.) alongside `system_server` so hardware-button screenshots work offline without ADB.
- **Rootless app-level bypass (LSPatch + Shizuku)**:
  - When injected into a target app via a Modern-Xposed-API-compatible LSPatch build + Shizuku (without Magisk/root), strips `FLAG_SECURE` in `Window.setFlags`, `Window.setAttributes`, `WindowManagerGlobal.addView`/`updateViewLayout`, and `SurfaceView.setSecure`, and suppresses in-app screenshot/recording callbacks (`Activity.registerScreenCaptureCallback`, `WindowManagerImpl.addScreenRecordingCallback`).
  - *Limitation:* Without Magisk/root, `system_server` and `SystemUI` cannot be hooked by Shizuku alone, so `cmd window screenshot` and unpatched system-wide `FLAG_SECURE` bypass require Magisk + LSPosed. App-level patching only affects patched APKs and may be blocked by apps with signature checks.
- **Capture detection bypass**:
  - Suppresses `WindowManagerService.notifyScreenshotListeners`, `ActivityTaskManagerService.registerScreenCaptureObserver`, `WindowManagerService.registerScreenRecordingCallback`, and `ScreenRecordingCallbackController.dispatchCallbacks`.
- **Hot reload support**:
  - Configured with `autoHotReload=true` for `libxposed` API 102+.

## Installation

1. Build the release APK:
   ```bash
   ./gradlew assembleRelease
   ```
   Or install directly with ADB:
   ```bash
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```
2. **Rooted (Magisk + LSPosed):** Open **LSPosed Manager**, enable **ADB Screenshot** (scope: **System Framework** and **System UI**), and reboot.
3. **Non-root (LSPatch + Shizuku):** Patch a target app APK using a Modern-Xposed-API-compatible LSPatch build with this module APK embedded or selected as a local module (only affects patched apps; `cmd window screenshot` and system-wide bypass require root/Magisk).

## Usage

Stream PNG directly to your host machine:
```bash
adb exec-out cmd window screenshot > screen.png
```

Save PNG directly on device storage:
```bash
adb shell cmd window screenshot /sdcard/Pictures/screen.png
```

Capture a specific display ID (`-d <id>`, default `0`):
```bash
adb exec-out cmd window screenshot -d 0 > screen.png
```

Standard `screencap` (with `FLAG_SECURE` bypassed):
```bash
adb exec-out screencap -p > screen.png
```

## License

Licensed under the [MIT License](LICENSE).
