package dev.craftxr.minecraft.launch;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * First-start defaults for Vivecraft in an instance. Vivecraft starts in flat mode unless its config says
 * otherwise ({@code vrEnabled} defaults to false); CraftXR is a VR launcher, so a new instance starts in VR.
 * An existing config is the player's and is never touched. Vivecraft reads partial configs (missing keys keep
 * their defaults) and writes the full file back on exit.
 */
public final class VivecraftDefaults {
    public static final String CONFIG = "config/vivecraft-client-config.json";

    private VivecraftDefaults() {}

    /** @return true if a default config was written, false if one already existed. */
    public static boolean ensure(File gameDir) throws IOException {
        File cfg = new File(gameDir, CONFIG);
        if (cfg.exists()) return false;
        File dir = cfg.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
        // Vivecraft stores every value as a string.
        String json = "{\n  \"vrEnabled\": \"true\",\n  \"rememberVr\": \"true\"\n}\n";
        Files.write(cfg.toPath(), json.getBytes(StandardCharsets.UTF_8));
        return true;
    }
}
