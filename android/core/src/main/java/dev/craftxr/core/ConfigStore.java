package dev.craftxr.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;

/** Loads/saves {@link LauncherConfig} atomically (write temp file, then rename). */
public final class ConfigStore {
    private static final String TAG = "ConfigStore";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final File file;

    public ConfigStore(File file) {
        this.file = file;
    }

    public synchronized LauncherConfig load() {
        if (!file.isFile()) return new LauncherConfig();
        try (Reader r = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            LauncherConfig c = GSON.fromJson(r, LauncherConfig.class);
            return c == null ? new LauncherConfig() : c.sanitize();
        } catch (IOException | JsonParseException e) {
            Log.w(TAG, "Config unreadable, using defaults", e);
            File bad = new File(file.getPath() + ".corrupt");
            //noinspection ResultOfMethodCallIgnored
            file.renameTo(bad);
            return new LauncherConfig();
        }
    }

    public synchronized void save(LauncherConfig config) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(GSON.toJson(config.sanitize()).getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!tmp.renameTo(file)) {
            // Windows (unit tests) cannot rename over an existing file.
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            if (!tmp.renameTo(file)) throw new IOException("Cannot replace " + file);
        }
    }
}
