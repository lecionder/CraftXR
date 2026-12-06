package dev.craftxr.minecraft.content;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads modpack archives: Modrinth {@code .mrpack} ({@code modrinth.index.json}) and CurseForge zips
 * ({@code manifest.json}). Only Fabric packs are supported (Vivecraft is a Fabric mod here).
 */
public final class Modpacks {
    /** Refuse absurd archives (zip bombs). */
    static final long MAX_OVERRIDES_BYTES = 2L * 1024 * 1024 * 1024;

    private Modpacks() {}

    public static final class PackFile {
        /** Relative to the instance folder (mrpack), or null for CurseForge entries (resolved by id). */
        public String path;
        public String url;
        public String sha1;
        public long size = -1;
        public String cfProjectId, cfFileId;
        public boolean required = true;
    }

    public static final class Pack {
        public String format; // "mrpack" or "curseforge"
        public String name;
        public String version;
        public String minecraftVersion;
        public String loader;        // "fabric", "forge", "quilt", "neoforge"
        public String loaderVersion;
        public final List<PackFile> files = new ArrayList<>();
        /** Archive folders copied into the instance. */
        public final List<String> overrides = new ArrayList<>();
    }

    public static Pack read(File archive) throws IOException {
        try (ZipFile zip = new ZipFile(archive)) {
            ZipEntry mr = zip.getEntry("modrinth.index.json");
            if (mr != null) return readMrpack(text(zip, mr));
            ZipEntry cf = zip.getEntry("manifest.json");
            if (cf != null) return readCurseForge(text(zip, cf));
        }
        throw new IOException("Not a modpack (no modrinth.index.json or manifest.json)");
    }

    static Pack readMrpack(String json) throws IOException {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        Pack p = new Pack();
        p.format = "mrpack";
        p.name = str(o, "name");
        p.version = str(o, "versionId");
        JsonObject deps = o.getAsJsonObject("dependencies");
        if (deps == null || !deps.has("minecraft")) throw new IOException("Modpack does not name its Minecraft version");
        p.minecraftVersion = deps.get("minecraft").getAsString();
        for (String l : new String[]{"fabric-loader", "quilt-loader", "forge", "neoforge"}) {
            if (deps.has(l)) {
                p.loader = l.replace("-loader", "");
                p.loaderVersion = deps.get(l).getAsString();
                break;
            }
        }
        if (o.has("files")) {
            for (JsonElement e : o.getAsJsonArray("files")) {
                JsonObject f = e.getAsJsonObject();
                if (f.has("env") && f.get("env").isJsonObject() && "unsupported".equals(str(f.getAsJsonObject("env"), "client"))) continue;
                PackFile pf = new PackFile();
                pf.path = str(f, "path");
                if (f.has("hashes") && f.getAsJsonObject("hashes").has("sha1")) pf.sha1 = f.getAsJsonObject("hashes").get("sha1").getAsString();
                if (f.has("fileSize")) pf.size = f.get("fileSize").getAsLong();
                if (f.has("downloads") && f.getAsJsonArray("downloads").size() > 0) pf.url = f.getAsJsonArray("downloads").get(0).getAsString();
                if (f.has("env") && f.get("env").isJsonObject()) pf.required = !"optional".equals(str(f.getAsJsonObject("env"), "client"));
                p.files.add(pf);
            }
        }
        p.overrides.add("overrides/");
        p.overrides.add("client-overrides/");
        return p;
    }

    static Pack readCurseForge(String json) throws IOException {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        Pack p = new Pack();
        p.format = "curseforge";
        p.name = str(o, "name");
        p.version = str(o, "version");
        JsonObject mc = o.getAsJsonObject("minecraft");
        if (mc == null || !mc.has("version")) throw new IOException("Modpack does not name its Minecraft version");
        p.minecraftVersion = mc.get("version").getAsString();
        if (mc.has("modLoaders")) {
            for (JsonElement e : mc.getAsJsonArray("modLoaders")) {
                String id = str(e.getAsJsonObject(), "id"); // e.g. "fabric-0.16.10"
                if (id == null) continue;
                int dash = id.indexOf('-');
                p.loader = dash > 0 ? id.substring(0, dash) : id;
                p.loaderVersion = dash > 0 ? id.substring(dash + 1) : null;
                if (e.getAsJsonObject().has("primary") && e.getAsJsonObject().get("primary").getAsBoolean()) break;
            }
        }
        if (o.has("files")) {
            for (JsonElement e : o.getAsJsonArray("files")) {
                JsonObject f = e.getAsJsonObject();
                PackFile pf = new PackFile();
                pf.cfProjectId = String.valueOf(f.get("projectID").getAsLong());
                pf.cfFileId = String.valueOf(f.get("fileID").getAsLong());
                pf.required = !f.has("required") || f.get("required").getAsBoolean();
                p.files.add(pf);
            }
        }
        String ov = str(o, "overrides");
        p.overrides.add((ov == null || ov.isEmpty() ? "overrides" : ov) + "/");
        return p;
    }

    /**
     * Copies the pack's override folders into the instance. Entries that would land outside it are skipped.
     * Returns the number of files written.
     */
    public static int extractOverrides(File archive, Pack pack, File instanceDir) throws IOException {
        int n = 0;
        long total = 0;
        byte[] buf = new byte[64 * 1024];
        try (ZipFile zip = new ZipFile(archive)) {
            for (String prefix : pack.overrides) {
                for (Enumeration<? extends ZipEntry> en = zip.entries(); en.hasMoreElements(); ) {
                    ZipEntry ze = en.nextElement();
                    String name = ze.getName().replace('\\', '/');
                    if (ze.isDirectory() || !name.startsWith(prefix) || name.length() == prefix.length()) continue;
                    File dest = ContentPaths.resolveInside(instanceDir, name.substring(prefix.length()));
                    if (dest == null) continue;
                    File dir = dest.getParentFile();
                    if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
                    try (InputStream in = zip.getInputStream(ze); OutputStream out = new FileOutputStream(dest)) {
                        int r;
                        while ((r = in.read(buf)) > 0) {
                            total += r;
                            if (total > MAX_OVERRIDES_BYTES) throw new IOException("Modpack overrides are too large");
                            out.write(buf, 0, r);
                        }
                    }
                    n++;
                }
            }
        }
        return n;
    }

    private static String text(ZipFile zip, ZipEntry e) throws IOException {
        if (e.getSize() > 16L * 1024 * 1024) throw new IOException("Modpack index is too large");
        try (InputStream in = zip.getInputStream(e)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                out.write(buf, 0, r);
                if (out.size() > 16 * 1024 * 1024) throw new IOException("Modpack index is too large");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : null;
    }
}
