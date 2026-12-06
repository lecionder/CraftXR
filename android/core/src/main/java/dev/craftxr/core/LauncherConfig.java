package dev.craftxr.core;

/**
 * User-facing launcher settings, persisted as JSON by {@link ConfigStore}.
 * Field names are the on-disk schema: rename only with a migration in ConfigStore.
 */
public final class LauncherConfig {
    public static final int SCHEMA = 2;

    public int schema = SCHEMA;

    /** Instance the PLAY button launches (see InstanceStore). */
    public String selectedInstanceId;

    /** Schema 1 field; only read to migrate into a first instance. */
    @Deprecated
    public String selectedVersion = "1.21.1";

    /** Java heap for the game in MB. Quest 3S has 8 GB RAM; ~2 GB is a safe default. */
    public int memoryMb = 2048;

    /** Vivecraft render-scale multiplier (1.0 = native eye buffer). */
    public float renderScale = 1.0f;

    /** Target refresh rate in Hz (Quest 3S: 72/90/120). */
    public int refreshRateHz = 90;

    /** Install Sodium & friends alongside Fabric + Vivecraft. */
    public boolean performanceMods = true;

    /** Developer: enable the 2D -> immersive transition test from the PLAY button. */
    public boolean devImmersiveTest = false;

    /** Developer (debug builds): player name for the offline test with game files imported from the PC. */
    public String devOfflineName = "Steve";

    /** Developer: verbose logging. */
    public boolean verboseLogging = false;

    /** Clamp values coming from disk or UI to supported ranges. */
    public LauncherConfig sanitize() {
        if (memoryMb < 1024) memoryMb = 1024;
        if (memoryMb > 4096) memoryMb = 4096;
        if (renderScale < 0.5f || Float.isNaN(renderScale)) renderScale = 0.5f;
        if (renderScale > 1.5f) renderScale = 1.5f;
        if (refreshRateHz != 72 && refreshRateHz != 90 && refreshRateHz != 120) refreshRateHz = 90;
        if (devOfflineName == null || !devOfflineName.matches("[A-Za-z0-9_]{3,16}")) devOfflineName = "Steve";
        if (selectedVersion == null || selectedVersion.isEmpty()) selectedVersion = "1.21.1";
        return this;
    }
}
