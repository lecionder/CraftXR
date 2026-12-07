package dev.craftxr.minecraft.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

import dev.craftxr.core.net.Transport;

/** Modrinth API v2 (public, no key). Files come from Modrinth's CDN with their SHA-1. */
public final class ModrinthContent implements ContentSource {
    public static final String ID = "modrinth";
    public static final String DEFAULT_BASE = "https://api.modrinth.com/v2";

    private final Transport http;
    private final String base;

    public ModrinthContent(Transport http) {
        this(http, DEFAULT_BASE);
    }

    public ModrinthContent(Transport http, String base) {
        this.http = http;
        this.base = base;
    }

    @Override public String id() { return ID; }

    @Override public String displayName() { return "Modrinth"; }

    @Override public boolean available() { return true; }

    static String projectType(ContentType type) {
        switch (type) {
            case MODPACK: return "modpack";
            case RESOURCE_PACK: return "resourcepack";
            default: return "mod";
        }
    }

    @Override
    public List<ContentProject> search(ContentType type, String query, String mcVersion, List<String> modpackVersions,
                                       int offset, int limit) throws IOException {
        // facets: AND of OR-groups
        JsonArray facets = new JsonArray();
        facets.add(group("project_type:" + projectType(type)));
        if (type != ContentType.RESOURCE_PACK) facets.add(group("categories:fabric"));
        JsonArray versions = new JsonArray();
        if (type == ContentType.MODPACK) {
            for (String v : modpackVersions) versions.add("versions:" + v);
        } else {
            versions.add("versions:" + mcVersion);
        }
        if (versions.size() > 0) facets.add(versions);
        String url = base + "/search?query=" + enc(query == null ? "" : query.trim())
                + "&facets=" + enc(facets.toString()) + "&index=" + (isBlank(query) ? "downloads" : "relevance")
                + "&offset=" + offset + "&limit=" + limit;
        Transport.Response r = http.get(url, null);
        if (!r.ok()) throw new IOException("Modrinth search: HTTP " + r.code);
        List<ContentProject> out = new ArrayList<>();
        for (JsonElement e : JsonParser.parseString(r.body).getAsJsonObject().getAsJsonArray("hits")) {
            JsonObject h = e.getAsJsonObject();
            ContentProject p = new ContentProject();
            p.source = ID;
            p.type = type;
            p.id = str(h, "project_id");
            p.slug = str(h, "slug");
            p.title = str(h, "title");
            p.author = str(h, "author");
            p.description = str(h, "description");
            p.iconUrl = str(h, "icon_url");
            p.downloads = h.has("downloads") ? h.get("downloads").getAsLong() : 0;
            p.pageUrl = "https://modrinth.com/" + projectType(type) + "/" + (p.slug != null ? p.slug : p.id);
            out.add(p);
        }
        return out;
    }

    /** A file Modrinth hosts, found by its SHA-1 (for exporting a pack that downloads instead of copying). */
    public static final class HostedFile {
        public String url;
        public String sha1;
        public String sha512;
        public long size;
        public String projectId;
    }

    /** Looks up local files by SHA-1 ({@code POST /version_files}); files Modrinth does not host are absent. */
    public java.util.Map<String, HostedFile> hostedFiles(List<String> sha1s) throws IOException {
        java.util.Map<String, HostedFile> out = new java.util.HashMap<>();
        if (sha1s.isEmpty()) return out;
        JsonObject body = new JsonObject();
        JsonArray hashes = new JsonArray();
        for (String h : sha1s) hashes.add(h);
        body.add("hashes", hashes);
        body.addProperty("algorithm", "sha1");
        Transport.Response r = http.postJson(base + "/version_files", body.toString(), null);
        if (!r.ok()) throw new IOException("Modrinth version_files: HTTP " + r.code);
        JsonObject all = JsonParser.parseString(r.body).getAsJsonObject();
        for (java.util.Map.Entry<String, JsonElement> e : all.entrySet()) {
            JsonObject v = e.getValue().getAsJsonObject();
            if (!v.has("files")) continue;
            for (JsonElement fe : v.getAsJsonArray("files")) {
                JsonObject f = fe.getAsJsonObject();
                JsonObject h = f.has("hashes") ? f.getAsJsonObject("hashes") : null;
                if (h == null || !h.has("sha1") || !e.getKey().equalsIgnoreCase(h.get("sha1").getAsString())) continue;
                HostedFile hf = new HostedFile();
                hf.url = str(f, "url");
                hf.sha1 = h.get("sha1").getAsString();
                hf.sha512 = h.has("sha512") ? h.get("sha512").getAsString() : null;
                hf.size = f.has("size") ? f.get("size").getAsLong() : -1;
                hf.projectId = str(v, "project_id");
                if (hf.url != null && hf.sha512 != null) out.put(e.getKey().toLowerCase(java.util.Locale.ROOT), hf);
            }
        }
        return out;
    }

