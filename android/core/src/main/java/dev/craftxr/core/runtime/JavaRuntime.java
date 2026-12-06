package dev.craftxr.core.runtime;

/**
 * A pinned ARM64 Android build of OpenJDK that CraftXR downloads at runtime (never bundled).
 * Builds are GPL-2.0 with the Classpath Exception; {@link #sourceUrl} is the source offer.
 */
public final class JavaRuntime {
    /** Highest Java feature version this build can run (and the version it is). */
    public final int major;
    /** Folder name under {@code runtimes/}. */
    public final String id;
    public final String url;
    public final String sha1;
    public final long size;
    public final String sourceUrl;

    public JavaRuntime(int major, String id, String url, String sha1, long size, String sourceUrl) {
        this.major = major;
        this.id = id;
        this.url = url;
        this.sha1 = sha1;
        this.size = size;
        this.sourceUrl = sourceUrl;
    }

    /** Relative path of HotSpot inside the extracted runtime. */
    public static final String LIBJVM = "lib/server/libjvm.so";

    @Override
    public String toString() {
        return "Java " + major + " (" + id + ")";
    }
}
