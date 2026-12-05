package dev.craftxr.core.download;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class DownloadManagerTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private TinyHttpServer server;
    private String base;
    private final byte[] payload = new byte[300_000];
    private String payloadSha1;
    private final AtomicInteger flakyHits = new AtomicInteger();
    private final List<String> rangeHeaders = Collections.synchronizedList(new ArrayList<>());
    private DownloadManager dm;

    @Before public void setUp() throws Exception {
        new Random(42).nextBytes(payload);
        payloadSha1 = sha1(payload);
        server = new TinyHttpServer();
        server.route("/file", (req, res) -> serveRange(req, res, payload));
        server.route("/flaky", (req, res) -> {
            if (flakyHits.incrementAndGet() <= 2) { res.status(503, 0); return; }
            serveRange(req, res, payload);
        });
        server.route("/missing", (req, res) -> res.status(404, 0));
        server.route("/slow", (req, res) -> {
            res.status(200, payload.length);
            OutputStream o = res.body();
            for (int i = 0; i < payload.length; i += 1000) {
                o.write(payload, i, Math.min(1000, payload.length - i));
                o.flush();
                try { Thread.sleep(20); } catch (InterruptedException e) { return; }
            }
        });
        base = server.base();
        dm = new DownloadManager(3, "test", 3, 10);
    }

    @After public void tearDown() throws IOException {
        dm.shutdown();
        server.close();
    }

    private void serveRange(TinyHttpServer.Request req, TinyHttpServer.Response res, byte[] data) throws IOException {
        String range = req.header("Range");
        rangeHeaders.add(String.valueOf(range));
        int start = 0;
        if (range != null && range.startsWith("bytes=")) {
            start = Integer.parseInt(range.substring(6, range.indexOf('-')));
            if (start >= data.length) { res.status(416, 0); return; }
            res.status(206, data.length - start, "Content-Range: bytes " + start + "-" + (data.length - 1) + "/" + data.length);
        } else {
            res.status(200, data.length);
        }
        res.body().write(data, start, data.length - start);
    }

    private DownloadBatch.Snapshot runToEnd(DownloadBatch[] holder, List<DownloadTask> tasks) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<DownloadBatch.Snapshot> result = new AtomicReference<>();
        holder[0] = dm.start("t", tasks, listener(done, result));
        assertTrue("batch timed out", done.await(20, TimeUnit.SECONDS));
        return result.get();
    }

    private static DownloadManager.Listener listener(CountDownLatch done, AtomicReference<DownloadBatch.Snapshot> out) {
        return new DownloadManager.Listener() {
            @Override public void onProgress(DownloadBatch b, DownloadBatch.Snapshot s) {}
            @Override public void onFinished(DownloadBatch b, DownloadBatch.Snapshot s) { out.set(s); done.countDown(); }
        };
    }

    @Test public void downloadsAndVerifies() throws Exception {
        File dest = new File(tmp.getRoot(), "a/b/file.bin");
        DownloadTask t = new DownloadTask(base + "/file", dest, payloadSha1, payload.length, "file");
        DownloadBatch.Snapshot s = runToEnd(new DownloadBatch[1], Collections.singletonList(t));
        assertEquals(DownloadBatch.State.DONE, s.state);
        assertEquals(DownloadTask.State.DONE, t.state());
        assertArrayEquals(payload, Files.readAllBytes(dest.toPath()));
        assertFalse(new File(dest.getPath() + ".part").exists());
        assertEquals(1f, s.fraction(), 0.0001f);
    }

    @Test public void skipsExistingValidFile() throws Exception {
        File dest = tmp.newFile("have.bin");
        Files.write(dest.toPath(), payload);
        DownloadTask t = new DownloadTask(base + "/missing", dest, payloadSha1, -1, "have");
        DownloadBatch.Snapshot s = runToEnd(new DownloadBatch[1], Collections.singletonList(t));
        assertEquals(DownloadBatch.State.DONE, s.state);
        assertEquals(DownloadTask.State.SKIPPED, t.state());
    }

    @Test public void resumesFromPartFile() throws Exception {
        File dest = new File(tmp.getRoot(), "resume.bin");
        Files.write(new File(dest.getPath() + ".part").toPath(), Arrays.copyOf(payload, 100_000));
        DownloadTask t = new DownloadTask(base + "/file", dest, payloadSha1, payload.length, "resume");
        runToEnd(new DownloadBatch[1], Collections.singletonList(t));
        assertEquals(DownloadTask.State.DONE, t.state());
        assertTrue(rangeHeaders.contains("bytes=100000-"));
        assertArrayEquals(payload, Files.readAllBytes(dest.toPath()));
    }

    @Test public void retriesTransientServerErrors() throws Exception {
        File dest = new File(tmp.getRoot(), "flaky.bin");
        DownloadTask t = new DownloadTask(base + "/flaky", dest, payloadSha1, -1, "flaky");
        runToEnd(new DownloadBatch[1], Collections.singletonList(t));
        assertEquals(DownloadTask.State.DONE, t.state());
        assertEquals(3, t.attempts());
    }

    @Test public void notFoundFailsWithoutRetry() throws Exception {
        DownloadTask t = new DownloadTask(base + "/missing", new File(tmp.getRoot(), "m.bin"), null, -1, "m");
        DownloadBatch.Snapshot s = runToEnd(new DownloadBatch[1], Collections.singletonList(t));
        assertEquals(DownloadBatch.State.FAILED, s.state);
        assertEquals(1, t.attempts());
        DownloadException e = (DownloadException) t.error();
        assertEquals(DownloadException.Kind.HTTP, e.kind);
        assertEquals(404, e.httpCode);
    }

    @Test public void checksumMismatchFailsAfterRetriesAndLeavesNoFile() throws Exception {
        File dest = new File(tmp.getRoot(), "bad.bin");
        DownloadTask t = new DownloadTask(base + "/file", dest, "0000000000000000000000000000000000000000", -1, "bad");
        DownloadBatch.Snapshot s = runToEnd(new DownloadBatch[1], Collections.singletonList(t));
        assertEquals(DownloadBatch.State.FAILED, s.state);
        assertEquals(3, t.attempts());
        assertEquals(DownloadException.Kind.CHECKSUM, ((DownloadException) t.error()).kind);
        assertFalse(dest.exists());
        assertFalse(new File(dest.getPath() + ".part").exists());
    }

    @Test public void cancelStopsAndKeepsPartThenRetryResumes() throws Exception {
        File dest = new File(tmp.getRoot(), "slow.bin");
        DownloadTask t = new DownloadTask(base + "/slow", dest, payloadSha1, payload.length, "slow");
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<DownloadBatch.Snapshot> out = new AtomicReference<>();
        DownloadBatch b = dm.start("slow", Collections.singletonList(t), listener(done, out));
        long deadline = System.currentTimeMillis() + 5000;
        while (t.bytesDone() < 20_000 && System.currentTimeMillis() < deadline) Thread.sleep(10);
        dm.cancel(b);
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(DownloadBatch.State.CANCELLED, out.get().state);
        assertEquals(DownloadTask.State.CANCELLED, t.state());
        assertTrue(new File(dest.getPath() + ".part").length() > 0);
        assertFalse(dest.exists());

        // Retry against the range-capable endpoint by building a new task with the same dest.
        DownloadTask resumed = new DownloadTask(base + "/file", dest, payloadSha1, payload.length, "resume");
        runToEnd(new DownloadBatch[1], Collections.singletonList(resumed));
        assertEquals(DownloadTask.State.DONE, resumed.state());
        assertArrayEquals(payload, Files.readAllBytes(dest.toPath()));
    }

    @Test public void retryRequeuesFailedTasks() throws Exception {
        DownloadTask ok = new DownloadTask(base + "/file", new File(tmp.getRoot(), "ok.bin"), payloadSha1, -1, "ok");
        DownloadTask bad = new DownloadTask(base + "/missing", new File(tmp.getRoot(), "no.bin"), null, -1, "no");
        DownloadBatch[] h = new DownloadBatch[1];
        DownloadBatch.Snapshot s = runToEnd(h, Arrays.asList(ok, bad));
        assertEquals(1, s.filesDone);
        assertEquals(1, s.filesFailed);

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<DownloadBatch.Snapshot> out = new AtomicReference<>();
        dm.retry(h[0], listener(done, out));
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals(DownloadTask.State.DONE, ok.state()); // untouched
        assertEquals(DownloadTask.State.FAILED, bad.state());
        assertEquals(1, bad.attempts()); // reset, then one non-transient attempt
    }

    @Test public void refusesBatchLargerThanFreeSpace() {
        File dest = new File(tmp.getRoot(), "huge.bin");
        DownloadTask t = new DownloadTask(base + "/file", dest, null, Long.MAX_VALUE / 4, "huge");
        try {
            dm.start("huge", Collections.singletonList(t), listener(new CountDownLatch(1), new AtomicReference<>()));
            fail("expected storage error");
        } catch (DownloadException e) {
            assertEquals(DownloadException.Kind.STORAGE, e.kind);
        }
    }

    private static String sha1(byte[] b) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (byte x : MessageDigest.getInstance("SHA-1").digest(b)) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
