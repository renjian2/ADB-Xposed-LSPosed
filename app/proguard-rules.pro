-dontwarn io.github.libxposed.annotation.**
-adaptresourcefilecontents META-INF/xposed/java_init.list,assets/xposed_init
-keep public class io.github.adbscreenshot.AdbScreenshotModule {
    public <init>();
}
-keep public class io.github.adbscreenshot.LegacyXposedEntry {
    public <init>();
}
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}
-keep,allowoptimization,allowobfuscation public class * implements de.robv.android.xposed.IXposedHookLoadPackage {
    public <init>();
}
