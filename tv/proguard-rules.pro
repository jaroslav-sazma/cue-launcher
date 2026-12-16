# The libraries the TV launcher uses ship their own consumer rules; this file carries only what the
# launcher itself decides.

# As in :app: verbose, debug and info logs are diagnostics for development and are stripped from
# release, the helper's included. Warnings and errors stay, so a report still says what went wrong.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# The helper's entry is named on app_process's command line, never called from code, and the field
# holding its single-instance lock is written once and never read: without these, R8 would rename
# the class and drop the field, and the collected socket would let a second helper in.
-keep class app.cue.launcher.tv.helper.HelperMain {
    public static void main(java.lang.String[]);
    private static android.net.LocalServerSocket lock;
}
