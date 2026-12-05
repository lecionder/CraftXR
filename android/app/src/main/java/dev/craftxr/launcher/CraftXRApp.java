package dev.craftxr.launcher;

import android.app.Application;

import java.io.IOException;

import dev.craftxr.core.ConfigStore;
import dev.craftxr.core.CraftXRPaths;
import dev.craftxr.core.CrashReporter;
import dev.craftxr.core.FileLogSink;
import dev.craftxr.core.LauncherConfig;
import dev.craftxr.core.Log;

/**
 * Process-wide bootstrap. Runs in both the launcher process and the ":game" process,
 * so it must stay cheap: logging, crash reporting and config only.
 */
public final class CraftXRApp extends Application {
    private static final String TAG = "CraftXRApp";
    private static CraftXRApp instance;

    private CraftXRPaths paths;
    private ConfigStore configStore;
    private LauncherConfig config;
    private FileLogSink fileLog;
    private final long startedAt = System.currentTimeMillis();

    public static CraftXRApp get() { return instance; }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        paths = new CraftXRPaths(getFilesDir(), getExternalFilesDir(null));

        Log.addSink(new LogcatSink());
        String proc = getProcessName();
        boolean isGame = proc != null && proc.endsWith(":game");
        try {
            // Each process gets its own log so the JVM's output never interleaves with the UI's.
            fileLog = new FileLogSink(isGame ? new java.io.File(paths.logDir(), "game") : paths.logDir());
            Log.addSink(fileLog);
        } catch (IOException e) {
            Log.w(TAG, "File logging unavailable", e);
        }
        CrashReporter.install(paths.crashDir(), proc == null ? "unknown" : proc, BuildConfig.VERSION_NAME);

        configStore = new ConfigStore(paths.configFile());
        config = configStore.load();
        Log.setMinLevel(config.verboseLogging ? Log.Level.VERBOSE : Log.Level.DEBUG);
        Log.i(TAG, "CraftXR " + BuildConfig.VERSION_NAME + " started in process " + proc);
    }

    public CraftXRPaths paths() { return paths; }
    public LauncherConfig config() { return config; }
    public long startedAt() { return startedAt; }
    public java.io.File logFile() { return fileLog == null ? null : fileLog.file(); }

    public void saveConfig() {
        try {
            configStore.save(config);
            Log.setMinLevel(config.verboseLogging ? Log.Level.VERBOSE : Log.Level.DEBUG);
        } catch (IOException e) {
            Log.e(TAG, "Saving config failed", e);
        }
    }
}
