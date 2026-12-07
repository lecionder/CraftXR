package dev.craftxr.tools;

import net.minecraft.class_310;

import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The frame rate of every second spent in a world (no menu open), written to {@code config/craftxr-perf.json}
 * every half minute. After the session the launcher compares it with the headset's refresh rate and may suggest
 * lighter or heavier settings (PerfAdvisor). Only numbers; nothing leaves the headset.
 */
final class PerfLog {
    private static final int MAX = 3600; // an hour of samples is plenty
    private static final long SESSION = System.currentTimeMillis();
    private static final int[] fps = new int[MAX];
    private static int count, next, ticks, unsaved;

    private PerfLog() {}

    /** MinecraftClient.tick (20 per second). */
    static void tick(class_310 mc) {
        if (++ticks < 20) return;
        ticks = 0;
        if (mc.field_1687 == null || mc.field_1755 != null) return; // menus and loading don't count
        int f = mc.method_47599();
        if (f <= 0) return;
        fps[next] = f;
        next = (next + 1) % MAX;
        count = Math.min(count + 1, MAX);
        if (++unsaved >= 30) save();
    }

    private static void save() {
        unsaved = 0;
        StringBuilder sb = new StringBuilder(count * 3 + 40).append("{\"session\":").append(SESSION).append(",\"fps\":[");
        int start = count < MAX ? 0 : next;
        for (int k = 0; k < count; k++) sb.append(k == 0 ? "" : ",").append(fps[(start + k) % MAX]);
        sb.append("]}");
        File dir = new File("config");
        File tmp = new File(dir, "craftxr-perf.json.tmp");
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            try (Writer w = new OutputStreamWriter(Files.newOutputStream(tmp.toPath()), StandardCharsets.UTF_8)) {
                w.write(sb.toString());
            }
            File out = new File(dir, "craftxr-perf.json");
            if (!tmp.renameTo(out)) {
                Files.copy(tmp.toPath(), out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (IOException e) {
            CraftXRTools.log("Cannot write the frame-rate log: " + e);
        }
    }
}
