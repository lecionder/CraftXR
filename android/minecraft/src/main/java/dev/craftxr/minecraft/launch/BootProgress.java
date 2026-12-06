package dev.craftxr.minecraft.launch;

/**
 * Where a booting Minecraft (Fabric + Vivecraft) is, read from the lines of its log (instance
 * {@code logs/latest.log}). Used by the launcher's loading screen while the game boots behind the panel.
 * Stages only move forward; the fractions are from boots measured on a Quest 3S (about 25 s to VR).
 */
public final class BootProgress {
    public enum Stage {
        /** No game log yet: the JVM is starting. */
        JAVA(0f),
        /** Fabric is loading mods and applying mixins. */
        MODS(0.10f),
        /** Minecraft's bootstrap (registries, data fixers). */
        GAME(0.25f),
        /** Window, OpenGL (MobileGlues), user. */
        GRAPHICS(0.45f),
        /** Textures, sounds, models. */
        RESOURCES(0.55f),
        /** Atlases being stitched (late resource loading). */
        RESOURCES_LATE(0.75f),
        /** Vivecraft is connecting to VR; the immersive view opens next. */
        VR(0.93f);

        public final float start;

        Stage(float start) {
            this.start = start;
        }

        /** Where the next stage starts (1 for the last). */
        public float end() {
            Stage[] all = values();
            return ordinal() + 1 < all.length ? all[ordinal() + 1].start : 1f;
        }
    }

    private Stage stage = Stage.JAVA;

    public Stage stage() {
        return stage;
    }

    /** Feeds one log line; returns true if the stage moved forward. */
    public boolean line(String l) {
        Stage s = classify(l);
        if (s == null || s.ordinal() <= stage.ordinal()) return false;
        stage = s;
        return true;
    }

    static Stage classify(String l) {
        if (l.contains("Vivecraft: Connecting to OpenVR")) return Stage.VR;
        if (l.contains("Created: ") && l.contains("-atlas")) return Stage.RESOURCES_LATE;
        if (l.contains("Sound engine started")) return Stage.RESOURCES_LATE;
        if (l.contains("Reloading ResourceManager")) return Stage.RESOURCES;
        if (l.contains("Setting user:") || l.contains("Backend library: LWJGL")) return Stage.GRAPHICS;
        if (l.contains("Datafixer") || l.contains("Initializing MixinExtras")) return Stage.GAME;
        if (l.contains("Loading Minecraft ") || l.contains("Loading ") && l.contains(" mods:")) return Stage.MODS;
        return null;
    }

    /**
     * Progress to show: the stage's start, then creeping towards (not reaching) the next stage over
     * {@code typicalMs}, so a long stage still moves without ever claiming to be further than it is.
     */
    public static float display(Stage stage, long msInStage, long typicalMs) {
        float span = stage.end() - stage.start;
        double k = 1 - Math.exp(-Math.max(0, msInStage) / (double) Math.max(1, typicalMs));
        return stage.start + (float) (span * 0.9 * k);
    }
}
