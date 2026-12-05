package dev.craftxr.core;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class CrashReporterTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void writesReportAndFindsLatest() throws Exception {
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        try {
            File dir = new File(tmp.getRoot(), "crashes");
            CrashReporter r = CrashReporter.install(dir, "dev.craftxr:game", "0.1.0");
            File f = r.write(Thread.currentThread(), new IllegalStateException("boom"));
            String body = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            assertTrue(body.contains("boom"));
            assertTrue(f.getName().endsWith("dev.craftxr_game.txt"));
            assertEquals(f, CrashReporter.latestSince(dir, 0));
            assertNull(CrashReporter.latestSince(dir, f.lastModified()));
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before);
        }
    }

    @Test public void launchContractRoundTrips() {
        LaunchContract.Request r = new LaunchContract.Request();
        r.minecraftVersion = "1.21.1";
        r.memoryMb = 2048;
        LaunchContract.Request back = LaunchContract.decode(LaunchContract.encode(r));
        assertEquals("1.21.1", back.minecraftVersion);
        assertEquals(2048, back.memoryMb);
    }

    @Test(expected = IllegalArgumentException.class)
    public void launchContractRejectsMissing() {
        LaunchContract.decode("{}");
    }
}
