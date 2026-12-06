package dev.craftxr.minecraft.auth;

/**
 * A signed-in Minecraft: Java Edition account. {@link #msRefreshToken} is the only long-lived
 * secret; AccountStore encrypts it at rest. The Minecraft access token (~24 h) is kept so a
 * restart within its lifetime does not need the network.
 */
public final class Account {
    public String uuid;          // Minecraft profile id (no dashes)
    public String name;          // Minecraft username
    public String skinUrl;       // textures.minecraft.net, may be null
    public boolean skinSlim;     // "Alex" (3 px arms) model
    public String mcAccessToken;
    public long mcExpiresAtMs;
    public String msRefreshToken;
    public long signedInAtMs;

    public boolean mcTokenValid(long nowMs) {
        return mcAccessToken != null && nowMs < mcExpiresAtMs - 5 * 60_000L;
    }

    /** UUID with dashes, as Minecraft's --uuid expects. */
    public String dashedUuid() {
        if (uuid == null || uuid.length() != 32) return uuid;
        return uuid.substring(0, 8) + "-" + uuid.substring(8, 12) + "-" + uuid.substring(12, 16) + "-"
                + uuid.substring(16, 20) + "-" + uuid.substring(20);
    }
}
