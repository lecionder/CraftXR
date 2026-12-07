package dev.craftxr.minecraft.content;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;

public class InstanceArchiveTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static void write(File f, String text) throws IOException {
        //noinspection ResultOfMethodCallIgnored
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private File sampleInstance() throws IOException {
        File dir = tmp.newFolder("inst");
        write(new File(dir, "mods/hosted.jar"), "hosted");
        write(new File(dir, "mods/local.jar"), "local");
        write(new File(dir, "mods/craftxr-tools.jar"), "tools");
        write(new File(dir, "mods/old.jar.disabled"), "off");
        write(new File(dir, "config/sodium.json"), "{}");
        write(new File(dir, "options.txt"), "fov:0.5");
        write(new File(dir, "saves/World/level.dat"), "lvl");
        write(new File(dir, "logs/latest.log"), "log");
        write(new File(dir, ".craftxr-install.json"), "{}");
        write(new File(dir, "backups/a.zip"), "zip");
        return dir;
    }

    @Test
    public void mrpackListsHostedFilesAndCopiesTheRest() throws IOException {
        File dir = sampleInstance();
        String sha = InstanceArchive.hash(new File(dir, "mods/hosted.jar"), "SHA-1");
        File out = tmp.newFile("x.mrpack");
        InstanceArchive.Stats st = InstanceArchive.writeMrpack(dir, "My pack", "1.21.1", "0.16.9",
                Collections.singleton("craftxr-tools.jar"), sha1s -> {
                    Map<String, ModrinthContent.HostedFile> m = new HashMap<>();
                    ModrinthContent.HostedFile h = new ModrinthContent.HostedFile();
                    h.url = "https://cdn.modrinth.com/data/AAAA/versions/BBBB/hosted.jar";
                    h.sha1 = sha;
                    h.sha512 = "abc";
                    h.size = 6;
                    m.put(sha, h);
                    return m;
                }, out);
        assertEquals(1, st.downloads);
        try (ZipFile z = new ZipFile(out)) {
            assertNotNull(z.getEntry("modrinth.index.json"));
            assertNotNull(z.getEntry("overrides/mods/local.jar"));
            assertNotNull(z.getEntry("overrides/config/sodium.json"));
            assertNotNull(z.getEntry("overrides/options.txt"));
            assertNull(z.getEntry("overrides/mods/hosted.jar"));
            assertNull(z.getEntry("overrides/mods/craftxr-tools.jar"));
            assertNull(z.getEntry("overrides/mods/old.jar.disabled"));
            assertNull(z.getEntry("overrides/saves/World/level.dat"));
        }
        // CraftXR reads its own export back.
        Modpacks.Pack pack = Modpacks.read(out);
        assertEquals("fabric", pack.loader);
        assertEquals("1.21.1", pack.minecraftVersion);
        assertEquals(1, pack.files.size());
    }

    @Test
    public void backupRoundTripsWithOrWithoutWorlds() throws IOException {
        File dir = sampleInstance();
        InstanceArchive.Info info = new InstanceArchive.Info();
        info.name = "Survival";
        info.minecraftVersion = "1.21.1";
        info.worlds = false;
        File noWorlds = tmp.newFile("a.zip");
        InstanceArchive.writeZip(dir, info, Collections.singleton("craftxr-tools.jar"), noWorlds);
        info.worlds = true;
        File withWorlds = tmp.newFile("b.zip");
        InstanceArchive.writeZip(dir, info, Collections.singleton("craftxr-tools.jar"), withWorlds);

        assertEquals("Survival", InstanceArchive.readInfo(withWorlds).name);
        assertNull(InstanceArchive.readInfo(tmp.newFile("empty.txt")));

        File target = tmp.newFolder("imported");
        InstanceArchive.extractZip(withWorlds, target);
        assertTrue(new File(target, "saves/World/level.dat").isFile());
        assertTrue(new File(target, "mods/local.jar").isFile());
        assertTrue(new File(target, "mods/old.jar.disabled").isFile());
        assertFalse(new File(target, "mods/craftxr-tools.jar").exists());
        assertFalse(new File(target, "logs").exists());
        assertFalse(new File(target, "backups").exists());
        assertFalse(new File(target, ".craftxr-install.json").exists());
        assertEquals("fov:0.5", new String(Files.readAllBytes(new File(target, "options.txt").toPath()), StandardCharsets.UTF_8));

        File target2 = tmp.newFolder("imported2");
        InstanceArchive.extractZip(noWorlds, target2);
        assertFalse(new File(target2, "saves").exists());
    }
}
