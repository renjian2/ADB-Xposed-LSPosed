package io.github.adbscreenshot;

import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.ResultReceiver;
import android.view.Display;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

/**
 * Hooks {@code WindowManagerService.onShellCommand} to provide {@code cmd window screenshot}
 * (and alias {@code screencap}) directly over ADB inside {@code system_server}.
 */
final class ShellCommandHooks {
    private static final int SECURE_CONTENT_POLICY_CAPTURE = 1;

    private ShellCommandHooks() {
    }

    static void install(AdbScreenshotModule module, ClassLoader classLoader) {
        try {
            Class<?> wmsClass = classLoader.loadClass("com.android.server.wm.WindowManagerService");
            Class<?> shellCallbackClass = classLoader.loadClass("android.os.ShellCallback");
            Method onShellCommand = wmsClass.getDeclaredMethod(
                    "onShellCommand",
                    FileDescriptor.class,
                    FileDescriptor.class,
                    FileDescriptor.class,
                    String[].class,
                    shellCallbackClass,
                    ResultReceiver.class
            );
            AdbScreenshotModule.hookMethod(module, onShellCommand, "onShellCommand", chain -> {
                String[] args = (String[]) chain.getArg(3);
                if (args == null || args.length == 0
                        || (!"screenshot".equals(args[0]) && !"screencap".equals(args[0]))) {
                    return chain.proceed();
                }

                FileDescriptor outFd = (FileDescriptor) chain.getArg(1);
                FileDescriptor errFd = (FileDescriptor) chain.getArg(2);
                Object shellCallback = chain.getArg(4);
                ResultReceiver resultReceiver = (ResultReceiver) chain.getArg(5);

                int exitCode = handleScreenshotCommand(
                        module,
                        chain.getThisObject(),
                        classLoader,
                        args,
                        outFd,
                        errFd,
                        shellCallback
                );
                if (resultReceiver != null) {
                    resultReceiver.send(exitCode, null);
                }
                return null;
            });
            module.logInfo("Installed hook: WindowManagerService.onShellCommand");
        } catch (Throwable t) {
            module.logError("Failed to hook WindowManagerService.onShellCommand", t);
        }
    }

    private static int handleScreenshotCommand(
            AdbScreenshotModule module,
            Object wms,
            ClassLoader classLoader,
            String[] args,
            FileDescriptor outFd,
            FileDescriptor errFd,
            Object shellCallback
    ) {
        PrintWriter err = errFd != null ? new PrintWriter(new FileOutputStream(errFd), true) : null;
        int displayId = Display.DEFAULT_DISPLAY;
        String outputPath = null;

        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if ("-h".equals(arg) || "--help".equals(arg)) {
                printUsage(outFd);
                return 0;
            } else if ("-p".equals(arg)) {
                // Output is always PNG; accepted for screencap CLI compatibility.
            } else if ("-d".equals(arg)) {
                if (i + 1 >= args.length) {
                    if (err != null) {
                        err.println("Error: -d requires a display ID.");
                    }
                    return 1;
                }
                try {
                    displayId = Integer.parseInt(args[++i]);
                } catch (NumberFormatException e) {
                    if (err != null) {
                        err.println("Error: invalid display ID: " + args[i]);
                    }
                    return 1;
                }
            } else if (arg.startsWith("-")) {
                if (err != null) {
                    err.println("Error: unknown option: " + arg);
                }
                return 1;
            } else if (outputPath == null) {
                outputPath = arg;
            } else {
                if (err != null) {
                    err.println("Error: unexpected argument: " + arg);
                }
                return 1;
            }
        }

