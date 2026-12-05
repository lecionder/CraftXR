package dev.craftxr.minecraft;

import dev.craftxr.core.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Fetches Mojang's version manifest with an on-disk cache so the launcher works
 * offline after the first successful start. Call from a background thread.
 */
public final class ManifestRepository {
    private static final String TAG = "ManifestRepo";
    private static final long MAX_AGE_MS = 6L * 60 * 60 * 1000;
    private final File cacheFile;

    public static final class Result {
        public final VersionManifest manifest;
        public final boolean fromCache;
        public final String warning;

        Result(VersionManifest manifest, boolean fromCache, String warning) {
            this.manifest = manifest;
            this.fromCache = fromCache;
            this.warning = warning;
        }
    }

    public ManifestRepository(File cacheFile) {
        this.cacheFile = cacheFile;
    }

    public Result load(boolean forceRefresh) throws IOException {
        boolean fresh = cacheFile.isFile() && System.currentTimeMillis() - cacheFile.lastModified() < MAX_AGE_MS;
        if (fresh && !forceRefresh) {
            try {
                return new Result(VersionManifest.parse(read(cacheFile)), true, null);
            } catch (IllegalArgumentException | IOException e) {
                Log.w(TAG, "Cached manifest unreadable, refetching", e);
            }
        }
        try {
            String json = fetch(VersionManifest.URL);
            VersionManifest m = VersionManifest.parse(json);
            write(cacheFile, json);
            return new Result(m, false, null);
        } catch (IOException | IllegalArgumentException e) {
            Log.w(TAG, "Manifest download failed", e);
            if (cacheFile.isFile()) {
                return new Result(VersionManifest.parse(read(cacheFile)), true,
                        "Offline - showing cached version list");
            }
            throw e instanceof IOException ? (IOException) e : new IOException(e);
        }
    }

    static String fetch(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(20_000);
        c.setRequestProperty("User-Agent", "CraftXR-Launcher");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code + " for " + url);
            try (InputStream in = c.getInputStream()) {
                return new String(readAll(in), StandardCharsets.UTF_8);
            }
        } finally {
            c.disconnect();
        }
    }

    private static String read(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            return new String(readAll(in), StandardCharsets.UTF_8);
        }
    }

    private static void write(File f, String s) throws IOException {
        File parent = f.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }
}
