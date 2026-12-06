package dev.craftxr.minecraft.launch;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class CrashAdvisorTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void recognisesFabricResolutionErrors() {
        String log = "net.fabricmc.loader.impl.FormattedException: Mod resolution encountered an incompatible mod set!\n"
                + "A potential solution has been determined:\n"
                + "\t - Mod 'Cool Mod' (coolmod) 1.2.0 requires any version of fabric-api, which is missing!\n"
                + "\t - Mod 'Other' (other) 2.0 is incompatible with any version of mod 'Sodium' (sodium), but a matching version is present!\n";
        List<CrashAdvisor.Advice> a = CrashAdvisor.analyze(log, 1);
        assertEquals(2, a.size());
        assertEquals(CrashAdvisor.Kind.MISSING_DEPENDENCY, a.get(0).kind);
        assertEquals("coolmod", a.get(0).modId);
        assertEquals("fabric-api", a.get(0).other);
        assertEquals(CrashAdvisor.Kind.INCOMPATIBLE_MOD, a.get(1).kind);
        assertEquals("other", a.get(1).modId);
        assertEquals("sodium", a.get(1).other);
    }

    @Test public void recognisesMixinMemoryAndOtherCauses() {
        String log = "org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error"
                + " was encountered\nCaused by: Mixin [shinyhud.mixins.json:HudMixin from mod shinyhud] failed injection check\n"
                + "java.lang.OutOfMemoryError: Java heap space\nNo space left on device\njava.util.zip.ZipException: invalid\n";
        List<CrashAdvisor.Advice> a = CrashAdvisor.analyze(log, 1);
        assertEquals(CrashAdvisor.Kind.MIXIN_FAILURE, a.get(0).kind);
        assertEquals("shinyhud", a.get(0).modId);
        assertTrue(has(a, CrashAdvisor.Kind.OUT_OF_MEMORY));
        assertTrue(has(a, CrashAdvisor.Kind.DISK_FULL));
        assertTrue(has(a, CrashAdvisor.Kind.CORRUPT_FILE));
        assertTrue(has(CrashAdvisor.analyze("", 137), CrashAdvisor.Kind.KILLED));
        assertTrue(CrashAdvisor.analyze("all fine", 1).isEmpty());
    }

    @Test public void neverOffersToDisableVivecraft() {
        String log = "Mixin [vivecraft.mixins.json:X from mod vivecraft] failed injection check\n";
        assertTrue(CrashAdvisor.analyze(log, 1).isEmpty());
    }

    @Test public void mapsModIdsToJarsAndDisablesReversibly() throws Exception {
        File mods = tmp.newFolder("mods");
        File jar = new File(mods, "cool-1.2.jar");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(jar))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write("{\"id\":\"coolmod\",\"name\":\"Cool Mod\"}".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        Map<String, File> files = CrashAdvisor.modFiles(mods);
        assertEquals(jar, files.get("coolmod"));
        File off = CrashAdvisor.disable(jar);
        assertTrue(off.getName().endsWith(".jar.disabled"));
        assertFalse(jar.exists());
        assertTrue(CrashAdvisor.modFiles(mods).isEmpty());
    }

    private static boolean has(List<CrashAdvisor.Advice> a, CrashAdvisor.Kind k) {
        for (CrashAdvisor.Advice x : a) if (x.kind == k) return true;
        return false;
    }
}
