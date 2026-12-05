package dev.craftxr.core.error;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLException;

import dev.craftxr.core.download.DownloadException;

/**
 * Turns an exception into something a player can act on: a short title, an explanation,
 * and whether "Retry" makes sense. Pure Java so the mapping is unit-tested.
 */
public final class UserError {
    public enum Kind { NETWORK, SERVER, STORAGE, CORRUPT, CANCELLED, INTERNAL }

    public final Kind kind;
    public final String title;
    public final String message;
    public final boolean retryable;
    public final Throwable cause;

    private UserError(Kind kind, String title, String message, boolean retryable, Throwable cause) {
        this.kind = kind;
        this.title = title;
        this.message = message;
        this.retryable = retryable;
        this.cause = cause;
    }

    public static UserError from(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
            if (c instanceof UserFacing) {
                UserFacing u = (UserFacing) c;
                return new UserError(Kind.SERVER, u.userTitle(), u.userMessage(), u.userRetryable(), t);
            }
        }
        Throwable root = t;
        // Unwrap RuntimeException/ExecutionException wrappers around the IO cause.
        while (root != null && !(root instanceof IOException) && root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        if (root instanceof DownloadException) {
            DownloadException d = (DownloadException) root;
            switch (d.kind) {
                case STORAGE:
                    return new UserError(Kind.STORAGE, "Not enough storage",
                            "Free up space on the headset (uninstall apps or delete old instances), then retry. "
                                    + detail(d), true, t);
                case CHECKSUM:
                    return new UserError(Kind.CORRUPT, "Download was corrupted",
                            "A file did not match its expected checksum, even after retrying. "
                                    + "This is usually an unstable connection.", true, t);
                case CANCELLED:
                    return new UserError(Kind.CANCELLED, "Download cancelled",
                            "Partial files were kept, so the next attempt resumes where it stopped.", true, t);
                case HTTP:
                    if (d.httpCode == 404 || d.httpCode == 410) {
                        return new UserError(Kind.SERVER, "File not found on server",
                                "The server no longer offers a required file (HTTP " + d.httpCode
                                        + "). Try a different version or update CraftXR.", false, t);
                    }
                    if (d.httpCode == 401 || d.httpCode == 403) {
                        return new UserError(Kind.SERVER, "Access denied",
                                "The server refused the request (HTTP " + d.httpCode + "). Sign in again.", false, t);
                    }
                    return new UserError(Kind.SERVER, "Server problem",
                            "The download server answered HTTP " + d.httpCode + ". Try again in a few minutes.",
                            d.isTransient(), t);
                case NETWORK:
                default:
                    return network(t, d.getCause() != null ? d.getCause() : d);
            }
        }
        if (root instanceof UnknownHostException || root instanceof ConnectException
                || root instanceof SocketTimeoutException || root instanceof SSLException) {
            return network(t, root);
        }
        if (root instanceof IOException) {
            String m = String.valueOf(root.getMessage());
            if (m.contains("ENOSPC") || m.contains("No space left")) {
                return new UserError(Kind.STORAGE, "Not enough storage",
                        "The headset ran out of space while writing files.", true, t);
            }
            return new UserError(Kind.NETWORK, "Something went wrong", m, true, t);
        }
        return new UserError(Kind.INTERNAL, "Unexpected error",
                (t == null ? "Unknown" : t.getClass().getSimpleName() + ": " + t.getMessage())
                        + "\nThe log file has the details.", false, t);
    }

    private static UserError network(Throwable original, Throwable root) {
        String why;
        if (root instanceof UnknownHostException) why = "The server address could not be resolved.";
        else if (root instanceof SocketTimeoutException) why = "The connection timed out.";
        else if (root instanceof SSLException) why = "A secure connection could not be established (check the headset's date and time).";
        else why = "The connection failed.";
        return new UserError(Kind.NETWORK, "No connection",
                why + " Check that the headset is on Wi-Fi, then retry.", true, original);
    }

    private static String detail(Throwable t) {
        return t.getMessage() == null ? "" : "(" + t.getMessage() + ")";
    }
}
