package dev.craftxr.minecraft.launch;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * After a session: was the game smooth? CraftXR Tools writes the frame rate of every second spent in a world to
 * {@code config/craftxr-perf.json}; this compares it with the headset's refresh rate and suggests one step lighter
 * (or heavier) settings. Pure Java, unit-tested.
 */
public final class PerfAdvisor {
    public static final String FILE = "config/craftxr-perf.json";
    /** Below this many seconds in a world there is nothing to judge. */
    public static final int MIN_SAMPLES = 90;

    public enum Kind {
        /** Lower the refresh rate to 72 Hz. */
        LOWER_REFRESH,
        /** Use a lighter performance profile. */
        LIGHTER_PROFILE,
        /** Shorten the render distance. */
        SHORTER_RENDER_DISTANCE,
        /** Smooth with room to spare: a heavier profile would look better. */
        HEAVIER_PROFILE
    }

    public static final class Result {
        public final int median, low, samples;
        public final long session;

        Result(int median, int low, int samples, long session) {
            this.median = median;
            this.low = low;
            this.samples = samples;
            this.session = session;
        }
    }

    public static final class Advice {
        public final Kind kind;
        public final Result result;

        Advice(Kind kind, Result result) {
            this.kind = kind;
            this.result = result;
        }
    }

    private PerfAdvisor() {}

    /** The last session's frame rates, or null if missing, older than {@code since} or too short. */
    public static Result read(File gameDir, long since) {
        File f = new File(gameDir, FILE);
        if (!f.isFile()) return null;
        try (Reader r = new InputStreamReader(Files.newInputStream(f.toPath()), StandardCharsets.UTF_8)) {
            JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
            long session = o.get("session").getAsLong();
            if (session < since) return null;
            JsonArray a = o.getAsJsonArray("fps");
            int[] fps = new int[a.size()];
            for (int k = 0; k < fps.length; k++) fps[k] = a.get(k).getAsInt();
            return summarize(fps, session);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static Result summarize(int[] fps, long session) {
        if (fps.length < MIN_SAMPLES) return null;
        int[] s = fps.clone();
        Arrays.sort(s);
        return new Result(s[s.length / 2], s[s.length / 10], s.length, session);
    }

    /**
     * @param refreshHz     the refresh rate the game ran at
     * @param profile       current profile (PerfProfile id)
     * @param renderDistance current render distance in chunks
     * @return advice, or null when the session was fine
     */
    public static Advice advise(Result r, int refreshHz, String profile, int renderDistance) {
        if (r == null || refreshHz <= 0) return null;
        boolean slow = r.median < refreshHz * 0.85f || r.low < refreshHz * 0.6f;
        if (slow) {
            if (refreshHz > 72) return new Advice(Kind.LOWER_REFRESH, r);
            if (!"battery".equals(profile)) return new Advice(Kind.LIGHTER_PROFILE, r);
            if (renderDistance > 4) return new Advice(Kind.SHORTER_RENDER_DISTANCE, r);
            return null;
        }
        boolean roomy = r.median >= refreshHz * 0.98f && r.low >= refreshHz * 0.93f;
        if (roomy && ("battery".equals(profile) || "balanced".equals(profile))) return new Advice(Kind.HEAVIER_PROFILE, r);
        return null;
    }
}
