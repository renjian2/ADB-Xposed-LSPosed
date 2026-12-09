package io.github.adbscreenshot;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

/**
 * {@link HookBridge} backed by {@code io.github.libxposed.api.XposedModule}.
 */
final class ModernHookBridge implements HookBridge {
    private final AdbScreenshotModule module;

    ModernHookBridge(AdbScreenshotModule module) {
        this.module = module;
    }

    @Override
    public void hook(Method method, String id, Callback callback) {
        AdbScreenshotModule.hookMethod(module, method, id, chain ->
                callback.handle(new ModernInvocation(chain)));
    }

    @Override
    public void logInfo(String msg) {
        module.logInfo(msg);
    }

    @Override
    public void logError(String msg, Throwable t) {
        module.logError(msg, t);
    }

    private static final class ModernInvocation implements Invocation {
        private final XposedInterface.Chain chain;

        ModernInvocation(XposedInterface.Chain chain) {
            this.chain = chain;
        }

        @Override
        public Object getThisObject() {
            return chain.getThisObject();
        }

        @Override
        public Object getArg(int index) {
            return chain.getArg(index);
        }

        @Override
        public Object[] getArgs() {
            return chain.getArgs().toArray();
        }

        @Override
        public Object proceed() throws Throwable {
            return chain.proceed();
        }

        @Override
        public Object proceed(Object[] args) throws Throwable {
            return chain.proceed(args);
        }
    }
}
