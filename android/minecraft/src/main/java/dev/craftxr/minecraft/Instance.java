package dev.craftxr.minecraft;

/** A playable profile: its own game directory (mods, saves, options) on a Minecraft version. */
public final class Instance {
    public String id;
    public String name;
    public String minecraftVersion;
    public String loader = "fabric";
    /** Null = use the launcher-wide memory setting. */
    public Integer memoryMbOverride;
    /** Null = launcher-wide performance profile; else battery / balanced / quality (PerfProfile ids). */
    public String perfProfileOverride;
    /** Null = launcher-wide render distance (chunks). */
    public Integer renderDistanceOverride;
    public long createdAt;
    public long lastPlayedAt;

    public int effectiveMemoryMb(int launcherDefault) {
        return memoryMbOverride != null ? memoryMbOverride : launcherDefault;
    }
}
