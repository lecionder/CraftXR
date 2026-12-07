package dev.craftxr.minecraft.launch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

public class PerfAdvisorTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static PerfAdvisor.Result fps(int value, int count) {
        int[] a = new int[count];
        Arrays.fill(a, value);
        return PerfAdvisor.summarize(a, 1);
    }

    @Test
    public void slowAt90HzSuggests72First() {
        assertEquals(PerfAdvisor.Kind.LOWER_REFRESH, PerfAdvisor.advise(fps(60, 200), 90, "balanced", 8).kind);
        assertEquals(PerfAdvisor.Kind.LIGHTER_PROFILE, PerfAdvisor.advise(fps(50, 200), 72, "balanced", 8).kind);
        assertEquals(PerfAdvisor.Kind.SHORTER_RENDER_DISTANCE, PerfAdvisor.advise(fps(50, 200), 72, "battery", 8).kind);
        assertNull(PerfAdvisor.advise(fps(50, 200), 72, "battery", 4));
    }

    @Test
    public void smoothWithRoomSuggestsHeavierOnlyBelowQuality() {
        assertEquals(PerfAdvisor.Kind.HEAVIER_PROFILE, PerfAdvisor.advise(fps(90, 200), 90, "balanced", 8).kind);
        assertNull(PerfAdvisor.advise(fps(90, 200), 90, "quality", 10));
        assertNull(PerfAdvisor.advise(fps(84, 200), 90, "balanced", 8)); // fine, but no spare room
    }

    @Test
    public void shortOrStaleSessionsAreIgnored() throws Exception {
        assertNull(fps(30, 10));
        File game = tmp.newFolder();
        new File(game, "config").mkdirs();
        StringBuilder sb = new StringBuilder("{\"session\":5000,\"fps\":[");
        for (int k = 0; k < 120; k++) sb.append(k == 0 ? "" : ",").append(k < 15 ? 40 : 88);
        Files.write(new File(game, PerfAdvisor.FILE).toPath(), sb.append("]}").toString().getBytes(StandardCharsets.UTF_8));
        assertNull(PerfAdvisor.read(game, 6000));
        PerfAdvisor.Result r = PerfAdvisor.read(game, 4000);
        assertEquals(88, r.median);
        assertEquals(40, r.low);
        assertEquals(120, r.samples);
    }
}
