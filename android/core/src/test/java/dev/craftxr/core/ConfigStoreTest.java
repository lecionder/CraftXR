package dev.craftxr.core;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class ConfigStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void roundTripsAndOverwrites() throws Exception {
        File f = new File(tmp.getRoot(), "config/launcher.json");
        ConfigStore store = new ConfigStore(f);
        LauncherConfig c = store.load();
        assertEquals("1.21.1", c.selectedVersion);

        c.selectedVersion = "1.20.1";
        c.memoryMb = 3072;
        store.save(c);
        c.refreshRateHz = 120;
        store.save(c); // second save must replace the existing file

        LauncherConfig loaded = new ConfigStore(f).load();
        assertEquals("1.20.1", loaded.selectedVersion);
        assertEquals(3072, loaded.memoryMb);
        assertEquals(120, loaded.refreshRateHz);
    }

    @Test public void clampsOutOfRangeValues() throws Exception {
        File f = tmp.newFile("c.json");
        Files.write(f.toPath(), "{\"memoryMb\":99999,\"refreshRateHz\":61,\"renderScale\":9}".getBytes(StandardCharsets.UTF_8));
        LauncherConfig c = new ConfigStore(f).load();
        assertEquals(4096, c.memoryMb);
        assertEquals(90, c.refreshRateHz);
        assertEquals(1.5f, c.renderScale, 0.0001f);
    }

    @Test public void corruptFileFallsBackToDefaults() throws Exception {
        File f = tmp.newFile("bad.json");
        Files.write(f.toPath(), "{not json".getBytes(StandardCharsets.UTF_8));
        LauncherConfig c = new ConfigStore(f).load();
        assertEquals(2048, c.memoryMb);
        assertTrue(new File(f.getPath() + ".corrupt").exists());
    }

    @Test public void instanceOverridesWorkOnACopy() {
        LauncherConfig base = new LauncherConfig();
        PerfProfile.apply(base, PerfProfile.QUALITY);
        LauncherConfig c = PerfProfile.forInstance(base, PerfProfile.BATTERY, 4);
        assertEquals(72, c.refreshRateHz);
        assertEquals(4, c.renderDistance);
        assertEquals(5, c.simulationDistance);
        assertEquals(PerfProfile.QUALITY, base.perfProfile);
        assertEquals(10, base.renderDistance);
        LauncherConfig same = PerfProfile.forInstance(base, null, null);
        assertEquals(base.renderDistance, same.renderDistance);
        assertEquals(base.refreshRateHz, same.refreshRateHz);
    }
}
