package dev.craftxr.minecraft.install;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.craftxr.core.CraftXRPaths;
import dev.craftxr.core.Log;
import dev.craftxr.core.download.DownloadTask;
import dev.craftxr.core.net.Transport;
import dev.craftxr.minecraft.Instance;
import dev.craftxr.minecraft.SupportedVersions;
import dev.craftxr.minecraft.VersionManifest;
import dev.craftxr.minecraft.auth.Account;

/**
 * Turns "install Minecraft X with Fabric + Vivecraft into instance Y" into a list of verified
 * downloads. Fetches only metadata itself (version JSON, asset index, Fabric profile, Modrinth
 * listings); every game file is a {@link DownloadTask} with a hash, handed to the DownloadManager.
 *
 * Mojang files are only planned for a signed-in account whose Minecraft profile exists
 * (i.e. that owns Java Edition). The one exception is {@link #planLocalImport}, a developer path for
 * debug builds: the owner copies the game files from their own PC install (tools/dev-import-minecraft.ps1)
 * and the planner only <em>verifies</em> them; it never downloads a Mojang file without an account.
 *
 * Layout (shared across instances, like the vanilla launcher):
 * <pre>
 * minecraft/versions/&lt;id&gt;/&lt;id&gt;.json|.jar     minecraft/libraries/&lt;maven path&gt;
 * minecraft/assets/indexes/&lt;id&gt;.json             minecraft/assets/objects/ab/abcdef…
 * minecraft/versions/fabric-loader-…/…json          instances/&lt;id&gt;/mods/*.jar
 * </pre>
 */
public final class InstallPlanner {
    private static final String TAG = "InstallPlanner";
    public static final List<String> VR_MODS = Collections.singletonList("vivecraft");
    /**
     * Sodium (rendering), Lithium (game logic, the integrated server's ticks) and FerriteCore (memory: smaller block
     * states/models, so fewer GC pauses). All three are client-safe and work with Vivecraft.
     */
    public static final List<String> PERFORMANCE_MODS = java.util.Arrays.asList("sodium", "lithium", "ferrite-core");
    static final String COMPLETE_MARKER = ".craftxr-complete";
    static final String INSTANCE_MARKER = ".craftxr-install.json";
    public static final String INSTANCE_MARKER_NAME = INSTANCE_MARKER;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final class Plan {
        public final List<DownloadTask> tasks = new ArrayList<>();
        /** Local import only: Mojang files that must already be on the device (verified, never downloaded). */
        public final List<DownloadTask> localFiles = new ArrayList<>();
        public VersionJson version;
        public String fabricProfileId;
        public String loaderVersion;
        public final List<Modrinth.ModFile> mods = new ArrayList<>();
        public int libraries, assets;
        public long knownBytes;
        public int javaMajor;

        public String summary() {
            return "Minecraft " + version.id + " · Fabric " + loaderVersion + " · " + mods.size() + " mods · "
                    + libraries + " libraries · " + assets + " assets";
        }
    }

    /** Written per instance after a successful install; lists the mods CraftXR manages. */
    public static final class InstanceMarker {
        public String minecraftVersion;
        public String fabricProfileId;
        public String loaderVersion;
        public int javaMajor;
        public List<String> managedMods = new ArrayList<>();
        /** Modrinth project ids of {@link #managedMods} (the content browser does not install those again). */
        public List<String> managedProjects = new ArrayList<>();
        public long installedAt;
    }

    private final CraftXRPaths paths;
    private final Transport http;
    private final FabricMeta fabric;
    private final Modrinth modrinth;

    public InstallPlanner(CraftXRPaths paths, Transport http, FabricMeta fabric, Modrinth modrinth) {
        this.paths = paths;
        this.http = http;
        this.fabric = fabric;
        this.modrinth = modrinth;
    }

    public Plan plan(Account account, Instance instance, VersionManifest.Entry entry, boolean performanceMods) throws IOException {
        if (account == null || account.uuid == null || account.mcAccessToken == null) {
            throw new IllegalStateException("Game files are only installed for a signed-in account that owns Minecraft");
        }
        return build(instance, entry, performanceMods, false);
    }

