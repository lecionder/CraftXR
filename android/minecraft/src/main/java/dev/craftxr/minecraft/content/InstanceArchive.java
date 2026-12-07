package dev.craftxr.minecraft.content;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Packing an instance up to share it, and unpacking one:
 * <ul>
 *   <li>{@code .mrpack} (Modrinth's modpack format): files Modrinth hosts are listed by URL + hashes, everything
 *       else the player added (configs, options, other mods) goes into {@code overrides/}. Any Fabric launcher opens it.</li>
 *   <li>CraftXR backup ({@code .zip}): the instance folder as it is, optionally with its worlds, plus
 *       {@value #INFO} (name and Minecraft version) so it imports as a new instance.</li>
 * </ul>
 * Never included: logs, crash reports, world backups, CraftXR's install marker and caches. No Minecraft game files
 * live in an instance folder (those are under minecraft/), so neither archive carries any.
 */
public final class InstanceArchive {
    public static final String INFO = "craftxr-instance.json";
    static final String PREFIX = "instance/";
    static final long MAX_UNPACKED_BYTES = 8L * 1024 * 1024 * 1024;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** Top-level folders that never leave the headset with an instance. */
    static final Set<String> NEVER = new HashSet<>(Arrays.asList(
            "logs", "crash-reports", "backups", ".fabric", "natives", "debug", ".cache", "screenshots"));
    /** Top-level files that never leave either (CraftXR's own bookkeeping). */
    static final Set<String> NEVER_FILES = new HashSet<>(Arrays.asList(
            ".craftxr-install.json", ".craftxr-pings.json", "craftxr-sessions.txt", "usercache.json", "usernamecache.json"));
    /** Overridable content folders in a .mrpack. */
    static final List<String> PACK_FOLDERS = Arrays.asList("mods", "resourcepacks", "shaderpacks", "config");

    public static final class Info {
        public String name;
        public String minecraftVersion;
        public String loader = "fabric";
        public boolean worlds;
        public long exportedAt;
    }

    /** Looks up hosted copies by SHA-1 (lower case); see {@link ModrinthContent#hostedFiles}. */
    public interface Hosts {
        Map<String, ModrinthContent.HostedFile> find(List<String> sha1s) throws IOException;
    }

    public static final class Stats {
        public int downloads;
        public int copied;
    }

    private InstanceArchive() {}

    // ---- .mrpack --------------------------------------------------------------------------

    /**
     * @param skip file names in mods/ not to export (CraftXR's own tools mod)
     * @param hosts null: copy everything into overrides
     */
    public static Stats writeMrpack(File dir, String name, String mcVersion, String loaderVersion, Set<String> skip,
                                    Hosts hosts, File out) throws IOException {
        List<String> candidates = new ArrayList<>();
        List<File> candidateFiles = new ArrayList<>();
        for (String folder : Arrays.asList("mods", "resourcepacks", "shaderpacks")) {
            File[] files = new File(dir, folder).listFiles(File::isFile);
            if (files == null) continue;
            Arrays.sort(files);
            for (File f : files) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (folder.equals("mods") ? !n.endsWith(".jar") || skip.contains(f.getName()) : !n.endsWith(".zip")) continue;
                candidates.add(folder + "/" + f.getName());
                candidateFiles.add(f);
            }
        }
        List<String> sha1s = new ArrayList<>();
        for (File f : candidateFiles) sha1s.add(hash(f, "SHA-1"));
        Map<String, ModrinthContent.HostedFile> hosted = hosts == null ? Collections.emptyMap() : hosts.find(sha1s);

        JsonObject index = new JsonObject();
        index.addProperty("formatVersion", 1);
        index.addProperty("game", "minecraft");
        index.addProperty("versionId", "1.0.0");
        index.addProperty("name", name);
        index.addProperty("summary", "Exported from CraftXR");
        JsonArray files = new JsonArray();
        Set<String> remote = new HashSet<>();
        Stats stats = new Stats();
        for (int k = 0; k < candidates.size(); k++) {
            ModrinthContent.HostedFile h = hosted.get(sha1s.get(k));
            if (h == null || !ContentInstaller.allowedMrpackUrl(h.url)) continue;
            JsonObject f = new JsonObject();
            f.addProperty("path", candidates.get(k));
            JsonObject hashes = new JsonObject();
            hashes.addProperty("sha1", h.sha1);
            hashes.addProperty("sha512", h.sha512);
            f.add("hashes", hashes);
            JsonObject env = new JsonObject();
            env.addProperty("client", "required");
            env.addProperty("server", candidates.get(k).startsWith("mods/") ? "optional" : "unsupported");
            f.add("env", env);
            JsonArray dl = new JsonArray();
            dl.add(h.url);
            f.add("downloads", dl);
            f.addProperty("fileSize", h.size > 0 ? h.size : candidateFiles.get(k).length());
            files.add(f);
            remote.add(candidates.get(k));
            stats.downloads++;
        }
        index.add("files", files);
        JsonObject deps = new JsonObject();
        deps.addProperty("minecraft", mcVersion);
        if (loaderVersion != null) deps.addProperty("fabric-loader", loaderVersion);
        index.add("dependencies", deps);

        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
            put(z, "modrinth.index.json", GSON.toJson(index).getBytes(StandardCharsets.UTF_8));
            for (String folder : PACK_FOLDERS) {
                File d = new File(dir, folder);
                if (d.isDirectory()) stats.copied += addTree(z, d, folder, "overrides/", rel -> {
                    if (remote.contains(rel)) return false;
                    if (rel.startsWith("mods/")) {
                        String n = rel.substring(5);
                        return n.toLowerCase(Locale.ROOT).endsWith(".jar") && !n.contains("/") && !skip.contains(n);
                    }
                    return !rel.equals("config/craftxr-perf.json") && !rel.equals("config/craftxr-device.txt");
                });
            }
            File options = new File(dir, "options.txt");
            if (options.isFile()) {
                addFile(z, options, "overrides/options.txt");
                stats.copied++;
            }
        }
        return stats;
    }

    // ---- CraftXR backup ---------------------------------------------------------------------

    /** @param skipMods file names in mods/ CraftXR installs itself (re-added on import, so never duplicated) */
    public static int writeZip(File dir, Info info, Set<String> skipMods, File out) throws IOException {
        int n;
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
            put(z, INFO, GSON.toJson(info).getBytes(StandardCharsets.UTF_8));
            n = addTree(z, dir, "", PREFIX, rel -> {
                String top = rel.contains("/") ? rel.substring(0, rel.indexOf('/')) : null;
                if (top == null) return !NEVER_FILES.contains(rel) && !rel.endsWith(".tmp");
                if (NEVER.contains(top)) return false;
                if (top.equals("saves") && !info.worlds) return false;
                if (top.equals("mods") && skipMods.contains(rel.substring(5))) return false;
                return !rel.equals("config/craftxr-perf.json") && !rel.equals("config/craftxr-device.txt");
            });
        }
        return n;
    }

    /** The archive's {@value #INFO}, or null when it is not a CraftXR backup. */
    public static Info readInfo(File zip) {
        try (ZipFile z = new ZipFile(zip)) {
            ZipEntry e = z.getEntry(INFO);
            if (e == null) return null;
            try (InputStream in = z.getInputStream(e)) {
                Info i = GSON.fromJson(new String(readAll(in), StandardCharsets.UTF_8), Info.class);
                return i != null && i.minecraftVersion != null ? i : null;
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Unpacks a CraftXR backup into a (new, empty) instance folder; entries outside it are refused. */
    public static int extractZip(File zip, File instanceDir) throws IOException {
        int n = 0;
        long total = 0;
        try (ZipFile z = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> all = z.entries();
            while (all.hasMoreElements()) {
                ZipEntry e = all.nextElement();
                if (e.isDirectory() || !e.getName().startsWith(PREFIX)) continue;
                String rel = e.getName().substring(PREFIX.length());
                String top = rel.contains("/") ? rel.substring(0, rel.indexOf('/')) : null;
                if (top == null ? NEVER_FILES.contains(rel) : NEVER.contains(top)) continue;
                File dest = ContentPaths.resolveInside(instanceDir, rel);
                if (dest == null) throw new IOException("Unsafe path in archive: " + e.getName());
                File parent = dest.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
                try (InputStream in = z.getInputStream(e); OutputStream out = new FileOutputStream(dest)) {
                    byte[] buf = new byte[65536];
                    for (int r; (r = in.read(buf)) > 0; ) {
                        total += r;
                        if (total > MAX_UNPACKED_BYTES) throw new IOException("Archive is too large");
                        out.write(buf, 0, r);
                    }
                }
                if (e.getTime() > 0) //noinspection ResultOfMethodCallIgnored
                    dest.setLastModified(e.getTime());
                n++;
            }
        }
        return n;
    }

    // ---- Helpers ----------------------------------------------------------------------------

    interface Filter {
        boolean include(String rel);
    }

    private static int addTree(ZipOutputStream z, File d, String rel, String prefix, Filter filter) throws IOException {
        File[] kids = d.listFiles();
        if (kids == null) return 0;
        Arrays.sort(kids);
        int n = 0;
        for (File k : kids) {
            String r = rel.isEmpty() ? k.getName() : rel + "/" + k.getName();
            if (k.isDirectory()) {
                String top = r.contains("/") ? r.substring(0, r.indexOf('/')) : r;
                if (rel.isEmpty() && NEVER.contains(top) && prefix.equals(PREFIX)) continue;
                n += addTree(z, k, r, prefix, filter);
            } else if (k.isFile() && filter.include(r)) {
                addFile(z, k, prefix + r);
                n++;
            }
        }
        return n;
    }

    private static void addFile(ZipOutputStream z, File f, String name) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setTime(f.lastModified());
        z.putNextEntry(e);
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            for (int r; (r = in.read(buf)) > 0; ) z.write(buf, 0, r);
        }
        z.closeEntry();
    }

    private static void put(ZipOutputStream z, String name, byte[] data) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(data);
        z.closeEntry();
    }

    static String hash(File f, String algo) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance(algo);
            byte[] buf = new byte[65536];
            for (int r; (r = in.read(buf)) > 0; ) md.update(buf, 0, r);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int r; (r = in.read(buf)) > 0; ) out.write(buf, 0, r);
        return out.toByteArray();
    }
}
