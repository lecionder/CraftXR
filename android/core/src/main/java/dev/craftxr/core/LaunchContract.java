package dev.craftxr.core;

import com.google.gson.Gson;

/**
 * The launcher (2D, main process) hands this to the immersive game activity
 * (":game" process) as a JSON intent extra. Keep it free of secrets that must
 * not touch disk: the access token is passed in-memory via the intent only.
 */
public final class LaunchContract {
    public static final String EXTRA_REQUEST = "dev.craftxr.extra.LAUNCH_REQUEST";
    private static final Gson GSON = new Gson();

    /** Opens the immersive activity and returns (M1 handoff test). */
    public static final String MODE_TRANSITION = "transition";
    /** Boots the downloaded JRE in the game process and runs the self-test program (M4). */
    public static final String MODE_JVM_PROBE = "jvm-probe";
    /** Starts Minecraft (M5+). */
    public static final String MODE_GAME = "game";

    public static final class Request {
        /** One of the MODE_* constants; null is treated as {@link #MODE_TRANSITION} or game per transitionTestOnly. */
        public String mode;
        public String minecraftVersion;
        public String instanceId;
        public String instanceName;
        public int memoryMb;
        public float renderScale;
        public int refreshRateHz;
        /** Headset CPU/GPU level (XR_EXT_performance_settings): 25 sustained low, 50 sustained high. */
        public int perfLevel = 50;
        /** Vivecraft config values the launcher manages (string values, Vivecraft's format). */
        public java.util.Map<String, String> vivecraft;
        /** Minecraft options.txt values the launcher manages. */
        public java.util.Map<String, String> gameOptions;
        /** Singleplayer world (folder name in the instance's saves/) to open directly; null = title screen. */
        public String quickPlayWorld;
        /** Multiplayer server ("host" or "host:port") to join directly; null = title screen. */
        public String quickPlayServer;
        /** True for the M1/M6 transition test: open the immersive activity without a JVM. */
        public boolean transitionTestOnly;
        /** Put CraftXR's own mods (CraftXR Tools) in the instance; false removes them. */
        public boolean craftxrMods = true;
        /** Back up changed worlds before the game starts. */
        public boolean autoBackup = true;
        /**
         * Debug builds only: start Minecraft with an offline session under this name (no Microsoft sign-in,
         * singleplayer only) for testing with game files imported from the owner's PC. Ignored in release.
         */
        public String devOfflineName;
    }

    private LaunchContract() {}

    public static String encode(Request r) { return GSON.toJson(r); }

    public static Request decode(String json) {
        if (json == null) throw new IllegalArgumentException("Missing launch request");
        Request r = GSON.fromJson(json, Request.class);
        if (r == null || r.minecraftVersion == null) throw new IllegalArgumentException("Invalid launch request");
        return r;
    }

    public static String modeOf(Request r) {
        if (r.mode != null) return r.mode;
        return r.transitionTestOnly ? MODE_TRANSITION : MODE_GAME;
    }
}
