package dev.craftxr.minecraft;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Scanner;

public class VersionManifestTest {
    private static String sample() {
        InputStream in = VersionManifestTest.class.getClassLoader().getResourceAsStream("manifest_sample.json");
        assertNotNull(in);
        try (Scanner s = new Scanner(in, StandardCharsets.UTF_8.name()).useDelimiter("\\A")) {
            return s.next();
        }
    }

    @Test public void parsesManifest() {
        VersionManifest m = VersionManifest.parse(sample());
        assertEquals("1.21.4", m.latest.release);
        assertEquals(4, m.versions.size());
        assertEquals(3, m.releases().size());
        assertTrue(m.find("1.21.1").isRelease());
        assertNull(m.find("9.9.9"));
    }

    @Test public void filtersSupportedToThoseMojangLists() {
        List<SupportedVersions.Supported> present = SupportedVersions.presentIn(VersionManifest.parse(sample()));
        // 1.20.4 is absent from the sample manifest, so it must be filtered out.
        assertEquals(3, present.size());
        assertNull(findIn(present, "1.20.4"));
    }

    @Test public void javaRequirement() {
        assertEquals(21, SupportedVersions.requiredJava("1.21.1"));
        assertEquals(21, SupportedVersions.requiredJava("1.20.5"));
        assertEquals(17, SupportedVersions.requiredJava("1.20.4"));
        assertEquals(17, SupportedVersions.requiredJava("1.18"));
        assertEquals(8, SupportedVersions.requiredJava("1.16.5"));
    }

    @Test public void recommendedIsSupported() {
        assertTrue(SupportedVersions.recommended().recommended);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsMalformed() {
        VersionManifest.parse("{\"versions\": 5}");
    }

    private static SupportedVersions.Supported findIn(List<SupportedVersions.Supported> l, String id) {
        for (SupportedVersions.Supported s : l) if (s.id.equals(id)) return s;
        return null;
    }
}
