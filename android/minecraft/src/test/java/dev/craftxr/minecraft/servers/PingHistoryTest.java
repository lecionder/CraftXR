package dev.craftxr.minecraft.servers;

import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.Collections;

public class PingHistoryTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static ServerPing.Status st(int ms, int online) {
        ServerPing.Status s = new ServerPing.Status();
        s.pingMs = ms;
        s.online = online;
        s.max = 20;
        return s;
    }

    @Test
    public void recordsSummarizesAndPersists() throws IOException {
        File dir = tmp.newFolder();
        PingHistory h = PingHistory.read(dir);
        long t = 1_000_000;
        h.record("Play.Example.com", st(80, 3), t);
        h.record("play.example.com", st(50, 9), t + 10_000);       // within the gap: replaces
        h.record("play.example.com", null, t + 120_000);
        h.record("play.example.com", st(120, 5), t + 240_000);
        h.record("other:25566", st(30, 1), t);
        h.write(dir);

        PingHistory back = PingHistory.read(dir);
        assertEquals(3, back.samples("PLAY.example.com").size());
        PingHistory.Summary s = PingHistory.summarize(back.samples("play.example.com"));
        assertEquals(3, s.samples);
        assertEquals(2, s.reachable);
        assertEquals(67, s.uptimePercent());
        assertEquals(120, s.medianMs);
        assertEquals(9, s.peakPlayers);

        back.retain(Collections.singletonList("other:25566"));
        assertEquals(0, back.samples("play.example.com").size());
        for (int k = 0; k < 200; k++) back.record("other:25566", st(10, 0), t + k * 100_000L);
        assertEquals(PingHistory.MAX_SAMPLES, back.samples("other:25566").size());
    }

    @Test
    public void parsesPlayerSample() throws IOException {
        ServerPing.Status s = ServerPing.parseStatus("{\"players\":{\"online\":2,\"max\":10,\"sample\":[{\"name\":\"Alex\",\"id\":\"x\"},{\"name\":\"§aSteve\"}]}}");
        assertEquals(2, s.sample.size());
        assertEquals("Steve", s.sample.get(1));
    }
}
