package dev.craftxr.minecraft.content;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class ModCheckTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static byte[] jar(String json, String nestedName, byte[] nested) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bytes)) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(json.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            if (nested != null) {
                z.putNextEntry(new ZipEntry(nestedName));
                z.write(nested);
                z.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private void write(File dir, String name, byte[] data) throws IOException {
        try (FileOutputStream out = new FileOutputStream(new File(dir, name))) {
            out.write(data);
        }
    }

    @Test
    public void versionRanges() {
        assertTrue(ModCheck.matches("0.5.3+mc1.21", ">=0.5"));
        assertFalse(ModCheck.matches("0.4.9", ">=0.5"));
        assertTrue(ModCheck.matches("1.21.1", "1.21.x"));
        assertFalse(ModCheck.matches("1.20.4", "~1.21"));
        assertTrue(ModCheck.matches("1.21.4", ">=1.21 <1.22"));
        assertTrue(ModCheck.matches("2.3.0", "^2.1"));
        assertFalse(ModCheck.matches("3.0.0", "^2.1"));
        assertNull(ModCheck.matches("1.21.1", "beta"));
        assertTrue(ModCheck.matches("whatever", "*"));
    }

    @Test
    public void findsMissingDuplicateBreaksAndNested() throws IOException {
        File mods = tmp.newFolder("mods");
        byte[] module = jar("{\"id\":\"fabric-api-base\",\"version\":\"0.4.1\"}", null, null);
        write(mods, "fabric-api.jar", jar("{\"id\":\"fabric-api\",\"version\":\"0.100.0\",\"jars\":[{\"file\":\"META-INF/jars/base.jar\"}]}",
                "META-INF/jars/base.jar", module));
        write(mods, "a.jar", jar("{\"id\":\"alpha\",\"name\":\"Alpha\",\"version\":\"1.0\",\"depends\":{\"fabric-api-base\":\"*\",\"cloth-config\":\">=11\",\"minecraft\":\"~1.20\"}}", null, null));
        write(mods, "b1.jar", jar("{\"id\":\"beta\",\"version\":\"1.0\",\"breaks\":{\"alpha\":\"<2\"}}", null, null));
        write(mods, "b2.jar", jar("{\"id\":\"beta\",\"version\":\"1.1\"}", null, null));
        write(mods, "off.jar.disabled", jar("{\"id\":\"cloth-config\",\"version\":\"15\"}", null, null));

        List<ModCheck.Mod> scanned = ModCheck.scan(mods);
        assertEquals(5, scanned.size()); // a, b1, b2, fabric-api + nested base

        List<ModCheck.Problem> p = ModCheck.check(scanned, "1.21.1");
        int dup = 0, missing = 0, breaks = 0;
        for (ModCheck.Problem x : p) {
            if (x.kind == ModCheck.Kind.DUPLICATE) dup++;
            if (x.kind == ModCheck.Kind.MISSING) missing++;
            if (x.kind == ModCheck.Kind.BREAKS) breaks++;
        }
        assertEquals(p.toString(), 1, dup);
        assertEquals(p.toString(), 2, missing); // cloth-config (disabled file) + wrong Minecraft
        assertEquals(p.toString(), 1, breaks);
        assertEquals("cloth-config", ModCheck.modrinthSlug("cloth_config"));
        assertEquals("fabric-api", ModCheck.modrinthSlug("fabric-api-base"));
    }
}
