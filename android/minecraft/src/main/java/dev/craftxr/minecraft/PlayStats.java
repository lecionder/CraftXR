package dev.craftxr.minecraft;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Play time. Sessions per instance are kept by CraftXR ({@code craftxr-sessions.txt}: "start end" in epoch ms per
 * line, the running session's end refreshed every half minute so a killed game loses little). Time per world comes
 * from Minecraft's own statistics ({@code saves/<world>/stats/*.json}, {@code minecraft:play_time} in ticks).
 * Pure Java, unit-tested.
 */
public final class PlayStats {
    public static final String SESSIONS_FILE = "craftxr-sessions.txt";
    private static final int MAX_SESSIONS = 500;
    /** Shorter sessions (a crash at boot, a quick look) are not counted. */
    public static final long MIN_SESSION_MS = 60_000;

    public static final class Session {
        public final long start, end;

        Session(long start, long end) {
            this.start = start;
            this.end = end;
        }

        public long length() {
            return Math.max(0, end - start);
        }
    }

    public static final class Summary {
        public long totalMs, lastWeekMs, longestMs;
        public int sessions;
        public long lastPlayed;
    }

    private PlayStats() {}

    /** Records (or extends) the session that started at {@code start}. */
    public static synchronized void touch(File instanceDir, long start, long now) throws IOException {
        File f = new File(instanceDir, SESSIONS_FILE);
        List<String> lines = f.isFile() ? new ArrayList<>(Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) : new ArrayList<>();
        String line = start + " " + Math.max(start, now);
        if (!lines.isEmpty() && lines.get(lines.size() - 1).startsWith(start + " ")) lines.set(lines.size() - 1, line);
        else lines.add(line);
        while (lines.size() > MAX_SESSIONS) lines.remove(0);
        File tmp = new File(instanceDir, SESSIONS_FILE + ".tmp");
        Files.write(tmp.toPath(), String.join("\n", lines).concat("\n").getBytes(StandardCharsets.UTF_8));
        if (!tmp.renameTo(f)) {
            Files.write(f.toPath(), String.join("\n", lines).concat("\n").getBytes(StandardCharsets.UTF_8));
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    public static List<Session> sessions(File instanceDir) {
        File f = new File(instanceDir, SESSIONS_FILE);
        if (!f.isFile()) return Collections.emptyList();
        List<Session> out = new ArrayList<>();
        try {
            for (String l : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                String[] p = l.trim().split(" ");
                if (p.length != 2) continue;
                try {
                    Session s = new Session(Long.parseLong(p[0]), Long.parseLong(p[1]));
                    if (s.length() >= MIN_SESSION_MS) out.add(s);
                } catch (NumberFormatException ignored) {
                    // skip
                }
            }
        } catch (IOException ignored) {
            // no stats
        }
        return out;
    }

    public static Summary summary(File instanceDir, long now) {
        Summary s = new Summary();
        for (Session x : sessions(instanceDir)) {
            s.sessions++;
            s.totalMs += x.length();
            s.longestMs = Math.max(s.longestMs, x.length());
            s.lastPlayed = Math.max(s.lastPlayed, x.end);
            long from = Math.max(x.start, now - 7L * 24 * 3600_000);
            if (x.end > from) s.lastWeekMs += x.end - from;
        }
        return s;
    }

    /** Seconds Minecraft counted in this world (all players' stats files), 0 if unknown. */
    public static long worldSeconds(File worldDir) {
        File[] files = new File(worldDir, "stats").listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) return 0;
        long ticks = 0;
        for (File f : files) {
            try (Reader r = new InputStreamReader(Files.newInputStream(f.toPath()), StandardCharsets.UTF_8)) {
                JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
                JsonObject stats = o.getAsJsonObject("stats");
                JsonObject custom = stats == null ? null : stats.getAsJsonObject("minecraft:custom");
                if (custom == null) continue;
                JsonElement t = custom.has("minecraft:play_time") ? custom.get("minecraft:play_time")
                        : custom.get("minecraft:play_one_minute"); // before 1.17
                if (t != null) ticks += t.getAsLong();
            } catch (IOException | RuntimeException ignored) {
                // unreadable stats
            }
        }
        return ticks / 20;
    }

    /** "3 h 20 min" style, using the given unit words. */
    public static String format(long ms, String hours, String minutes) {
        long min = ms / 60_000;
        if (min < 60) return Math.max(min, ms > 0 ? 1 : 0) + " " + minutes;
        long h = min / 60;
        long m = min % 60;
        return m == 0 ? h + " " + hours : h + " " + hours + " " + m + " " + minutes;
    }
}
