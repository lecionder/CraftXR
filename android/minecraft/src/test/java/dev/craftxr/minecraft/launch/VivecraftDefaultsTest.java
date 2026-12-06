package dev.craftxr.minecraft.launch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class VivecraftDefaultsTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void writesVrEnabledOnFirstStart() throws Exception {
        File game = tmp.newFolder("instance");
        assertTrue(VivecraftDefaults.ensure(game));
        String json = new String(Files.readAllBytes(new File(game, VivecraftDefaults.CONFIG).toPath()), StandardCharsets.UTF_8);
        assertTrue(json.contains("\"vrEnabled\": \"true\""));
    }

    @Test
    public void neverOverwritesThePlayersConfig() throws Exception {
        File game = tmp.newFolder("instance");
        File cfg = new File(game, VivecraftDefaults.CONFIG);
        assertTrue(cfg.getParentFile().mkdirs());
        Files.write(cfg.toPath(), "{\"vrEnabled\": \"false\"}".getBytes(StandardCharsets.UTF_8));
        assertFalse(VivecraftDefaults.ensure(game));
        assertEquals("{\"vrEnabled\": \"false\"}", new String(Files.readAllBytes(cfg.toPath()), StandardCharsets.UTF_8));
    }
}
