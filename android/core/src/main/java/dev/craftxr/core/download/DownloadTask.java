package dev.craftxr.core.download;

import java.io.File;

/**
 * One file to fetch. Immutable request fields plus volatile progress fields the UI may read
 * from any thread.
 */
public final class DownloadTask {
    public enum State { QUEUED, RUNNING, VERIFYING, DONE, SKIPPED, FAILED, CANCELLED }

    public final String url;
    public final File dest;
    /** Lower-case hex SHA-1, or null when the source publishes none. */
    public final String sha1;
    /** Size in bytes, or -1 if unknown before the request. */
    public final long expectedSize;
    public final String label;

    volatile State state = State.QUEUED;
    volatile long bytesDone;
    volatile long totalBytes;
    volatile Throwable error;
    volatile int attempts;
    volatile java.net.HttpURLConnection activeConnection;

    public DownloadTask(String url, File dest, String sha1, long expectedSize, String label) {
        if (url == null || dest == null) throw new IllegalArgumentException("url and dest are required");
        this.url = url;
        this.dest = dest;
        this.sha1 = sha1 == null ? null : sha1.toLowerCase(java.util.Locale.ROOT);
        this.expectedSize = expectedSize;
        this.label = label != null ? label : dest.getName();
        this.totalBytes = Math.max(expectedSize, 0);
    }

    public State state() { return state; }
    public long bytesDone() { return bytesDone; }
    public long totalBytes() { return totalBytes; }
    public Throwable error() { return error; }
    public int attempts() { return attempts; }

    public boolean isFinished() {
        State s = state;
        return s == State.DONE || s == State.SKIPPED || s == State.FAILED || s == State.CANCELLED;
    }

    public boolean isSuccessful() {
        return state == State.DONE || state == State.SKIPPED;
    }

    void resetForRetry() {
        state = State.QUEUED;
        error = null;
        attempts = 0;
    }
}
