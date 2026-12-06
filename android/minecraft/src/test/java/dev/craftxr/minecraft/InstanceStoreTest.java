package dev.craftxr.minecraft;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

public class InstanceStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private InstanceStore store() {
        return new InstanceStore(new File(tmp.getRoot(), "config/instances.json"), new File(tmp.getRoot(), "instances"));
    }

    @Test public void createPersistsAndReloads() throws Exception {
        InstanceStore s = store();
        Instance a = s.create("  Survival   World ", "1.21.1", null);
        assertEquals("Survival World", a.name);
        assertTrue(s.dirOf(a).isDirectory());
        s.setMemoryOverride(a.id, 3072);

        InstanceStore reloaded = store();
        assertEquals(1, reloaded.list().size());
        Instance b = reloaded.get(a.id);
        assertEquals("1.21.1", b.minecraftVersion);
        assertEquals(3072, b.effectiveMemoryMb(2048));
    }

    @Test public void rejectsDuplicateEmptyLongAndUnsupported() throws Exception {
        InstanceStore s = store();
        s.create("Main", "1.21.1", null);
        assertThrows(() -> s.create("main", "1.21.1", null));
        assertThrows(() -> s.create("   ", "1.21.1", null));
        assertThrows(() -> s.create("x".repeat(InstanceStore.MAX_NAME + 1), "1.21.1", null));
        assertThrows(() -> s.create("Other", "1.8.9", null));
    }

    @Test public void renameAllowsSameNameDifferentCaseForSelf() throws Exception {
        InstanceStore s = store();
        Instance a = s.create("Main", "1.21.1", null);
        Instance b = s.create("Second", "1.20.1", null);
        s.rename(a.id, "MAIN");
        assertEquals("MAIN", store().get(a.id).name);
        assertThrows(() -> s.rename(b.id, "main"));
    }

    @Test public void deleteRemovesFiles() throws Exception {
        InstanceStore s = store();
        Instance a = s.create("Main", "1.21.1", null);
        File save = new File(s.dirOf(a), "saves/world/level.dat");
        assertTrue(save.getParentFile().mkdirs());
        Files.write(save.toPath(), new byte[]{1, 2, 3});
        s.delete(a.id);
        assertFalse(s.dirOf(a).exists());
        assertTrue(store().list().isEmpty());
    }

    @Test public void ensureDefaultCreatesRecommendedOnce() throws Exception {
        InstanceStore s = store();
        Instance d = s.ensureDefault();
        assertEquals(SupportedVersions.recommended().id, d.minecraftVersion);
        assertEquals(d.id, s.ensureDefault().id);
        assertEquals(1, s.list().size());
    }

    @Test public void corruptIndexStartsEmpty() throws Exception {
        File idx = new File(tmp.getRoot(), "config/instances.json");
        assertTrue(idx.getParentFile().mkdirs());
        Files.write(idx.toPath(), "[{oops".getBytes());
        assertTrue(store().list().isEmpty());
        assertTrue(new File(idx.getPath() + ".corrupt").exists());
    }

    private interface Body { void run() throws Exception; }

    private static void assertThrows(Body b) {
        try {
            b.run();
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // ok
        } catch (Exception e) {
            fail("wrong exception " + e);
        }
    }

    @Test public void performanceOverridePersistsAndIsValidated() throws Exception {
        InstanceStore s = store();
        Instance a = s.create("Perf", "1.21.1", null);
        s.setPerformanceOverride(a.id, "battery", 4);
        Instance b = store().get(a.id);
        assertEquals("battery", b.perfProfileOverride);
        assertEquals(Integer.valueOf(4), b.renderDistanceOverride);
        assertThrows(() -> s.setPerformanceOverride(a.id, "turbo", null));
        assertThrows(() -> s.setPerformanceOverride(a.id, null, 40));
        s.setPerformanceOverride(a.id, null, null);
        assertNull(store().get(a.id).perfProfileOverride);
    }
}
