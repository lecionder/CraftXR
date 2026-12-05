package dev.craftxr.minecraft;

import dev.craftxr.core.Version;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Minecraft versions CraftXR offers. A version is only playable in VR when a
 * Fabric build of Vivecraft with an OpenXR backend exists for it, so this list
 * is curated rather than derived from Mojang's manifest.
 * TODO(M5): verify each entry against Vivecraft's Modrinth releases and move to a remote JSON.
 */
public final class SupportedVersions {

    public static final class Supported {
        public final String id;
        public final boolean recommended;
        public final String note;

        Supported(String id, boolean recommended, String note) {
            this.id = id;
            this.recommended = recommended;
            this.note = note;
        }

        public int requiredJava() { return SupportedVersions.requiredJava(id); }
    }

    private static final List<Supported> ALL = Collections.unmodifiableList(Arrays.asList(
            new Supported("1.21.1", true, "Recommended - most mature Vivecraft build"),
            new Supported("1.21.4", false, "Newer content, Vivecraft support maturing"),
            new Supported("1.20.4", false, "Stable"),
            new Supported("1.20.1", false, "Largest mod ecosystem")
    ));

    private SupportedVersions() {}

    public static List<Supported> all() { return ALL; }

    public static Supported recommended() {
        for (Supported s : ALL) if (s.recommended) return s;
        return ALL.get(0);
    }

    public static Supported find(String id) {
        for (Supported s : ALL) if (s.id.equals(id)) return s;
        return null;
    }

    /** Supported versions that Mojang's manifest actually lists (guards against typos / pulled versions). */
    public static List<Supported> presentIn(VersionManifest manifest) {
        List<Supported> out = new ArrayList<>();
        for (Supported s : ALL) if (manifest.find(s.id) != null) out.add(s);
        return out;
    }

    /**
     * Java major version Minecraft needs. The per-version JSON's javaVersion.majorVersion
     * is authoritative once downloaded (M3); this is the fallback.
     */
    public static int requiredJava(String mcVersion) {
        Version v = Version.tryParse(mcVersion);
        if (v == null) return 21;
        if (v.atLeast("1.20.5")) return 21;
        if (v.atLeast("1.18")) return 17;
        if (v.atLeast("1.17")) return 16;
        return 8;
    }
}
