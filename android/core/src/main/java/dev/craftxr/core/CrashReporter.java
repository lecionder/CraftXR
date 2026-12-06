package dev.craftxr.core;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;

/**
 * Writes uncaught exceptions to {@code crashes/crash-<time>-<process>.txt}, then
 * forwards to the previous handler. The launcher shows the newest unread report on
 * next start. Installed in every process (launcher and :game).
 */
public final class CrashReporter implements Thread.UncaughtExceptionHandler {
    private static final int KEEP = 20;
    private final File dir;
    private final String processName;
    private final String appVersion;
    private final Thread.UncaughtExceptionHandler previous;

    private CrashReporter(File dir, String processName, String appVersion) {
        this.dir = dir;
        this.processName = processName;
        this.appVersion = appVersion;
        this.previous = Thread.getDefaultUncaughtExceptionHandler();
    }

    public static CrashReporter install(File crashDir, String processName, String appVersion) {
        CrashReporter r = new CrashReporter(crashDir, processName, appVersion);
        Thread.setDefaultUncaughtExceptionHandler(r);
        return r;
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        try {
            File f = write(t, e);
            Log.e("CrashReporter", "Crash written to " + f, e);
        } catch (Throwable ignored) {
            // Never throw from a crash handler.
        }
        if (previous != null) previous.uncaughtException(t, e);
    }

    File write(Thread t, Throwable e) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        String safeProc = processName.replaceAll("[^A-Za-z0-9_.-]", "_");
        File f = new File(dir, "crash-" + stamp + "-" + safeProc + ".txt");
        String body = "CraftXR crash report\n"
                + "version: " + appVersion + "\n"
                + "process: " + processName + "\n"
                + "thread: " + t.getName() + "\n"
                + "time: " + new Date() + "\n\n"
                + Log.stackTrace(e);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        }
        prune();
        return f;
    }

    private void prune() {
        LogRetention.prune(dir, "crash-", LogRetention.MAX_AGE_MS, System.currentTimeMillis());
        File[] files = dir.listFiles((d, n) -> n.startsWith("crash-"));
        if (files == null || files.length <= KEEP) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < files.length - KEEP; i++) {
            //noinspection ResultOfMethodCallIgnored
            files[i].delete();
        }
    }

    /** Newest crash report newer than {@code sinceMillis}, or null. */
    public static File latestSince(File crashDir, long sinceMillis) {
        File[] files = crashDir.listFiles((d, n) -> n.startsWith("crash-"));
        if (files == null) return null;
        File best = null;
        for (File f : files) {
            if (f.lastModified() > sinceMillis && (best == null || f.lastModified() > best.lastModified())) best = f;
        }
        return best;
    }
}