    @Override
    public java.util.Map<String, String> iconUrls(List<String> projectIds) throws IOException {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        if (projectIds.isEmpty()) return out;
        JsonArray ids = new JsonArray();
        for (String id : projectIds) ids.add(id);
        Transport.Response r = http.get(base + "/projects?ids=" + enc(ids.toString()), null);
        if (!r.ok()) throw new IOException("Modrinth projects: HTTP " + r.code);
        for (JsonElement e : JsonParser.parseString(r.body).getAsJsonArray()) {
            JsonObject p = e.getAsJsonObject();
            String icon = str(p, "icon_url");
            String id = str(p, "id");
            if (id != null) out.put(id, icon == null ? "" : icon);
        }
        return out;
    }

    @Override
    public ContentFile latestFile(String projectId, ContentType type, String mcVersion, List<String> modpackVersions) throws IOException {
        String loaders = type == ContentType.RESOURCE_PACK ? "[\"minecraft\"]" : "[\"fabric\"]";
        String q = "?loaders=" + enc(loaders);
        if (type != ContentType.MODPACK) q += "&game_versions=" + enc("[\"" + mcVersion + "\"]");
        Transport.Response r = http.get(base + "/project/" + enc(projectId) + "/version" + q, null);
        if (r.code == 404) return null;
        if (!r.ok()) throw new IOException("Modrinth versions of " + projectId + ": HTTP " + r.code);
        JsonObject chosen = null;
        for (JsonElement e : JsonParser.parseString(r.body).getAsJsonArray()) {
            JsonObject v = e.getAsJsonObject();
            if (type == ContentType.MODPACK && !anyIn(v.getAsJsonArray("game_versions"), modpackVersions)) continue;
            String vt = v.has("version_type") ? v.get("version_type").getAsString() : "release";
            if (chosen == null) chosen = v; // newest of any type as fallback
            if ("release".equals(vt)) {
                chosen = v;
                break;
            }
        }
        return chosen == null ? null : toFile(chosen);
    }

    @Override
    public ContentFile file(String projectId, String versionId) throws IOException {
        Transport.Response r = http.get(base + "/version/" + enc(versionId), null);
        if (!r.ok()) throw new IOException("Modrinth version " + versionId + ": HTTP " + r.code);
        return toFile(JsonParser.parseString(r.body).getAsJsonObject());
    }

    private static ContentFile toFile(JsonObject v) throws IOException {
        JsonArray files = v.getAsJsonArray("files");
        if (files == null || files.size() == 0) throw new IOException("Modrinth version has no files");
        JsonObject f = files.get(0).getAsJsonObject();
        for (JsonElement e : files) {
            if (e.getAsJsonObject().has("primary") && e.getAsJsonObject().get("primary").getAsBoolean()) {
                f = e.getAsJsonObject();
                break;
            }
        }
        ContentFile out = new ContentFile();
        out.source = ID;
        out.projectId = str(v, "project_id");
        out.versionId = str(v, "id");
        out.versionName = str(v, "version_number");
        out.fileName = str(f, "filename");
        out.url = str(f, "url");
        if (f.has("hashes") && f.getAsJsonObject("hashes").has("sha1")) out.sha1 = f.getAsJsonObject("hashes").get("sha1").getAsString();
        if (f.has("size")) out.size = f.get("size").getAsLong();
        if (v.has("game_versions")) for (JsonElement g : v.getAsJsonArray("game_versions")) out.gameVersions.add(g.getAsString());
        if (v.has("dependencies")) {
            for (JsonElement d : v.getAsJsonArray("dependencies")) {
                JsonObject dep = d.getAsJsonObject();
                String kind = str(dep, "dependency_type");
                String pid = str(dep, "project_id");
                if (pid == null) continue;
                if ("required".equals(kind)) out.requiredProjects.add(pid);
                else if ("incompatible".equals(kind)) out.incompatibleProjects.add(pid);
            }
        }
        return out;
    }

    /** Modrinth CDN URLs look like https://cdn.modrinth.com/data/<projectId>/versions/<versionId>/<file>. */
    public static String projectIdFromCdnUrl(String url) {
        if (url == null) return null;
        int i = url.indexOf("/data/");
        if (i < 0) return null;
        int start = i + "/data/".length();
        int end = url.indexOf('/', start);
        return end > start ? url.substring(start, end) : null;
    }

    private static JsonArray group(String facet) {
        JsonArray a = new JsonArray();
        a.add(facet);
        return a;
    }

    private static boolean anyIn(JsonArray arr, List<String> wanted) {
        if (arr == null) return false;
        for (JsonElement e : arr) if (wanted.contains(e.getAsString())) return true;
        return false;
    }

    static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
