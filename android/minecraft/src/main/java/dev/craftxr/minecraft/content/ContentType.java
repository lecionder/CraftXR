package dev.craftxr.minecraft.content;

/** What the content browser installs, and where it goes inside an instance. */
public enum ContentType {
    MOD("mods", "Mods"),
    MODPACK(null, "Modpacks"),
    RESOURCE_PACK("resourcepacks", "Resource packs");

    /** Folder inside the instance, or null for modpacks (they become a new instance). */
    public final String folder;
    public final String label;

    ContentType(String folder, String label) {
        this.folder = folder;
        this.label = label;
    }
}
