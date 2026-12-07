package dev.craftxr.minecraft.launch;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class ToolsModTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final byte[] JAR = "jar v2".getBytes(StandardCharsets.UTF_8);

    private static ToolsMod.Source source() {
        return () -> new ByteArrayInputStream(JAR);
    }

    @Test
    public void installsAndUpdatesFor1211() throws Exception {
        File game = tmp.newFolder("instance");
        File jar = new File(game, "mods/" + ToolsMod.FILE);
        assertTrue(jar.getParentFile().mkdirs());
        Files.write(jar.toPath(), "jar v1".getBytes(StandardCharsets.UTF_8));
        assertTrue(ToolsMod.sync(game, "1.21.1", true, source()));
        assertArrayEquals(JAR, Files.readAllBytes(jar.toPath()));
        assertFalse(new File(game, "mods/" + ToolsMod.FILE + ".tmp").exists());
    }

    @Test
    public void removedFromOtherVersions() throws Exception {
        File game = tmp.newFolder("instance");
        File jar = new File(game, "mods/" + ToolsMod.FILE);
        assertTrue(jar.getParentFile().mkdirs());
        Files.write(jar.toPath(), JAR);
        assertFalse(ToolsMod.sync(game, "1.20.1", true, source()));
        assertFalse(jar.exists());
    }

    @Test
    public void staysOffWhenThePlayerDisabledIt() throws Exception {
        File game = tmp.newFolder("instance");
        File mods = new File(game, "mods");
        assertTrue(mods.mkdirs());
        Files.write(new File(mods, ToolsMod.FILE + ".disabled").toPath(), JAR);
        assertFalse(ToolsMod.sync(game, "1.21.1", true, source()));
        assertFalse(new File(mods, ToolsMod.FILE).exists());
    }

    @Test
    public void removedWhenTurnedOffInTheLauncher() throws Exception {
        File game = tmp.newFolder("instance");
        File jar = new File(game, "mods/" + ToolsMod.FILE);
        assertTrue(jar.getParentFile().mkdirs());
        Files.write(jar.toPath(), JAR);
        assertFalse(ToolsMod.sync(game, "1.21.1", false, source()));
        assertFalse(jar.exists());
        assertTrue(ToolsMod.sync(game, "1.21.1", true, source())); // and back on
        assertTrue(jar.isFile());
    }

    @Test
    public void createsTheModsFolder() throws Exception {
        File game = tmp.newFolder("instance");
        assertTrue(ToolsMod.sync(game, "1.21.1", true, source()));
        assertTrue(new File(game, "mods/" + ToolsMod.FILE).isFile());
    }
}
