package dev.craftxr.launcher;

import android.app.Application;

import java.io.IOException;

import dev.craftxr.core.ConfigStore;
import dev.craftxr.core.CraftXRPaths;
import dev.craftxr.core.CrashReporter;
import dev.craftxr.core.FileLogSink;
import dev.craftxr.core.LauncherConfig;
import dev.craftxr.core.Log;
import dev.craftxr.minecraft.Instance;
import dev.craftxr.minecraft.InstanceStore;
import dev.craftxr.minecraft.SupportedVersions;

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
    private InstanceStore instances;
    private Downloads downloads;
    private Accounts accounts;
    private dev.craftxr.core.net.Transport http;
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
        if (!isGame) initLauncherState();
    }

    /**
     * Deletes logs and crash reports older than a week (LogRetention): CraftXR's crash reports and, in every
     * instance, Minecraft's archived logs ({@code logs/*.log.gz}) and {@code crash-reports/}. Current logs stay.
     */
    private void pruneOldLogs() {
        new Thread(() -> {
            long now = System.currentTimeMillis();
            int n = dev.craftxr.core.LogRetention.prune(paths.crashDir(), "crash-", dev.craftxr.core.LogRetention.MAX_AGE_MS, now);
            java.io.File[] dirs = paths.instancesDir().listFiles(java.io.File::isDirectory);
            if (dirs != null) {
                for (java.io.File d : dirs) {
                    java.io.File[] gz = new java.io.File(d, "logs").listFiles((dir, name) -> name.endsWith(".log.gz"));
                    if (gz != null) {
                        for (java.io.File f : gz) {
                            if (now - f.lastModified() > dev.craftxr.core.LogRetention.MAX_AGE_MS && f.delete()) n++;
                        }
                    }
                    n += dev.craftxr.core.LogRetention.prune(new java.io.File(d, "crash-reports"), "crash-",
                            dev.craftxr.core.LogRetention.MAX_AGE_MS, now);
                }
            }
            if (n > 0) Log.i(TAG, "Deleted " + n + " logs/crash reports older than 7 days");
        }, "log-retention").start();
    }

    /** Launcher process only: instances (with schema-1 migration) and the download coordinator. */
    @SuppressWarnings("deprecation")
    private void initLauncherState() {
        pruneOldLogs();
        instances = new InstanceStore(paths.instancesIndex(), paths.instancesDir());
        downloads = new Downloads();
        http = new dev.craftxr.core.net.UrlTransport("CraftXR/" + BuildConfig.VERSION_NAME + " (Minecraft VR launcher for Meta Quest)");
        accounts = new Accounts(http, new java.io.File(getFilesDir(), "auth/account.bin"));
        try {
            if (instances.list().isEmpty()) {
                String v = SupportedVersions.find(config.selectedVersion) != null
                        ? config.selectedVersion : SupportedVersions.recommended().id;
                Instance first = instances.create("Main", v, null);
                config.selectedInstanceId = first.id;
                saveConfig();
            } else if (config.selectedInstanceId == null || instances.get(config.selectedInstanceId) == null) {
                config.selectedInstanceId = instances.list().get(0).id;
                saveConfig();
            }
        } catch (IOException e) {
            Log.e(TAG, "Could not create the default instance", e);
        }
    }

    public CraftXRPaths paths() { return paths; }
    public InstanceStore instances() { return instances; }
    public Downloads downloads() { return downloads; }
    public Accounts accounts() { return accounts; }
    public dev.craftxr.core.net.Transport http() { return http; }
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
