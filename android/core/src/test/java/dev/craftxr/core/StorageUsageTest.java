package dev.craftxr.core;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

public class StorageUsageTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void sizesAndClearsAFolderTree() throws Exception {
        File root = tmp.newFolder("cache");
        File sub = new File(root, "a/b");
        assertTrue(sub.mkdirs());
        Files.write(new File(root, "x.bin").toPath(), new byte[100]);
        Files.write(new File(sub, "y.bin").toPath(), new byte[23]);
        assertEquals(123, StorageUsage.sizeOf(root));
        assertEquals(0, StorageUsage.sizeOf(new File(root, "missing")));

        assertEquals(4, StorageUsage.clearDir(root)); // x.bin, a, a/b, a/b/y.bin
        assertTrue(root.isDirectory());
        assertEquals(0, StorageUsage.sizeOf(root));
    }
}
