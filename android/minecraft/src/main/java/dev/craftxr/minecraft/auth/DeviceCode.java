package dev.craftxr.minecraft.auth;

/** What the player needs to see to approve the sign-in on another device. */
public final class DeviceCode {
    public final String userCode;
    public final String verificationUri;
    public final String deviceCode;
    public final long expiresAtMs;
    public final int intervalSec;
    public final String message;

    public DeviceCode(String userCode, String verificationUri, String deviceCode, long expiresAtMs, int intervalSec, String message) {
        this.userCode = userCode;
        this.verificationUri = verificationUri;
        this.deviceCode = deviceCode;
        this.expiresAtMs = expiresAtMs;
        this.intervalSec = intervalSec;
        this.message = message;
    }
}