        Bitmap bitmap = null;
        try {
            bitmap = captureDisplayBitmap(wms, classLoader, displayId);
            if (bitmap == null) {
                if (err != null) {
                    err.println("Error: failed to capture display " + displayId);
                }
                return 1;
            }

            if (outputPath != null) {
                ParcelFileDescriptor pfd = openOutputViaShellCallback(shellCallback, outputPath);
                if (pfd != null) {
                    try (ParcelFileDescriptor autoClose = pfd;
                         FileOutputStream fos = new FileOutputStream(autoClose.getFileDescriptor())) {
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                            if (err != null) {
                                err.println("Error: failed to encode PNG.");
                            }
                            return 1;
                        }
                        fos.flush();
                    }
                } else {
                    try (FileOutputStream fos = new FileOutputStream(outputPath)) {
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                            if (err != null) {
                                err.println("Error: failed to encode PNG.");
                            }
                            return 1;
                        }
                        fos.flush();
                    }
                }
            } else {
                if (outFd == null) {
                    if (err != null) {
                        err.println("Error: no stdout file descriptor available.");
                    }
                    return 1;
                }
                // Do not close outFd; Binder owns the shell stdout descriptor.
                FileOutputStream fos = new FileOutputStream(outFd);
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                    if (err != null) {
                        err.println("Error: failed to encode PNG.");
                    }
                    return 1;
                }
                fos.flush();
            }
            return 0;
        } catch (Throwable t) {
            module.logError("cmd window screenshot failed", t);
            if (err != null) {
                err.println("Error: " + t.getMessage());
            }
            return 1;
        } finally {
            if (bitmap != null && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
            if (err != null) {
                err.flush();
            }
        }
    }

    private static void printUsage(FileDescriptor outFd) {
        if (outFd == null) {
            return;
        }
        PrintWriter out = new PrintWriter(new FileOutputStream(outFd), true);
        out.println("usage: cmd window screenshot [-h] [-p] [-d DISPLAY_ID] [FILENAME]");
        out.println("  Captures the display as PNG inside system_server (including FLAG_SECURE windows).");
        out.println("  -d DISPLAY_ID : Display ID to capture (default: 0)");
        out.println("  -p            : PNG output (always enabled)");
        out.println("  FILENAME      : Output path (writes raw PNG to stdout if omitted)");
        out.flush();
    }

    private static ParcelFileDescriptor openOutputViaShellCallback(Object shellCallback, String path) {
        if (shellCallback == null) {
            return null;
        }
        try {
            Method openFile = shellCallback.getClass().getMethod(
                    "openFile", String.class, String.class, String.class);
            return (ParcelFileDescriptor) openFile.invoke(
                    shellCallback, path, "u:r:system_server:s0", "w");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap captureDisplayBitmap(
            Object wms,
            ClassLoader classLoader,
            int displayId
    ) throws Exception {
        long token = Binder.clearCallingIdentity();
        try {
            // Android 16 QPR1+ (SDK 36.1+): android.window.ScreenCaptureInternal
            try {
                Class<?> scClass = classLoader.loadClass("android.window.ScreenCaptureInternal");
                return captureViaWindowManagerService(wms, classLoader, scClass, displayId);
            } catch (ClassNotFoundException ignored) {
            }

            // Android 14 - 16.0: android.window.ScreenCapture
            try {
                Class<?> scClass = classLoader.loadClass("android.window.ScreenCapture");
                return captureViaWindowManagerService(wms, classLoader, scClass, displayId);
            } catch (ClassNotFoundException ignored) {
            }

            // Legacy Android (<14): android.view.SurfaceControl
            return captureViaLegacySurfaceControl(classLoader);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static Bitmap captureViaWindowManagerService(
            Object wms,
            ClassLoader classLoader,
            Class<?> scClass,
            int displayId
    ) throws Exception {
        String baseName = scClass.getName();
        Class<?> captureArgsClass = classLoader.loadClass(baseName + "$CaptureArgs");
        Class<?> builderClass = classLoader.loadClass(baseName + "$CaptureArgs$Builder");
        Class<?> listenerClass = classLoader.loadClass(baseName + "$ScreenCaptureListener");

        Object builder = builderClass.getConstructor().newInstance();
        tryInvoke(builderClass, builder, "setSecureContentPolicy",
                new Class<?>[]{int.class}, SECURE_CONTENT_POLICY_CAPTURE);
        tryInvoke(builderClass, builder, "setCaptureSecureLayers",
                new Class<?>[]{boolean.class}, true);

        Object captureArgs = builderClass.getMethod("build").invoke(builder);
        Object syncListener = scClass.getMethod("createSyncCaptureListener").invoke(null);

        Method captureDisplay = wms.getClass().getDeclaredMethod(
                "captureDisplay", int.class, captureArgsClass, listenerClass);
        captureDisplay.invoke(wms, displayId, captureArgs, syncListener);

        Object shb = syncListener.getClass().getMethod("getBuffer").invoke(syncListener);
        return extractSoftwareBitmapAndClose(shb);
    }

    private static Bitmap captureViaLegacySurfaceControl(ClassLoader classLoader) throws Exception {
        Class<?> surfaceControlClass = classLoader.loadClass("android.view.SurfaceControl");
        Object displayToken = surfaceControlClass.getMethod("getInternalDisplayToken").invoke(null);
        if (displayToken == null) {
            return null;
        }
        Class<?> displayCaptureArgsClass =
                classLoader.loadClass("android.view.SurfaceControl$DisplayCaptureArgs");
        Class<?> builderClass =
                classLoader.loadClass("android.view.SurfaceControl$DisplayCaptureArgs$Builder");
        Object builder = builderClass.getConstructor(android.os.IBinder.class).newInstance(displayToken);
        tryInvoke(builderClass, builder, "setCaptureSecureLayers",
                new Class<?>[]{boolean.class}, true);
        Object args = builderClass.getMethod("build").invoke(builder);
        Object shb = surfaceControlClass.getMethod("captureDisplay", displayCaptureArgsClass)
                .invoke(null, args);
        return extractSoftwareBitmapAndClose(shb);
    }

    private static Bitmap extractSoftwareBitmapAndClose(Object shb) throws Exception {
        if (shb == null) {
            return null;
        }
        Bitmap hwBitmap = null;
        try {
            hwBitmap = (Bitmap) shb.getClass().getMethod("asBitmap").invoke(shb);
            if (hwBitmap == null) {
                return null;
            }
            if (hwBitmap.getConfig() == Bitmap.Config.HARDWARE) {
                return hwBitmap.copy(Bitmap.Config.ARGB_8888, false);
            }
            Bitmap result = hwBitmap;
            hwBitmap = null;
            return result;
        } finally {
            if (hwBitmap != null && !hwBitmap.isRecycled()) {
                hwBitmap.recycle();
            }
            try {
                HardwareBuffer buffer = (HardwareBuffer) shb.getClass()
                        .getMethod("getHardwareBuffer").invoke(shb);
                if (buffer != null) {
                    buffer.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void tryInvoke(
            Class<?> targetClass,
            Object instance,
            String methodName,
            Class<?>[] paramTypes,
            Object... args
    ) {
        try {
            targetClass.getMethod(methodName, paramTypes).invoke(instance, args);
        } catch (Throwable ignored) {
        }
    }
}
