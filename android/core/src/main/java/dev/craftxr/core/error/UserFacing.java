package dev.craftxr.core.error;

/**
 * Implemented by exceptions from other modules (auth, install) that already know how to
 * explain themselves; {@link UserError#from} uses it before its generic mapping.
 */
public interface UserFacing {
    String userTitle();

    String userMessage();

    boolean userRetryable();
}
