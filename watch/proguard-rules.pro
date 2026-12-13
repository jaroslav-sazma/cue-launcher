# The libraries the watch launcher uses ship their own consumer rules; this file carries only what
# the launcher itself decides.

# As in :app: verbose, debug and info logs are diagnostics for development and are stripped from
# release. Warnings and errors stay; none of them carries personal data.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