    /**
     * Developer path (debug builds): the Mojang files were copied from the owner's own PC install. They go
     * into {@link Plan#localFiles} and must pass {@link #missingLocalFiles}; only metadata, Fabric and the
     * mods are downloaded.
     */
    public Plan planLocalImport(Instance instance, VersionManifest.Entry entry, boolean performanceMods) throws IOException {
        return build(instance, entry, performanceMods, true);
    }

    /** Local import: the Mojang files that are absent or do not match their size/SHA-1. */
    public static List<DownloadTask> missingLocalFiles(Plan plan) throws IOException {
        List<DownloadTask> missing = new ArrayList<>();
        byte[] buf = new byte[1 << 16];
        for (DownloadTask t : plan.localFiles) {
            if (!t.dest.isFile() || (t.expectedSize > 0 && t.dest.length() != t.expectedSize)) {
                missing.add(t);
                continue;
            }
            if (t.sha1 == null) continue;
            try (java.io.InputStream in = new java.io.FileInputStream(t.dest)) {
                MessageDigest md = MessageDigest.getInstance("SHA-1");
                for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
                StringBuilder sb = new StringBuilder(40);
                for (byte x : md.digest()) sb.append(String.format("%02x", x));
                if (!sb.toString().equalsIgnoreCase(t.sha1)) missing.add(t);
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
        return missing;
    }

    private Plan build(Instance instance, VersionManifest.Entry entry, boolean performanceMods, boolean localMojang) throws IOException {
        if (!entry.id.equals(instance.minecraftVersion)) throw new IllegalArgumentException("Manifest entry does not match instance");
        File home = paths.minecraftHome();
        Plan plan = new Plan();
        Set<String> seenDest = new HashSet<>();

        // 1. Version JSON (already fetched by PLAY's prepare step in most cases)
        File versionJsonFile = new File(home, "versions/" + entry.id + "/" + entry.id + ".json");
        // Local import: the owner's own copy of the version JSON is the reference (Mojang sometimes republishes it
        // with a new asset index that the PC install has not fetched yet; the imported files match the PC's copy).
        String versionJson = localMojang && versionJsonFile.isFile()
                ? new String(Files.readAllBytes(versionJsonFile.toPath()), StandardCharsets.UTF_8)
                : fetchVerified(entry.url, entry.sha1, versionJsonFile);
        plan.version = VersionJson.parse(versionJson);
        plan.javaMajor = plan.version.javaVersion != null ? plan.version.javaVersion.majorVersion
                : SupportedVersions.requiredJava(entry.id);

        // 2. Client jar
        VersionJson.Download client = plan.version.client();
        if (client == null) throw new IOException("Version " + entry.id + " has no client download");
        addMojang(plan, seenDest, localMojang, new DownloadTask(client.url, new File(home, "versions/" + entry.id + "/" + entry.id + ".jar"),
                client.sha1, client.size, "Minecraft " + entry.id + " client"));

        // 3. Libraries (Java parts only; Android natives arrive with the runtime in M4)
        for (VersionJson.Library lib : plan.version.libraries) {
            if (!LibraryRules.include(lib) || lib.downloads == null || lib.downloads.artifact == null) continue;
            VersionJson.Download a = lib.downloads.artifact;
            String path = a.path != null ? a.path : Maven.path(lib.name);
            // Local import: open-source libraries (netty, LWJGL, Guava, …) may be absent on the owner's PC (e.g. the
            // Linux-only netty epoll jars on Windows); those come from Maven Central, checked against Mojang's SHA-1.
            boolean local = localMojang && isMojangLibrary(lib.name);
            String url = localMojang && !local ? MAVEN_CENTRAL + path : a.url;
            if (addMojang(plan, seenDest, local, new DownloadTask(url, new File(home, "libraries/" + path), a.sha1, a.size, shortName(lib.name)))) {
                plan.libraries++;
            }
        }

        // 4. Logging config
        if (plan.version.logging != null && plan.version.logging.client != null && plan.version.logging.client.file != null) {
            VersionJson.LogFile lf = plan.version.logging.client.file;
            addMojang(plan, seenDest, localMojang, new DownloadTask(lf.url, new File(home, "assets/log_configs/" + lf.id), lf.sha1, lf.size, lf.id));
        }

        // 5. Assets
        VersionJson.AssetIndexRef ai = plan.version.assetIndex;
        if (ai == null) throw new IOException("Version " + entry.id + " has no asset index");
        String indexJson = fetchVerified(ai.url, ai.sha1, new File(home, "assets/indexes/" + ai.id + ".json"));
        AssetIndex index = AssetIndex.parse(indexJson);
        Set<String> hashes = new HashSet<>();
        for (Map.Entry<String, AssetIndex.Obj> e : index.objects.entrySet()) {
            AssetIndex.Obj o = e.getValue();
            if (o.hash == null || o.hash.length() < 3 || !hashes.add(o.hash)) continue;
            String rel = AssetIndex.objectPath(o.hash);
            addMojang(plan, seenDest, localMojang, new DownloadTask(AssetIndex.RESOURCES + rel, new File(home, "assets/objects/" + rel),
                    o.hash, o.size, e.getKey()));
            plan.assets++;
        }

        // 6. Fabric loader
        plan.loaderVersion = fabric.latestStableLoader(entry.id);
        FabricMeta.Profile profile = fabric.profile(entry.id, plan.loaderVersion);
        plan.fabricProfileId = profile.id;
        writeText(new File(home, "versions/" + profile.id + "/" + profile.id + ".json"), profile.raw);
        for (FabricMeta.Lib lib : profile.libraries) {
            String repo = lib.url != null && !lib.url.isEmpty() ? lib.url : FabricMeta.DEFAULT_MAVEN;
            String path = Maven.path(lib.name);
            if (add(plan, seenDest, new DownloadTask(Maven.url(repo, lib.name), new File(home, "libraries/" + path),
                    lib.sha1, lib.size > 0 ? lib.size : -1, shortName(lib.name)))) {
                plan.libraries++;
            }
        }

        // 7. Mods: Vivecraft (+ deps) and optional performance mods
        // Mods the player's content (browser, modpack) already brings are not added a second time.
        java.util.Set<String> provided = dev.craftxr.minecraft.content.InstalledContent
                .read(paths.instanceDir(instance.id)).modrinthProjects();
        List<Modrinth.ModFile> mods = modrinth.resolve(entry.id, VR_MODS,
                performanceMods ? PERFORMANCE_MODS : Collections.<String>emptyList(), provided);
        File modsDir = new File(paths.instanceDir(instance.id), "mods");
        for (Modrinth.ModFile m : mods) {
            plan.mods.add(m);
            add(plan, seenDest, new DownloadTask(m.url, new File(modsDir, m.fileName), m.sha1, m.size,
                    m.projectSlug + " " + m.versionNumber));
        }

        Log.i(TAG, plan.summary() + " · " + plan.tasks.size() + " files, ≥" + (plan.knownBytes / (1024 * 1024)) + " MB");
        return plan;
    }

    /** After every task succeeded: write markers and remove mods from an older install that are no longer managed. */
    public void finish(Instance instance, Plan plan) throws IOException {
        File home = paths.minecraftHome();
        writeText(new File(home, "versions/" + plan.version.id + "/" + COMPLETE_MARKER), String.valueOf(System.currentTimeMillis()));
        File instDir = paths.instanceDir(instance.id);
        File markerFile = new File(instDir, INSTANCE_MARKER);
        InstanceMarker old = readMarker(markerFile);
        InstanceMarker m = new InstanceMarker();
        m.minecraftVersion = plan.version.id;
        m.fabricProfileId = plan.fabricProfileId;
        m.loaderVersion = plan.loaderVersion;
        m.javaMajor = plan.javaMajor;
        for (Modrinth.ModFile f : plan.mods) {
            m.managedMods.add(f.fileName);
            m.managedProjects.add(f.projectId);
        }
        m.installedAt = System.currentTimeMillis();
        if (old != null) {
            for (String name : old.managedMods) {
                if (!m.managedMods.contains(name) && !name.contains("/") && !name.contains("\\")) {
                    File stale = new File(instDir, "mods/" + name);
                    if (stale.isFile() && stale.delete()) Log.i(TAG, "Removed outdated mod " + name);
                }
            }
        }
        writeText(markerFile, GSON.toJson(m));
    }

    public static InstanceMarker readMarker(File markerFile) {
        if (!markerFile.isFile()) return null;
        try {
            return GSON.fromJson(new String(Files.readAllBytes(markerFile.toPath()), StandardCharsets.UTF_8), InstanceMarker.class);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static InstanceMarker readMarker(CraftXRPaths paths, Instance instance) {
        return readMarker(new File(paths.instanceDir(instance.id), INSTANCE_MARKER));
    }

    // ---- helpers ---------------------------------------------------------------------------

    static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2/";

    /** Libraries published by Mojang itself (never downloaded without an account). */
    static boolean isMojangLibrary(String mavenName) {
        return mavenName != null && (mavenName.startsWith("com.mojang:") || mavenName.startsWith("com.mojang.")
                || mavenName.startsWith("net.minecraft:") || mavenName.startsWith("net.minecraft."));
    }

    private static boolean addMojang(Plan plan, Set<String> seen, boolean local, DownloadTask t) {
        if (!local) return add(plan, seen, t);
        if (!seen.add(t.dest.getAbsolutePath())) return false;
        plan.localFiles.add(t);
        return true;
    }

    private static boolean add(Plan plan, Set<String> seen, DownloadTask t) {
        if (!seen.add(t.dest.getAbsolutePath())) return false;
        plan.tasks.add(t);
        if (t.expectedSize > 0) plan.knownBytes += t.expectedSize;
        return true;
    }

    /** Small metadata JSON: reuse a valid local copy, else download, verify SHA-1, save. */
    private String fetchVerified(String url, String sha1, File dest) throws IOException {
        if (dest.isFile()) {
            byte[] local = Files.readAllBytes(dest.toPath());
            if (sha1 == null || sha1.equalsIgnoreCase(sha1(local))) return new String(local, StandardCharsets.UTF_8);
        }
        Transport.Response r = http.get(url, null);
        if (!r.ok()) throw new IOException("Download failed (" + r.code + "): " + url);
        byte[] bytes = r.body.getBytes(StandardCharsets.UTF_8);
        if (sha1 != null && !sha1.equalsIgnoreCase(sha1(bytes))) {
            throw new dev.craftxr.core.download.DownloadException(dev.craftxr.core.download.DownloadException.Kind.CHECKSUM,
                    dest.getName() + ": SHA-1 mismatch");
        }
        writeBytes(dest, bytes);
        return r.body;
    }

    private static void writeText(File f, String s) throws IOException {
        writeBytes(f, s.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeBytes(File f, byte[] b) throws IOException {
        File parent = f.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
        // New file + rename: replaces a copy this app may not write to (e.g. one adb pushed for the dev import),
        // and a reader never sees half a file.
        File tmp = new File(parent, f.getName() + ".part");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(b);
        }
        try {
            java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw e;
        }
    }

    static String sha1(byte[] data) {
        try {
            StringBuilder sb = new StringBuilder(40);
            for (byte x : MessageDigest.getInstance("SHA-1").digest(data)) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String shortName(String coordinate) {
        String[] p = coordinate.split(":");
        return p.length >= 3 ? p[1] + " " + p[2] : coordinate;
    }

    /** Exposed for UI summaries. */
    public static List<String> modsFor(boolean performanceMods) {
        List<String> l = new ArrayList<>(VR_MODS);
        if (performanceMods) l.addAll(PERFORMANCE_MODS);
        return l;
    }

}
