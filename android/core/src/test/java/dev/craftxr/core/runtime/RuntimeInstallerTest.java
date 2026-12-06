package dev.craftxr.core.runtime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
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
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class RuntimeInstallerTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final JavaRuntime RT = new JavaRuntime(21, "jre-21", "https://example.invalid/jre.zip",
            "0123456789abcdef0123456789abcdef01234567", 1, "https://example.invalid/src");

    private void zip(File zip, String... namesAndBodies) throws IOException {
        zip.getParentFile().mkdirs();
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            for (int i = 0; i < namesAndBodies.length; i += 2) {
                out.putNextEntry(new ZipEntry(namesAndBodies[i]));
                if (namesAndBodies[i + 1] != null) out.write(namesAndBodies[i + 1].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
    }

    @Test
    public void installsMarksAndRemovesArchive() throws Exception {
        RuntimeInstaller inst = new RuntimeInstaller(tmp.newFolder("runtimes"));
        assertFalse(inst.isInstalled(RT));
        zip(inst.archive(RT), "bin/", null, "bin/java", "x", "lib/server/libjvm.so", "elf", "lib/modules", "m");
        inst.install(RT);
        assertTrue(inst.isInstalled(RT));
        assertEquals("elf", new String(Files.readAllBytes(new File(inst.dir(RT), "lib/server/libjvm.so").toPath()), StandardCharsets.UTF_8));
        assertFalse(inst.archive(RT).exists());
        assertFalse(new File(inst.dir(RT).getParentFile(), "jre-21.tmp").exists());
    }

    @Test
    public void reinstallReplacesOldFiles() throws Exception {
        RuntimeInstaller inst = new RuntimeInstaller(tmp.newFolder("runtimes"));
        zip(inst.archive(RT), "lib/server/libjvm.so", "a", "lib/stale.so", "s");
        inst.install(RT);
        zip(inst.archive(RT), "lib/server/libjvm.so", "b");
        inst.install(RT);
        assertFalse(new File(inst.dir(RT), "lib/stale.so").exists());
        assertTrue(inst.isInstalled(RT));
    }

    @Test
    public void rejectsPathTraversal() throws Exception {
        File runtimes = tmp.newFolder("runtimes");
        RuntimeInstaller inst = new RuntimeInstaller(runtimes);
        zip(inst.archive(RT), "lib/server/libjvm.so", "a", "../evil.txt", "x");
        try {
            inst.install(RT);
            fail("expected IOException");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Unsafe path"));
        }
        assertFalse(new File(runtimes.getParentFile(), "evil.txt").exists());
        assertFalse(inst.isInstalled(RT));
    }

    @Test
    public void rejectsArchiveWithoutJvm() throws Exception {
        RuntimeInstaller inst = new RuntimeInstaller(tmp.newFolder("runtimes"));
        zip(inst.archive(RT), "bin/java", "x");
        try {
            inst.install(RT);
            fail("expected IOException");
        } catch (IOException expected) {
            assertFalse(inst.isInstalled(RT));
        }
    }

    @Test
    public void changedPinMeansNotInstalled() throws Exception {
        RuntimeInstaller inst = new RuntimeInstaller(tmp.newFolder("runtimes"));
        zip(inst.archive(RT), "lib/server/libjvm.so", "a");
        inst.install(RT);
        JavaRuntime newer = new JavaRuntime(21, "jre-21", RT.url, "ffffffffffffffffffffffffffffffffffffffff", 1, RT.sourceUrl);
        assertFalse(inst.isInstalled(newer));
    }

    @Test
    public void catalogCoversSupportedJavaVersions() {
        assertSame(JavaRuntimes.JRE_21, JavaRuntimes.forRequirement(17));
        assertSame(JavaRuntimes.JRE_21, JavaRuntimes.forRequirement(21));
        assertNull(JavaRuntimes.forRequirement(25));
        assertEquals(40, JavaRuntimes.JRE_21.sha1.length());
    }
}
