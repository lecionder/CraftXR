package dev.craftxr.minecraft.servers;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The last pings of every server of an instance ({@value #FILE} in the instance folder), so the status card can
 * show latency and player counts over time and how often the server was reachable. At most one sample per
 * {@link #MIN_GAP_MS} per server is kept, {@link #MAX_SAMPLES} each.
 */
public final class PingHistory {
    public static final String FILE = ".craftxr-pings.json";
    static final int MAX_SAMPLES = 96;
    static final long MIN_GAP_MS = 60_000;
    private static final Gson GSON = new Gson();

    public static final class Sample {
        public long t;
        /** -1 when the server did not answer. */
        public int ms;
        public int online;
        public int max;
    }

    public static final class Summary {
        public int samples;
        public int reachable;
        public int medianMs = -1;
        public int peakPlayers;
        public long since;

        public int uptimePercent() {
            return samples == 0 ? 0 : Math.round(100f * reachable / samples);
        }
    }

    private final Map<String, List<Sample>> servers;

    private PingHistory(Map<String, List<Sample>> servers) {
        this.servers = servers;
    }

    static String key(String address) {
        return address.trim().toLowerCase(Locale.ROOT);
    }

    public static PingHistory read(File instanceDir) {
        File f = new File(instanceDir, FILE);
        if (f.isFile()) {
            try {
                Map<String, List<Sample>> m = GSON.fromJson(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8),
                        new TypeToken<Map<String, List<Sample>>>() {}.getType());
                if (m != null) return new PingHistory(m);
            } catch (IOException | RuntimeException ignored) {
                // start over
            }
        }
        return new PingHistory(new HashMap<>());
    }

    public void write(File instanceDir) throws IOException {
        File tmp = new File(instanceDir, FILE + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(GSON.toJson(servers).getBytes(StandardCharsets.UTF_8));
        }
        File f = new File(instanceDir, FILE);
        if (!tmp.renameTo(f)) {
            Files.copy(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    /** @param status null when the server did not answer. Returns false when too soon after the last sample. */
    public boolean record(String address, ServerPing.Status status, long now) {
        List<Sample> list = servers.computeIfAbsent(key(address), k -> new ArrayList<>());
        if (!list.isEmpty() && now - list.get(list.size() - 1).t < MIN_GAP_MS) {
            // Keep the freshest result within the gap (a manual refresh replaces the last point).
            list.remove(list.size() - 1);
        }
        Sample s = new Sample();
        s.t = now;
        s.ms = status == null ? -1 : (int) Math.max(0, Math.min(Integer.MAX_VALUE, status.pingMs));
        s.online = status == null ? 0 : status.online;
        s.max = status == null ? 0 : status.max;
        list.add(s);
        while (list.size() > MAX_SAMPLES) list.remove(0);
        return true;
    }

    public List<Sample> samples(String address) {
        List<Sample> l = servers.get(key(address));
        return l == null ? new ArrayList<>() : new ArrayList<>(l);
    }

    /** Drops servers that are no longer in the list. */
    public void retain(List<String> addresses) {
        List<String> keep = new ArrayList<>();
        for (String a : addresses) keep.add(key(a));
        servers.keySet().retainAll(keep);
    }

    public static Summary summarize(List<Sample> samples) {
        Summary s = new Summary();
        List<Integer> ms = new ArrayList<>();
        for (Sample x : samples) {
            s.samples++;
            if (s.since == 0 || x.t < s.since) s.since = x.t;
            if (x.ms >= 0) {
                s.reachable++;
                ms.add(x.ms);
                s.peakPlayers = Math.max(s.peakPlayers, x.online);
            }
        }
        if (!ms.isEmpty()) {
            java.util.Collections.sort(ms);
            s.medianMs = ms.get(ms.size() / 2);
        }
        return s;
    }
}
