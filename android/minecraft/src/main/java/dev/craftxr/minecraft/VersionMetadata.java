package dev.craftxr.minecraft;

import java.io.File;

import dev.craftxr.core.CraftXRPaths;
import dev.craftxr.core.download.DownloadTask;

/**
 * Per-version JSON from Mojang (libraries, assets index, javaVersion, main class).
 * Metadata only - downloading it requires no account. Game jars/assets come in M3 after sign-in.
 */
public final class VersionMetadata {
    private VersionMetadata() {}

    public static File jsonFile(CraftXRPaths paths, String version) {
        return new File(paths.minecraftHome(), "versions/" + version + "/" + version + ".json");
    }

    public static DownloadTask task(CraftXRPaths paths, VersionManifest.Entry entry) {
        return new DownloadTask(entry.url, jsonFile(paths, entry.id), entry.sha1, -1,
                entry.id + ".json (version metadata)");
    }
}
