# ADB-Xposed-LSPosed

An LSPosed module (libxposed API 101/102) for taking screenshots over ADB, including windows protected by `FLAG_SECURE`, without triggering screenshot or screen-recording detection callbacks.

## Features

- **`cmd window screenshot` ADB command** (via `WindowManagerService.onShellCommand`):
  - Captures the display directly inside `system_server` using `ScreenCaptureInternal` (Android 16 QPR1+ / 36.1+), `ScreenCapture` (Android 14–16.0), or `SurfaceControl` (Android < 14) with `SECURE_CONTENT_POLICY_CAPTURE` enabled.
  - Streams PNG bytes to `stdout` (`adb exec-out`) or writes directly to a file path via `ShellCallback.openFile`.
- **Standard `adb shell screencap` support**:
  - Hooks `WindowState.isSecureLocked()`, `WindowManagerService.getDisableSecureWindows()`, and `SurfaceControl.Transaction.setSecure()` so SurfaceFlinger does not mark layers as `SECURE` and `adb shell screencap` / `adb exec-out screencap -p` work without blackouts.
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
2. Open **LSPosed Manager**, enable **ADB Screenshot** (scope is automatically set to **System Framework** / `system`), and reboot.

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
