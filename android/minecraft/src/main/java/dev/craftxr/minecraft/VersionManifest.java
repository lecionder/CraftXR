package dev.craftxr.minecraft;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Model of Mojang's public version index:
 * https://piston-meta.mojang.com/mc/game/version_manifest_v2.json
 * (metadata only - no game files are bundled with CraftXR).
 */
public final class VersionManifest {
    public static final String URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    public static final class Latest {
        public String release;
        public String snapshot;
    }

    public static final class Entry {
        public String id;
        public String type;          // release | snapshot | old_beta | old_alpha
        public String url;           // per-version JSON
        public String time;
        public String releaseTime;
        public String sha1;
        @SerializedName("complianceLevel") public int complianceLevel;

        public boolean isRelease() { return "release".equals(type); }
    }

    public Latest latest;
    public List<Entry> versions = new ArrayList<>();

    public static VersionManifest parse(String json) {
        VersionManifest m;
        try {
            m = new Gson().fromJson(json, VersionManifest.class);
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("Malformed version manifest", e);
        }
        if (m == null || m.versions == null) throw new IllegalArgumentException("Empty version manifest");
        return m;
    }

    public Entry find(String id) {
        for (Entry e : versions) if (e.id.equals(id)) return e;
        return null;
    }

    public List<Entry> releases() {
        List<Entry> out = new ArrayList<>();
        for (Entry e : versions) if (e.isRelease()) out.add(e);
        return Collections.unmodifiableList(out);
    }
}
