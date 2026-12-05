package dev.craftxr.core.download;

import java.io.IOException;

/** Download failure with a machine-readable kind so the UI can explain it and decide on retry. */
public final class DownloadException extends IOException {
    public enum Kind { NETWORK, HTTP, CHECKSUM, STORAGE, CANCELLED }

    public final Kind kind;
    public final int httpCode;

    public DownloadException(Kind kind, String message) {
        this(kind, message, 0, null);
    }

    public DownloadException(Kind kind, String message, int httpCode, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.httpCode = httpCode;
    }

    /** Whether retrying the same request might succeed. */
    public boolean isTransient() {
        switch (kind) {
            case NETWORK:
            case CHECKSUM:
                return true;
            case HTTP:
                return httpCode == 408 || httpCode == 429 || httpCode >= 500;
            default:
                return false;
        }
    }
}
