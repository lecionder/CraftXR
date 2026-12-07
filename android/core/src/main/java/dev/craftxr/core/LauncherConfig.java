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

    /** Performance profile ({@link PerfProfile} id), or "custom" once the player changes a single value. */
    public String perfProfile = PerfProfile.BALANCED;

    /** Minecraft render distance in chunks (options.txt). */
    public int renderDistance = 8;

    /** Minecraft simulation distance in chunks (options.txt, minimum 5). */
    public int simulationDistance = 6;

    /** Headset CPU/GPU level: sustained high (true) or sustained low, which saves battery and heat (false). */
    public boolean highCpuGpu = true;

    /** CraftXR's own in-game mods (CraftXR Menu: F3, quick commands, HUD). Off = vanilla Vivecraft. */
    public boolean craftxrMods = true;

    /** Back up every changed world before playing (newest 3 automatic backups kept per world). */
    public boolean autoBackup = true;

    /** The first-launch guide was shown (or skipped). */
    public boolean onboardingDone = false;

    /** Minecraft particles: decreased instead of all. */
    public boolean reducedParticles = false;

    // ---- VR comfort (written into Vivecraft's config when changed here) ----

    /** Snap-turn angle in degrees; 0 = smooth turning. One of {@link #TURN_STEPS}. */
    public int turnDegrees = 45;

    /** Seated play (Vivecraft: seated mode). */
    public boolean seated = false;

    /** Smooth movement only, no teleport. */
    public boolean freeMoveOnly = false;

    /** Smooth movement follows the head instead of the controller. */
    public boolean moveWithHead = false;

    /** Narrow the view while moving (reduces motion sickness). */
    public boolean comfortVignette = false;

    /** Swap the main hand to the left controller. */
    public boolean leftHanded = false;

    public static final int[] TURN_STEPS = {0, 36, 45, 90};

    /**
     * Vivecraft's 3D menu world behind the main menu. Building it takes ~11 s of every CPU core and ~150 MB right
     * after VR starts, so it is off by default (the menu shows the panorama instead).
     */
    public boolean menuWorld = false;

    /** Install Sodium & friends alongside Fabric + Vivecraft. */
    public boolean performanceMods = true;

    /** Developer: enable the 2D -> immersive transition test from the PLAY button. */
    public boolean devImmersiveTest = false;

    /** Developer (debug builds): player name for the offline test with game files imported from the PC. */
    public String devOfflineName = "Steve";

    /** Launcher (and Minecraft) language: "" = system, "en" or "tr". */
    public String language = "";

    /** Developer: verbose logging. */
    public boolean verboseLogging = false;

    /** An independent copy (per-instance overrides are applied to a copy, never to the saved settings). */
    public LauncherConfig copy() {
        com.google.gson.Gson gson = new com.google.gson.Gson();
        return gson.fromJson(gson.toJson(this), LauncherConfig.class).sanitize();
    }

    /** Clamp values coming from disk or UI to supported ranges. */
    public LauncherConfig sanitize() {
        if (memoryMb < 1024) memoryMb = 1024;
        if (memoryMb > 4096) memoryMb = 4096;
        if (renderScale < 0.5f || Float.isNaN(renderScale)) renderScale = 0.5f;
        if (renderScale > 1.5f) renderScale = 1.5f;
        if (refreshRateHz != 72 && refreshRateHz != 90 && refreshRateHz != 120) refreshRateHz = 90;
        if (renderDistance < 2) renderDistance = 2;
        if (renderDistance > 16) renderDistance = 16;
        if (simulationDistance < 5) simulationDistance = 5;
        if (simulationDistance > 16) simulationDistance = 16;
        if (!PerfProfile.isKnown(perfProfile)) perfProfile = PerfProfile.CUSTOM;
        boolean turnOk = false;
        for (int t : TURN_STEPS) turnOk |= t == turnDegrees;
        if (!turnOk) turnDegrees = 45;
        if (!"en".equals(language) && !"tr".equals(language)) language = "";
        if (devOfflineName == null || !devOfflineName.matches("[A-Za-z0-9_]{3,16}")) devOfflineName = "Steve";
        if (selectedVersion == null || selectedVersion.isEmpty()) selectedVersion = "1.21.1";
        return this;
    }
}
