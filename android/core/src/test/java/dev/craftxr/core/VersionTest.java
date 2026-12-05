package dev.craftxr.core;

import static org.junit.Assert.*;

import org.junit.Test;

public class VersionTest {
    @Test public void ordersNumerically() {
        assertTrue(Version.parse("1.21.10").compareTo(Version.parse("1.21.9")) > 0);
        assertTrue(Version.parse("1.20.6").compareTo(Version.parse("1.21")) < 0);
    }

    @Test public void trailingZerosAreEqual() {
        assertEquals(Version.parse("1.21"), Version.parse("1.21.0"));
        assertEquals(Version.parse("1.21").hashCode(), Version.parse("1.21.0").hashCode());
    }

    @Test public void releaseSortsAfterPreRelease() {
        assertTrue(Version.parse("1.21").compareTo(Version.parse("1.21-rc1")) > 0);
        assertTrue(Version.parse("1.21-pre1").isPreRelease());
    }

    @Test public void snapshotsAreRejectedGracefully() {
        assertNull(Version.tryParse("24w14a"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void parseThrowsOnGarbage() {
        Version.parse("abc");
    }
}
