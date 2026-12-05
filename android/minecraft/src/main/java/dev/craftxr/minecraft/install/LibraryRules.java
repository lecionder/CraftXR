package dev.craftxr.minecraft.install;

import java.util.List;

/**
 * Evaluates Mojang library rules for CraftXR's target: Linux-like Android on ARM64.
 * Desktop native libraries (natives-linux/windows/macos, x86_64 builds) are excluded because
 * Quest cannot load them; the Android-built LWJGL natives come with the Java runtime (M4).
 */
public final class LibraryRules {
    public static final String OS = "linux";

    private LibraryRules() {}

    /** Mojang semantics: no rules = allowed; otherwise the last matching rule wins, default disallow. */
    public static boolean allowed(List<VersionJson.Rule> rules) {
        if (rules == null || rules.isEmpty()) return true;
        boolean allowed = false;
        for (VersionJson.Rule r : rules) {
            if (r.features != null && !r.features.isEmpty()) continue; // feature-gated (demo, custom res): not ours
            if (r.os != null && r.os.name != null && !OS.equals(r.os.name)) continue;
            if (r.os != null && r.os.arch != null && !"arm64".equals(r.os.arch) && !"aarch64".equals(r.os.arch)) continue;
            allowed = "allow".equals(r.action);
        }
        return allowed;
    }

    /** True for "group:artifact:version:natives-xyz" style coordinates (1.19+ native jars). */
    public static boolean isNativeCoordinate(String mavenName) {
        if (mavenName == null) return false;
        String[] parts = mavenName.split(":");
        return parts.length >= 4 && parts[3].startsWith("natives-");
    }

    public static boolean include(VersionJson.Library lib) {
        return allowed(lib.rules) && !isNativeCoordinate(lib.name);
    }
}
