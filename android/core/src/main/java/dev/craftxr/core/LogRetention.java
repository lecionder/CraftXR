package dev.craftxr.core;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Keeps old logs for a while for diagnosis, then deletes them. Every session's log goes to a
 * {@code history/} folder next to {@code latest.log}; files there (and crash reports) older than
 * {@link #MAX_AGE_MS} are removed.
 */
public final class LogRetention {
    /** One week. */
    public static final long MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000;
    public static final String HISTORY = "history";

    private LogRetention() {}

    /**
     * Moves {@code file} into {@code history/} named after its last-modified time
     * ({@code <prefix>-yyyyMMdd-HHmmss.log}). Returns the archived file, or null if there was nothing to move.
     */
    public static File archive(File file, String prefix) {
        if (!file.isFile()) return null;
        File history = new File(file.getParentFile(), HISTORY);
        if (!history.isDirectory() && !history.mkdirs()) return null;
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(file.lastModified()));
        File dest = new File(history, prefix + "-" + stamp + ".log");
        for (int i = 2; dest.exists(); i++) dest = new File(history, prefix + "-" + stamp + "-" + i + ".log");
        return file.renameTo(dest) ? dest : null;
    }

    /**
     * Deletes regular files directly in {@code dir} whose name starts with {@code namePrefix} (any if empty)
     * and that are older than {@code maxAgeMs}. Returns how many were deleted.
     */
    public static int prune(File dir, String namePrefix, long maxAgeMs, long now) {
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int deleted = 0;
        for (File f : files) {
            if (!f.isFile() || !f.getName().startsWith(namePrefix)) continue;
            if (now - f.lastModified() > maxAgeMs && f.delete()) deleted++;
        }
        return deleted;
    }
}
