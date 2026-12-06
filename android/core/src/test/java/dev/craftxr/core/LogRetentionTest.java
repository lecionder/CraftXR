package dev.craftxr.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class LogRetentionTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static File write(File f, long modified) throws Exception {
        Files.write(f.toPath(), "x".getBytes(StandardCharsets.UTF_8));
        assertTrue(f.setLastModified(modified));
        return f;
    }

    @Test
    public void archiveMovesIntoHistoryWithTimestamp() throws Exception {
        File dir = tmp.newFolder("logs");
        File latest = write(new File(dir, "latest.log"), 1_700_000_000_000L);
        File archived = LogRetention.archive(latest, "session");
        assertNotNull(archived);
        assertFalse(latest.exists());
        assertEquals(LogRetention.HISTORY, archived.getParentFile().getName());
        assertTrue(archived.getName().matches("session-\\d{8}-\\d{6}\\.log"));
        // Same timestamp again: gets a suffix instead of overwriting.
        File second = LogRetention.archive(write(new File(dir, "latest.log"), 1_700_000_000_000L), "session");
        assertNotNull(second);
        assertTrue(second.getName().endsWith("-2.log"));
    }

    @Test
    public void pruneDeletesOnlyFilesOlderThanAWeek() throws Exception {
        File dir = tmp.newFolder("history");
        long now = 1_800_000_000_000L;
        File old = write(new File(dir, "session-old.log"), now - LogRetention.MAX_AGE_MS - 60_000);
        File fresh = write(new File(dir, "session-new.log"), now - LogRetention.MAX_AGE_MS + 60_000);
        File other = write(new File(dir, "keep.txt"), now - LogRetention.MAX_AGE_MS * 2);
        assertEquals(1, LogRetention.prune(dir, "session-", LogRetention.MAX_AGE_MS, now));
        assertFalse(old.exists());
        assertTrue(fresh.exists());
        assertTrue(other.exists());
    }

    @Test
    public void fileLogSinkKeepsPreviousSessionsInHistory() throws Exception {
        File dir = tmp.newFolder("logs2");
        FileLogSink first = new FileLogSink(dir);
        first.write(Log.Level.INFO, "t", "first", null);
        first.close();
        FileLogSink second = new FileLogSink(dir);
        second.write(Log.Level.INFO, "t", "second", null);
        second.close();
        File[] history = new File(dir, LogRetention.HISTORY).listFiles();
        assertNotNull(history);
        assertEquals(1, history.length);
        assertTrue(new File(dir, "latest.log").isFile());
    }
}
