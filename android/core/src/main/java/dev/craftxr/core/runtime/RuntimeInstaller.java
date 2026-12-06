package dev.craftxr.core.runtime;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import dev.craftxr.core.download.DownloadTask;

/**
 * Installs a {@link JavaRuntime} into {@code runtimes/<id>/}: the zip is fetched through the
 * normal download engine (SHA-1 pinned), unpacked into a temp folder with path checks, marked,
 * then swapped in atomically. A runtime counts as installed only if its marker names the same
 * archive hash, so a changed pin forces a reinstall.
 */
public final class RuntimeInstaller {
    static final String MARKER = ".craftxr-runtime";
    private final File runtimesDir;

    public RuntimeInstaller(File runtimesDir) {
        this.runtimesDir = runtimesDir;
    }

    public File dir(JavaRuntime rt) {
        return new File(runtimesDir, rt.id);
    }

    public File archive(JavaRuntime rt) {
        return new File(runtimesDir, rt.id + ".zip");
    }

    public boolean isInstalled(JavaRuntime rt) {
        File d = dir(rt);
        File marker = new File(d, MARKER);
        if (!marker.isFile() || !new File(d, JavaRuntime.LIBJVM).isFile()) return false;
        try {
            return new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8).trim().equals(rt.sha1);
        } catch (IOException e) {
            return false;
        }
    }

    public DownloadTask downloadTask(JavaRuntime rt) {
        return new DownloadTask(rt.url, archive(rt), rt.sha1, rt.size, "Java " + rt.major + " runtime");
    }

    /** Unpacks the downloaded (already verified) archive and deletes it. Safe to re-run. */
    public void install(JavaRuntime rt) throws IOException {
        File zip = archive(rt);
        if (!zip.isFile()) throw new IOException("Runtime archive missing: " + zip);
        File target = dir(rt);
        File tmp = new File(runtimesDir, rt.id + ".tmp");
        deleteTree(tmp);
        if (!tmp.mkdirs()) throw new IOException("Cannot create " + tmp);
        String root = tmp.getCanonicalPath() + File.separator;
        byte[] buf = new byte[64 * 1024];
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip.toPath()))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                File out = new File(tmp, e.getName());
                if (!out.getCanonicalPath().startsWith(root)) {
                    throw new IOException("Unsafe path in runtime archive: " + e.getName());
                }
                if (e.isDirectory()) {
                    if (!out.isDirectory() && !out.mkdirs()) throw new IOException("Cannot create " + out);
                    continue;
                }
                File parent = out.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
                try (OutputStream os = new FileOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                if (e.getName().startsWith("bin/") || e.getName().endsWith(".so")) {
                    //noinspection ResultOfMethodCallIgnored
                    out.setExecutable(true, true);
                }
            }
        }
        if (!new File(tmp, JavaRuntime.LIBJVM).isFile()) {
            throw new IOException("Runtime archive has no " + JavaRuntime.LIBJVM);
        }
        Files.write(new File(tmp, MARKER).toPath(), rt.sha1.getBytes(StandardCharsets.UTF_8));
        deleteTree(target);
        if (!tmp.renameTo(target)) throw new IOException("Cannot move runtime into " + target);
        //noinspection ResultOfMethodCallIgnored
        zip.delete();
    }

    static void deleteTree(File f) throws IOException {
        if (!f.exists()) return;
        File[] kids = f.isDirectory() && !Files.isSymbolicLink(f.toPath()) ? f.listFiles() : null;
        if (kids != null) for (File k : kids) deleteTree(k);
        if (!f.delete()) throw new IOException("Cannot delete " + f);
    }

    /** Copies a stream to a file (used for small bundled assets such as the probe jar). */
    public static void copy(InputStream in, File dest) throws IOException {
        File parent = dest.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
        File tmp = new File(dest.getPath() + ".tmp");
        try (OutputStream os = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
        if (dest.exists() && !dest.delete()) throw new IOException("Cannot replace " + dest);
        if (!tmp.renameTo(dest)) throw new IOException("Cannot write " + dest);
    }
}
