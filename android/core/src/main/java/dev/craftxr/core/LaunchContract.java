package dev.craftxr.core;

import com.google.gson.Gson;

/**
 * The launcher (2D, main process) hands this to the immersive game activity
 * (":game" process) as a JSON intent extra. Keep it free of secrets that must
 * not touch disk: the access token is passed in-memory via the intent only.
 */
public final class LaunchContract {
    public static final String EXTRA_REQUEST = "dev.craftxr.extra.LAUNCH_REQUEST";
    private static final Gson GSON = new Gson();

    public static final class Request {
        public String minecraftVersion;
        public String instanceId;
        public String instanceName;
        public int memoryMb;
        public float renderScale;
        public int refreshRateHz;
        /** True for the M1/M6 transition test: open the immersive activity without a JVM. */
        public boolean transitionTestOnly;
    }

    private LaunchContract() {}

    public static String encode(Request r) { return GSON.toJson(r); }

    public static Request decode(String json) {
        if (json == null) throw new IllegalArgumentException("Missing launch request");
        Request r = GSON.fromJson(json, Request.class);
        if (r == null || r.minecraftVersion == null) throw new IllegalArgumentException("Invalid launch request");
        return r;
    }
}
