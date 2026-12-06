package dev.craftxr.core;

/**
 * One-tap performance presets for the Quest 3S. A preset sets render scale, refresh rate, render and simulation
 * distance, particles and the headset's CPU/GPU level; changing any one of those makes the profile "custom".
 */
public final class PerfProfile {
    public static final String BATTERY = "battery";
    public static final String BALANCED = "balanced";
    public static final String QUALITY = "quality";
    public static final String CUSTOM = "custom";

    private PerfProfile() {}

    public static boolean isKnown(String id) {
        return BATTERY.equals(id) || BALANCED.equals(id) || QUALITY.equals(id) || CUSTOM.equals(id);
    }

    /** Applies preset {@code id} to {@code c}; "custom" (or anything unknown) changes nothing. */
    public static void apply(LauncherConfig c, String id) {
        switch (id) {
            case BATTERY: set(c, 0.8f, 72, 6, 5, false, true); break;
            case BALANCED: set(c, 1.0f, 90, 8, 6, true, false); break;
            case QUALITY: set(c, 1.2f, 90, 10, 8, true, false); break;
            default: return;
        }
        c.perfProfile = id;
    }

    /** The preset the current values equal, or {@link #CUSTOM}. */
    public static String match(LauncherConfig c) {
        for (String id : new String[]{BATTERY, BALANCED, QUALITY}) {
            LauncherConfig p = new LauncherConfig();
            apply(p, id);
            if (Math.abs(p.renderScale - c.renderScale) < 0.001f && p.refreshRateHz == c.refreshRateHz
                    && p.renderDistance == c.renderDistance && p.simulationDistance == c.simulationDistance
                    && p.highCpuGpu == c.highCpuGpu && p.reducedParticles == c.reducedParticles) {
                return id;
            }
        }
        return CUSTOM;
    }

    /** XR_EXT_performance_settings level for the CPU and GPU domains. */
    public static int xrLevel(LauncherConfig c) {
        return c.highCpuGpu ? 50 : 25; // SUSTAINED_HIGH : SUSTAINED_LOW
    }

    private static void set(LauncherConfig c, float scale, int hz, int rd, int sd, boolean high, boolean fewerParticles) {
        c.renderScale = scale;
        c.refreshRateHz = hz;
        c.renderDistance = rd;
        c.simulationDistance = sd;
        c.highCpuGpu = high;
        c.reducedParticles = fewerParticles;
    }
}
