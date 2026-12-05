package dev.craftxr.minecraft.auth;

import java.io.IOException;

import dev.craftxr.core.error.UserFacing;

/** A sign-in step failed for a reason the player can understand and often fix. */
public final class AuthException extends IOException implements UserFacing {
    public enum Kind {
        NOT_CONFIGURED, CODE_EXPIRED, DECLINED, CANCELLED,
        NO_XBOX_ACCOUNT, XBOX_REGION_BLOCKED, XBOX_ADULT_VERIFICATION, XBOX_CHILD_ACCOUNT, XBOX_BANNED,
        NO_MINECRAFT, CLIENT_NOT_APPROVED, SESSION_EXPIRED, SERVICE
    }

    public final Kind kind;
    private final String title;

    public AuthException(Kind kind, String title, String message) {
        super(message);
        this.kind = kind;
        this.title = title;
    }

    @Override public String userTitle() { return title; }
    @Override public String userMessage() { return getMessage(); }

    @Override
    public boolean userRetryable() {
        return kind == Kind.CODE_EXPIRED || kind == Kind.SERVICE || kind == Kind.SESSION_EXPIRED || kind == Kind.CANCELLED;
    }

    static AuthException service(String step, Object detail) {
        return new AuthException(Kind.SERVICE, "Sign-in failed",
                step + " did not succeed (" + detail + "). Try again in a moment.");
    }

    /** XSTS "XErr" codes, documented by the Xbox Live auth service. */
    static AuthException fromXErr(long xerr) {
        if (xerr == 2148916233L) return new AuthException(Kind.NO_XBOX_ACCOUNT, "No Xbox profile",
                "This Microsoft account has no Xbox profile yet. Sign in once at minecraft.net or xbox.com to create one, then retry.");
        if (xerr == 2148916235L) return new AuthException(Kind.XBOX_REGION_BLOCKED, "Xbox Live unavailable",
                "Xbox Live is not available in this account's country or region.");
        if (xerr == 2148916236L || xerr == 2148916237L) return new AuthException(Kind.XBOX_ADULT_VERIFICATION, "Verification required",
                "This account needs adult verification on xbox.com before it can sign in.");
        if (xerr == 2148916238L) return new AuthException(Kind.XBOX_CHILD_ACCOUNT, "Child account",
                "This is a child account. An adult must add it to a Microsoft family group before it can sign in.");
        if (xerr == 2148916227L) return new AuthException(Kind.XBOX_BANNED, "Xbox account banned",
                "This account has been banned from Xbox Live.");
        return service("Xbox security token", "XErr " + xerr);
    }
}
