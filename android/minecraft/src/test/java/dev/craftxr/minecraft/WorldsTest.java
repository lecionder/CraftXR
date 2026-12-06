package dev.craftxr.minecraft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

public class WorldsTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static void world(File inst, String name, long modified, boolean icon) throws Exception {
        File d = new File(inst, "saves/" + name);
        assertTrue(d.mkdirs());
        File level = new File(d, "level.dat");
        Files.write(level.toPath(), new byte[]{1});
        assertTrue(level.setLastModified(modified));
        if (icon) Files.write(new File(d, "icon.png").toPath(), new byte[]{1});
    }

    @Test
    public void listsWorldsNewestFirstAndSkipsFoldersWithoutLevelDat() throws Exception {
        File inst = tmp.newFolder("inst");
        world(inst, "Old", 1_000_000_000_000L, false);
        world(inst, "New", 1_700_000_000_000L, true);
        assertTrue(new File(inst, "saves/junk").mkdirs());
        List<Worlds.World> w = Worlds.list(inst);
        assertEquals(2, w.size());
        assertEquals("New", w.get(0).folder);
        assertNotNull(w.get(0).icon);
        assertNull(w.get(1).icon);
        assertTrue(Worlds.list(tmp.newFolder("empty")).isEmpty());
    }

    @Test
    public void agoIsShortAndHuman() {
        long now = 10_000_000_000L;
        assertEquals("just now", Worlds.ago(now - 5_000, now));
        assertEquals("5 min ago", Worlds.ago(now - 5 * 60_000, now));
        assertEquals("3 h ago", Worlds.ago(now - 3 * 3_600_000L, now));
        assertEquals("yesterday", Worlds.ago(now - 30 * 3_600_000L, now));
        assertEquals("4 days ago", Worlds.ago(now - 4 * 86_400_000L, now));
    }
}
