package dev.craftxr.minecraft.install;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import dev.craftxr.core.net.Transport;

/** Fabric loader resolution via meta.fabricmc.net (Apache-2.0 loader, public API). */
public final class FabricMeta {
    public static final String DEFAULT_BASE = "https://meta.fabricmc.net/v2";
    public static final String DEFAULT_MAVEN = "https://maven.fabricmc.net/";

    public static final class Profile {
        public String id;
        public String inheritsFrom;
        public String mainClass;
        public List<Lib> libraries = new ArrayList<>();
        /** Raw JSON, saved as versions/&lt;id&gt;/&lt;id&gt;.json for the launcher (M4). */
        public transient String raw;
    }

    public static final class Lib {
        public String name;
        public String url;
        public String sha1;
        public long size = -1;
    }

    private final Transport http;
    private final String base;

    public FabricMeta(Transport http) {
        this(http, DEFAULT_BASE);
    }

    public FabricMeta(Transport http, String base) {
        this.http = http;
        this.base = base;
    }

    /** Newest stable loader for the game version. */
    public String latestStableLoader(String mcVersion) throws IOException {
        Transport.Response r = http.get(base + "/versions/loader/" + mcVersion, null);
        if (!r.ok()) throw new IOException("Fabric meta: " + r);
        JsonArray arr = JsonParser.parseString(r.body).getAsJsonArray();
        String firstAny = null;
        for (JsonElement e : arr) {
            JsonObject loader = e.getAsJsonObject().getAsJsonObject("loader");
            String v = loader.get("version").getAsString();
            if (firstAny == null) firstAny = v;
            if (loader.has("stable") && loader.get("stable").getAsBoolean()) return v;
        }
        if (firstAny == null) throw new IOException("Fabric has no loader for Minecraft " + mcVersion);
        return firstAny;
    }

    public Profile profile(String mcVersion, String loaderVersion) throws IOException {
        Transport.Response r = http.get(base + "/versions/loader/" + mcVersion + "/" + loaderVersion + "/profile/json", null);
        if (!r.ok()) throw new IOException("Fabric profile: " + r);
        Profile p = new Gson().fromJson(r.body, Profile.class);
        if (p == null || p.id == null || p.libraries == null) throw new IOException("Fabric profile incomplete");
        p.raw = r.body;
        return p;
    }
}
