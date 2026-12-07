package dev.craftxr.minecraft;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public class WorldBackupsTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final long T0 = 1_765_000_000_000L;

    private static File world(File inst, String name, String content) throws IOException {
        File w = new File(inst, "saves/" + name);
        assertTrue(new File(w, "region").mkdirs() || new File(w, "region").isDirectory());
        Files.write(new File(w, "level.dat").toPath(), content.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(w, "region/r.0.0.mca").toPath(), new byte[]{1, 2, 3});
        Files.write(new File(w, "session.lock").toPath(), new byte[]{9});
        return w;
    }

    @Test
    public void backupHasTheWorldFolderLikeMinecraftsOwn() throws Exception {
        File inst = tmp.newFolder("inst");
        world(inst, "My_World", "v1");
        WorldBackups.Backup b = WorldBackups.create(inst, "My_World", false, T0);
        assertEquals("My_World", b.world);
        assertFalse(b.auto);
        assertTrue(b.file.getName().endsWith("_My_World.zip"));
        try (ZipFile z = new ZipFile(b.file)) {
            assertTrue(z.getEntry("My_World/level.dat") != null);
            assertTrue(z.getEntry("My_World/region/r.0.0.mca") != null);
            assertTrue(z.getEntry("My_World/session.lock") == null);
        }
        List<WorldBackups.Backup> all = WorldBackups.list(inst, "My_World");
        assertEquals(1, all.size());
        assertEquals(T0 / 1000, all.get(0).time / 1000);
    }

    @Test
    public void restorePutsTheOldWorldBackAndKeepsTheCurrentOneAsAutoBackup() throws Exception {
        File inst = tmp.newFolder("inst");
        File w = world(inst, "W", "old");
        WorldBackups.Backup b = WorldBackups.create(inst, "W", false, T0);
        Files.write(new File(w, "level.dat").toPath(), "new".getBytes(StandardCharsets.UTF_8));
        WorldBackups.restore(inst, b, T0 + 60_000);
        assertEquals("old", new String(Files.readAllBytes(new File(w, "level.dat").toPath()), StandardCharsets.UTF_8));
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(new File(w, "region/r.0.0.mca").toPath()));
        List<WorldBackups.Backup> all = WorldBackups.list(inst, "W");
        assertEquals(2, all.size());
        assertTrue(all.get(0).auto); // the "new" state, kept just in case
    }

    @Test
    public void autoBackupOnlyChangedWorldsAndKeepsTheNewestFew() throws Exception {
        File inst = tmp.newFolder("inst");
        File w = world(inst, "A", "1");
        world(inst, "B", "1");
        for (File f : new File[]{w, new File(inst, "saves/B")}) setTimes(f, T0 - 10_000);
        assertEquals(2, WorldBackups.autoBackup(inst, 2, T0).size());
        assertEquals(0, WorldBackups.autoBackup(inst, 2, T0 + 1000).size()); // nothing changed
        for (int k = 1; k <= 3; k++) {
            long t = T0 + k * 60_000L;
            File level = new File(w, "level.dat");
            Files.write(level.toPath(), ("v" + k).getBytes(StandardCharsets.UTF_8));
            assertTrue(level.setLastModified(t - 5_000));
            assertEquals(1, WorldBackups.autoBackup(inst, 2, t).size());
        }
        assertEquals(2, WorldBackups.list(inst, "A").size());
        assertEquals(1, WorldBackups.list(inst, "B").size());
    }

    @Test
    public void manualBackupsAreNeverPruned() throws Exception {
        File inst = tmp.newFolder("inst");
        world(inst, "A", "1");
        WorldBackups.create(inst, "A", false, T0);
        WorldBackups.create(inst, "A", false, T0 + 1000);
        WorldBackups.create(inst, "A", true, T0 + 2000);
        WorldBackups.create(inst, "A", true, T0 + 3000);
        WorldBackups.prune(inst, "A", 1);
        assertEquals(3, WorldBackups.list(inst, "A").size());
    }

    @Test
    public void refusesBackupsThatWriteOutsideTheWorld() throws Exception {
        File inst = tmp.newFolder("inst");
        world(inst, "W", "keep");
        File dir = WorldBackups.dir(inst);
        assertTrue(dir.mkdirs());
        File evil = new File(dir, "2026-01-01_00-00-00_W.zip");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(evil))) {
            z.putNextEntry(new ZipEntry("W/level.dat"));
            z.write(1);
            z.putNextEntry(new ZipEntry("W/../../escape.txt"));
            z.write(1);
        }
        try {
            WorldBackups.restore(inst, WorldBackups.list(inst, "W").get(0), T0);
            fail();
        } catch (IOException expected) {
            // refused
        }
        assertEquals("keep", new String(Files.readAllBytes(new File(inst, "saves/W/level.dat").toPath()), StandardCharsets.UTF_8));
        assertFalse(new File(inst, "escape.txt").exists());
    }

    private static void setTimes(File f, long t) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) setTimes(k, t);
        }
        assertTrue(f.setLastModified(t));
    }
}
