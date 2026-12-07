package dev.craftxr.minecraft;

import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class PlayStatsTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final long DAY = 24 * 3600_000L;

    @Test
    public void sessionsAreExtendedAndSummed() throws Exception {
        File inst = tmp.newFolder();
        long now = 100 * DAY;
        long a = now - 10 * DAY;
        PlayStats.touch(inst, a, a + 30_000);
        PlayStats.touch(inst, a, a + 3600_000); // same session, later heartbeat
        long b = now - DAY;
        PlayStats.touch(inst, b, b + 1800_000);
        PlayStats.touch(inst, now - 1000, now); // too short to count
        assertEquals(2, PlayStats.sessions(inst).size());
        PlayStats.Summary s = PlayStats.summary(inst, now);
        assertEquals(2, s.sessions);
        assertEquals(5400_000, s.totalMs);
        assertEquals(1800_000, s.lastWeekMs);
        assertEquals(3600_000, s.longestMs);
    }

    @Test
    public void worldTimeComesFromMinecraftStats() throws Exception {
        File w = tmp.newFolder("w");
        File stats = new File(w, "stats");
        stats.mkdirs();
        Files.write(new File(stats, "a.json").toPath(),
                "{\"stats\":{\"minecraft:custom\":{\"minecraft:play_time\":72000}},\"DataVersion\":3955}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(stats, "b.json").toPath(),
                "{\"stats\":{\"minecraft:custom\":{\"minecraft:play_one_minute\":1200}}}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(stats, "broken.json").toPath(), "{".getBytes(StandardCharsets.UTF_8));
        assertEquals(3600 + 60, PlayStats.worldSeconds(w));
    }

    @Test
    public void formatsShortly() {
        assertEquals("1 min", PlayStats.format(20_000, "h", "min"));
        assertEquals("45 min", PlayStats.format(45 * 60_000L, "h", "min"));
        assertEquals("2 h", PlayStats.format(120 * 60_000L, "h", "min"));
        assertEquals("3 h 5 min", PlayStats.format(185 * 60_000L, "h", "min"));
    }
}
