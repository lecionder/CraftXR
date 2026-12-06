package dev.craftxr.minecraft;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import dev.craftxr.core.Log;

/**
 * CRUD for {@link Instance}s, persisted in {@code instances.json}. Each instance's files live in
 * {@code instancesDir/<id>/}. Thread-safe; all methods hit disk and belong off the UI thread
 * except for tiny lists (a handful of instances is the normal case).
 */
public final class InstanceStore {
    public static final int MAX_NAME = 32;
    private static final String TAG = "Instances";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final File indexFile;
    private final File instancesDir;
    private final List<Instance> instances = new ArrayList<>();

    public InstanceStore(File indexFile, File instancesDir) {
        this.indexFile = indexFile;
        this.instancesDir = instancesDir;
        load();
    }

    public synchronized List<Instance> list() {
        return Collections.unmodifiableList(new ArrayList<>(instances));
    }

    public synchronized Instance get(String id) {
        for (Instance i : instances) if (i.id.equals(id)) return i;
        return null;
    }

    public File dirOf(Instance i) {
        return new File(instancesDir, i.id);
    }

    public synchronized Instance create(String name, String version, Integer memoryOverride) throws IOException {
        String clean = validateName(name, null);
        if (SupportedVersions.find(version) == null) throw new IllegalArgumentException("Unsupported version " + version);
        Instance i = new Instance();
        i.id = UUID.randomUUID().toString().substring(0, 8);
        i.name = clean;
        i.minecraftVersion = version;
        i.memoryMbOverride = memoryOverride;
        i.createdAt = System.currentTimeMillis();
        File dir = dirOf(i);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
        instances.add(i);
        save();
        Log.i(TAG, "Created instance " + i.id + " '" + i.name + "' on " + version);
        return i;
    }

    public synchronized void rename(String id, String newName) throws IOException {
        Instance i = require(id);
        i.name = validateName(newName, id);
        save();
    }

    public synchronized void setMemoryOverride(String id, Integer mb) throws IOException {
        Instance i = require(id);
        if (mb != null && (mb < 1024 || mb > 4096)) throw new IllegalArgumentException("Memory out of range");
        i.memoryMbOverride = mb;
        save();
    }

    /** Per-instance performance: {@code profile} battery/balanced/quality or null, render distance 2-16 or null. */
    public synchronized void setPerformanceOverride(String id, String profile, Integer renderDistance) throws IOException {
        Instance i = require(id);
        if (profile != null && !dev.craftxr.core.PerfProfile.BATTERY.equals(profile)
                && !dev.craftxr.core.PerfProfile.BALANCED.equals(profile) && !dev.craftxr.core.PerfProfile.QUALITY.equals(profile)) {
            throw new IllegalArgumentException("Unknown performance profile");
        }
        if (renderDistance != null && (renderDistance < 2 || renderDistance > 16)) {
            throw new IllegalArgumentException("Render distance out of range");
        }
        i.perfProfileOverride = profile;
        i.renderDistanceOverride = renderDistance;
        save();
    }

    public synchronized void markPlayed(String id) throws IOException {
        require(id).lastPlayedAt = System.currentTimeMillis();
        save();
    }

    /** Removes the instance and its game directory (worlds included). */
    public synchronized void delete(String id) throws IOException {
        Instance i = require(id);
        instances.remove(i);
        save();
        deleteTree(dirOf(i));
        Log.i(TAG, "Deleted instance " + id);
    }

    /** First start: make sure there is something to play. */
    public synchronized Instance ensureDefault() throws IOException {
        if (!instances.isEmpty()) return instances.get(0);
        return create("Main", SupportedVersions.recommended().id, null);
    }

    /** @return trimmed name; throws IllegalArgumentException with a user-readable message. */
    public synchronized String validateName(String name, String ignoreId) {
        String n = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) throw new IllegalArgumentException("Name cannot be empty");
        if (n.length() > MAX_NAME) throw new IllegalArgumentException("Name is longer than " + MAX_NAME + " characters");
        for (Instance i : instances) {
            if (!i.id.equals(ignoreId) && i.name.toLowerCase(Locale.ROOT).equals(n.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("An instance named \"" + n + "\" already exists");
            }
        }
        return n;
    }

    private Instance require(String id) {
        Instance i = get(id);
        if (i == null) throw new IllegalArgumentException("No instance " + id);
        return i;
    }

    private void load() {
        if (!indexFile.isFile()) return;
        try (Reader r = new InputStreamReader(new FileInputStream(indexFile), StandardCharsets.UTF_8)) {
            List<Instance> loaded = GSON.fromJson(r, new TypeToken<List<Instance>>() {}.getType());
            if (loaded != null) {
                for (Instance i : loaded) if (i != null && i.id != null && i.name != null && i.minecraftVersion != null) instances.add(i);
            }
        } catch (IOException | JsonParseException e) {
            Log.w(TAG, "instances.json unreadable; starting empty (file kept as .corrupt)", e);
            //noinspection ResultOfMethodCallIgnored
            indexFile.renameTo(new File(indexFile.getPath() + ".corrupt"));
        }
    }

    private void save() throws IOException {
        File parent = indexFile.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
        File tmp = new File(indexFile.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(GSON.toJson(instances).getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!tmp.renameTo(indexFile)) {
            //noinspection ResultOfMethodCallIgnored
            indexFile.delete();
            if (!tmp.renameTo(indexFile)) throw new IOException("Cannot replace " + indexFile);
        }
    }

    private void deleteTree(File f) throws IOException {
        // Guard: never delete outside the instances directory.
        String root = instancesDir.getCanonicalPath() + File.separator;
        if (!f.getCanonicalPath().startsWith(root)) throw new IOException("Refusing to delete " + f);
        deleteRecursive(f);
    }

    private static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                // Do not follow symlinks out of the tree.
                try {
                    if (!k.getCanonicalPath().equals(k.getAbsolutePath())) {
                        //noinspection ResultOfMethodCallIgnored
                        k.delete();
                        continue;
                    }
                } catch (IOException ignored) {
                    continue;
                }
                deleteRecursive(k);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
