package dev.craftxr.minecraft.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import dev.craftxr.core.net.Transport;

/**
 * CurseForge API v1. Needs an API key from the CurseForge console (build: {@code craftxr.curseforgeApiKey} in
 * secrets.properties); without one the source is unavailable. Authors can forbid third-party downloads: such
 * files have no download URL and are shown as "website only", never fetched another way.
 */
public final class CurseForgeContent implements ContentSource {
    public static final String ID = "curseforge";
    public static final String DEFAULT_BASE = "https://api.curseforge.com/v1";
    static final int GAME_MINECRAFT = 432;
    static final int CLASS_MODS = 6;
    static final int CLASS_MODPACKS = 4471;
    static final int CLASS_RESOURCE_PACKS = 12;
    static final int LOADER_FABRIC = 4;
    static final int RELATION_INCOMPATIBLE = 5;
    private static final int RELATION_REQUIRED = 3;
    static final int HASH_SHA1 = 1;

    private final Transport http;
    private final String base;
    private final String apiKey;

    public CurseForgeContent(Transport http, String apiKey) {
        this(http, apiKey, DEFAULT_BASE);
    }

    public CurseForgeContent(Transport http, String apiKey, String base) {
        this.http = http;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.base = base;
    }

    @Override public String id() { return ID; }

    @Override public String displayName() { return "CurseForge"; }

    @Override public boolean available() { return !apiKey.isEmpty(); }

    static int classId(ContentType type) {
        switch (type) {
            case MODPACK: return CLASS_MODPACKS;
            case RESOURCE_PACK: return CLASS_RESOURCE_PACKS;
            default: return CLASS_MODS;
        }
    }

    private Map<String, String> headers() {
        return Collections.singletonMap("x-api-key", apiKey);
    }

    private JsonObject get(String path) throws IOException {
        if (!available()) throw new IOException("CurseForge needs an API key in this build");
        Transport.Response r = http.get(base + path, headers());
        if (r.code == 403) throw new IOException("CurseForge refused the API key (HTTP 403)");
        if (!r.ok()) throw new IOException("CurseForge " + path.split("\\?")[0] + ": HTTP " + r.code);
        return JsonParser.parseString(r.body).getAsJsonObject();
    }

    @Override
    public List<ContentProject> search(ContentType type, String query, String mcVersion, List<String> modpackVersions,
                                       int offset, int limit) throws IOException {
        StringBuilder q = new StringBuilder("/mods/search?gameId=").append(GAME_MINECRAFT)
                .append("&classId=").append(classId(type))
                .append("&sortField=2&sortOrder=desc") // popularity
                .append("&index=").append(offset).append("&pageSize=").append(limit);
        if (type != ContentType.RESOURCE_PACK) q.append("&modLoaderType=").append(LOADER_FABRIC);
        if (type != ContentType.MODPACK) q.append("&gameVersion=").append(ModrinthContent.enc(mcVersion));
        if (query != null && !query.trim().isEmpty()) q.append("&searchFilter=").append(ModrinthContent.enc(query.trim()));
        List<ContentProject> out = new ArrayList<>();
        for (JsonElement e : get(q.toString()).getAsJsonArray("data")) {
            JsonObject m = e.getAsJsonObject();
            ContentProject p = new ContentProject();
            p.source = ID;
            p.type = type;
            p.id = String.valueOf(m.get("id").getAsLong());
            p.slug = ModrinthContent.str(m, "slug");
            p.title = ModrinthContent.str(m, "name");
            p.description = ModrinthContent.str(m, "summary");
            p.downloads = m.has("downloadCount") ? m.get("downloadCount").getAsLong() : 0;
            JsonArray authors = m.getAsJsonArray("authors");
            if (authors != null && authors.size() > 0) p.author = ModrinthContent.str(authors.get(0).getAsJsonObject(), "name");
            if (m.has("logo") && m.get("logo").isJsonObject()) p.iconUrl = ModrinthContent.str(m.getAsJsonObject("logo"), "thumbnailUrl");
            if (m.has("links") && m.get("links").isJsonObject()) p.pageUrl = ModrinthContent.str(m.getAsJsonObject("links"), "websiteUrl");
            out.add(p);
        }
        return out;
    }

