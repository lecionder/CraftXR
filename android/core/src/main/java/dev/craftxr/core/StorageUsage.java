package dev.craftxr.core;

import java.io.File;
import java.nio.file.Files;

/** Disk usage of the launcher's folders (Settings → Storage) and clearing re-downloadable ones. */
public final class StorageUsage {
    private StorageUsage() {}

    /** Bytes in {@code f} and everything below it; symbolic links are counted, never followed. */
    public static long sizeOf(File f) {
        if (f == null || !f.exists()) return 0;
        if (Files.isSymbolicLink(f.toPath()) || f.isFile()) return f.length();
        long total = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) total += sizeOf(k);
        return total;
    }

    /** Deletes what is inside {@code dir} (not {@code dir} itself); links are removed, never followed. */
    public static int clearDir(File dir) {
        int n = 0;
        File[] kids = dir == null ? null : dir.listFiles();
        if (kids == null) return 0;
        for (File k : kids) n += delete(k);
        return n;
    }

    private static int delete(File f) {
        int n = 0;
        if (f.isDirectory() && !Files.isSymbolicLink(f.toPath())) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) n += delete(k);
        }
        return f.delete() ? n + 1 : n;
    }
}
