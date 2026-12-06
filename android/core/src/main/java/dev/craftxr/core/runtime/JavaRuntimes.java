package dev.craftxr.core.runtime;

/** Catalog of runtimes CraftXR knows how to install. Pinned by release tag + SHA-1. */
public final class JavaRuntimes {
    private JavaRuntimes() {}

    /**
     * OpenJDK 21 for Android/aarch64, built by the QuestCraft++ fork of PojavLauncher's
     * android-openjdk-build-multiarch (release {@code jre22-6.0.0}, asset {@code JRE-21.zip}).
     * Java 21 also runs every Java 17 Minecraft version CraftXR supports.
     */
    public static final JavaRuntime JRE_21 = new JavaRuntime(21, "jre-21",
            "https://github.com/QuestCraftPlusPlus/android-openjdk-build-multiarch/releases/download/jre22-6.0.0/JRE-21.zip",
            "68a7014899d292ea3429ee4ebf719a13b0d12228", 41_278_660L,
            "https://github.com/QuestCraftPlusPlus/android-openjdk-build-multiarch");

    /** Runtime able to run a game that requires {@code requiredMajor}, or null if none is available. */
    public static JavaRuntime forRequirement(int requiredMajor) {
        return requiredMajor <= JRE_21.major ? JRE_21 : null;
    }
}
