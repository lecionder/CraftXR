package dev.craftxr.minecraft.install;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.craftxr.core.Log;
import dev.craftxr.core.net.Transport;

/**
 * Resolves Fabric mods (Vivecraft, performance mods) and their required dependencies from the
 * public Modrinth API v2. Files are downloaded from Modrinth's CDN at install time; CraftXR does
 * not redistribute them.
 */
public final class Modrinth {
    public static final String DEFAULT_BASE = "https://api.modrinth.com/v2";
    private static final String TAG = "Modrinth";

    public static final class ModFile {
        public final String projectId;
        public final String projectSlug;
        public final String versionNumber;
        public final String fileName;
        public final String url;
        public final String sha1;
        public final long size;

        ModFile(String projectId, String projectSlug, String versionNumber, String fileName, String url, String sha1, long size) {
            this.projectId = projectId;
            this.projectSlug = projectSlug;
            this.versionNumber = versionNumber;
            this.fileName = fileName;
            this.url = url;
            this.sha1 = sha1;
            this.size = size;
        }
    }

    private final Transport http;
    private final String base;
    private java.util.Set<String> provided = java.util.Collections.emptySet();

    public Modrinth(Transport http) {
        this(http, DEFAULT_BASE);
    }

    public Modrinth(Transport http, String base) {
        this.http = http;
        this.base = base;
    }

    /**
     * Newest Fabric build of each project for the game version, plus required dependencies
     * (transitively). Missing optional projects are skipped; a missing required one throws.
     */
    public List<ModFile> resolve(String mcVersion, List<String> requiredProjects, List<String> optionalProjects) throws IOException {
        return resolve(mcVersion, requiredProjects, optionalProjects, java.util.Collections.<String>emptySet());
    }

    /**
     * As above, but projects whose id is in {@code provided} (the instance already has them, e.g. from a modpack)
     * are not added, nor their dependencies.
     */
    public List<ModFile> resolve(String mcVersion, List<String> requiredProjects, List<String> optionalProjects,
                                 java.util.Set<String> provided) throws IOException {
        Map<String, ModFile> out = new LinkedHashMap<>();
        this.provided = provided;
        for (String p : requiredProjects) add(mcVersion, p, true, out, 0);
        for (String p : optionalProjects) {
            try {
                add(mcVersion, p, false, out, 0);
            } catch (IOException e) {
                Log.w(TAG, "Optional mod " + p + " unavailable for " + mcVersion + ": " + e.getMessage());
            }
        }
        return new ArrayList<>(out.values());
    }

    private void add(String mc, String project, boolean required, Map<String, ModFile> out, int depth) throws IOException {
        if (depth > 8) throw new IOException("Dependency chain too deep at " + project);
        for (ModFile f : out.values()) if (f.projectId.equals(project) || f.projectSlug.equals(project)) return;
        String q = "?loaders=" + enc("[\"fabric\"]") + "&game_versions=" + enc("[\"" + mc + "\"]");
        Transport.Response r = http.get(base + "/project/" + enc(project) + "/version" + q, null);
        if (r.code == 404) throw new IOException("Mod project not found: " + project);
        if (!r.ok()) throw new IOException("Modrinth " + project + ": HTTP " + r.code);
        JsonArray versions = JsonParser.parseString(r.body).getAsJsonArray();
        JsonObject chosen = null;
        for (JsonElement e : versions) {
            JsonObject v = e.getAsJsonObject();
            String type = v.has("version_type") ? v.get("version_type").getAsString() : "release";
            if (chosen == null) chosen = v;              // newest of any type as fallback
            if ("release".equals(type)) { chosen = v; break; }
        }
        if (chosen == null) {
            if (required) throw new IOException(project + " has no Fabric build for Minecraft " + mc);
            Log.w(TAG, project + ": no Fabric build for " + mc);
            return;
        }
        JsonObject file = primaryFile(chosen.getAsJsonArray("files"));
        String projectId = chosen.get("project_id").getAsString();
        if (provided.contains(projectId) || provided.contains(project)) {
            Log.i(TAG, project + " is provided by the instance's own content; not adding CraftXR's copy");
            return;
        }
        out.put(projectId, new ModFile(projectId, project, chosen.get("version_number").getAsString(),
                file.get("filename").getAsString(), file.get("url").getAsString(),
                file.getAsJsonObject("hashes").get("sha1").getAsString(),
                file.has("size") ? file.get("size").getAsLong() : -1));
        if (chosen.has("dependencies")) {
            for (JsonElement d : chosen.getAsJsonArray("dependencies")) {
                JsonObject dep = d.getAsJsonObject();
                if (!"required".equals(dep.has("dependency_type") ? dep.get("dependency_type").getAsString() : "")) continue;
                if (!dep.has("project_id") || dep.get("project_id").isJsonNull()) continue;
                add(mc, dep.get("project_id").getAsString(), true, out, depth + 1);
            }
        }
    }

    private static JsonObject primaryFile(JsonArray files) throws IOException {
        if (files == null || files.size() == 0) throw new IOException("Modrinth version has no files");
        for (JsonElement e : files) {
            JsonObject f = e.getAsJsonObject();
            if (f.has("primary") && f.get("primary").getAsBoolean()) return f;
        }
        return files.get(0).getAsJsonObject();
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