    @Override
    public Map<String, String> iconUrls(List<String> projectIds) throws IOException {
        Map<String, String> out = new java.util.HashMap<>();
        if (projectIds.isEmpty()) return out;
        if (!available()) throw new IOException("CurseForge needs an API key in this build");
        JsonArray ids = new JsonArray();
        for (String id : projectIds) {
            try {
                ids.add(Long.parseLong(id));
            } catch (NumberFormatException ignored) {
                // not a CurseForge id
            }
        }
        JsonObject body = new JsonObject();
        body.add("modIds", ids);
        Transport.Response r = http.postJson(base + "/mods", body.toString(), headers());
        if (r.code == 403) throw new IOException("CurseForge refused the API key (HTTP 403)");
        if (!r.ok()) throw new IOException("CurseForge /mods: HTTP " + r.code);
        for (JsonElement e : JsonParser.parseString(r.body).getAsJsonObject().getAsJsonArray("data")) {
            JsonObject m = e.getAsJsonObject();
            String icon = m.has("logo") && m.get("logo").isJsonObject()
                    ? ModrinthContent.str(m.getAsJsonObject("logo"), "thumbnailUrl") : null;
            out.put(String.valueOf(m.get("id").getAsLong()), icon == null ? "" : icon);
        }
        return out;
    }

    @Override
    public ContentFile latestFile(String projectId, ContentType type, String mcVersion, List<String> modpackVersions) throws IOException {
        StringBuilder q = new StringBuilder("/mods/").append(ModrinthContent.enc(projectId)).append("/files?pageSize=50");
        if (type != ContentType.RESOURCE_PACK) q.append("&modLoaderType=").append(LOADER_FABRIC);
        if (type != ContentType.MODPACK) q.append("&gameVersion=").append(ModrinthContent.enc(mcVersion));
        ContentFile best = null;
        int bestRelease = 99;
        long bestDate = Long.MIN_VALUE;
        for (JsonElement e : get(q.toString()).getAsJsonArray("data")) {
            ContentFile f = toFile(e.getAsJsonObject());
            if (type == ContentType.MODPACK && Collections.disjoint(f.gameVersions, modpackVersions)) continue;
            JsonObject o = e.getAsJsonObject();
            int release = o.has("releaseType") ? o.get("releaseType").getAsInt() : 1; // 1 release, 2 beta, 3 alpha
            long date = o.has("fileDate") ? java.time.Instant.parse(o.get("fileDate").getAsString()).toEpochMilli() : 0;
            if (best == null || release < bestRelease || (release == bestRelease && date > bestDate)) {
                best = f;
                bestRelease = release;
                bestDate = date;
            }
        }
        return best;
    }

    @Override
    public ContentFile file(String projectId, String fileId) throws IOException {
        return toFile(get("/mods/" + ModrinthContent.enc(projectId) + "/files/" + ModrinthContent.enc(fileId))
                .getAsJsonObject("data"));
    }

    static ContentFile toFile(JsonObject o) {
        ContentFile f = new ContentFile();
        f.source = ID;
        f.projectId = String.valueOf(o.get("modId").getAsLong());
        f.versionId = String.valueOf(o.get("id").getAsLong());
        f.versionName = ModrinthContent.str(o, "displayName");
        f.fileName = ModrinthContent.str(o, "fileName");
        f.url = ModrinthContent.str(o, "downloadUrl");
        if (o.has("fileLength")) f.size = o.get("fileLength").getAsLong();
        if (o.has("hashes")) {
            for (JsonElement h : o.getAsJsonArray("hashes")) {
                JsonObject ho = h.getAsJsonObject();
                if (ho.get("algo").getAsInt() == HASH_SHA1) f.sha1 = ho.get("value").getAsString().toLowerCase(java.util.Locale.ROOT);
            }
        }
        if (o.has("gameVersions")) {
            for (JsonElement g : o.getAsJsonArray("gameVersions")) {
                String v = g.getAsString();
                if (!v.isEmpty() && Character.isDigit(v.charAt(0))) f.gameVersions.add(v); // skip "Fabric", "Client"…
            }
        }
        if (o.has("dependencies")) {
            for (JsonElement d : o.getAsJsonArray("dependencies")) {
                JsonObject dep = d.getAsJsonObject();
                int rel = dep.get("relationType").getAsInt();
                if (rel == RELATION_REQUIRED) f.requiredProjects.add(String.valueOf(dep.get("modId").getAsLong()));
                else if (rel == RELATION_INCOMPATIBLE) f.incompatibleProjects.add(String.valueOf(dep.get("modId").getAsLong()));
            }
        }
        return f;
    }
}
