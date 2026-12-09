package io.github.adbscreenshot;

import java.lang.reflect.Method;

/**
 * Abstraction over Modern Xposed API (libxposed) and Legacy Xposed API (API 82 / LSPatch)
 * so app-level hooks can be shared without duplicating hook logic.
 */
interface HookBridge {
    interface Invocation {
        Object getThisObject();

        Object getArg(int index);

        Object[] getArgs();

        Object proceed() throws Throwable;

        Object proceed(Object[] args) throws Throwable;
    }

    interface Callback {
        Object handle(Invocation invocation) throws Throwable;
    }

    void hook(Method method, String id, Callback callback);

    void logInfo(String msg);

    void logError(String msg, Throwable t);
}
