package dev.craftxr.core.download;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import dev.craftxr.core.Log;

/**
 * Parallel HTTP downloader for game files.
 * <ul>
 *   <li>Resume: data goes to {@code dest.part}; a later attempt sends {@code Range} and appends on 206.</li>
 *   <li>Verification: SHA-1 (and size when known) before the atomic rename to {@code dest}.</li>
 *   <li>Skip: an existing {@code dest} with a matching hash is not fetched again.</li>
 *   <li>Retry: transient failures (network, 5xx/408/429, checksum) retry with backoff.</li>
 *   <li>Cancel: stops promptly by disconnecting active connections; {@code .part} files are kept.</li>
 *   <li>Storage: refuses to start when the destination volume cannot hold the batch.</li>
 * </ul>
 * Pure Java; callbacks arrive on background threads.
 */
public final class DownloadManager {
    private static final String TAG = "Downloads";
    private static final long STORAGE_MARGIN = 64L * 1024 * 1024;

    public interface Listener {
        void onProgress(DownloadBatch batch, DownloadBatch.Snapshot snapshot);
        void onFinished(DownloadBatch batch, DownloadBatch.Snapshot snapshot);
    }

    private final ExecutorService workers;
    private final ScheduledExecutorService ticker;
    private final int maxAttempts;
    private final long backoffBaseMs;
    private final String userAgent;

    public DownloadManager(int parallelism, String userAgent) {
        this(parallelism, userAgent, 3, 500);
    }

    DownloadManager(int parallelism, String userAgent, int maxAttempts, long backoffBaseMs) {
        AtomicInteger n = new AtomicInteger();
        this.workers = Executors.newFixedThreadPool(parallelism, r -> {
            Thread t = new Thread(r, "craftxr-dl-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        this.ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "craftxr-dl-progress");
            t.setDaemon(true);
            return t;
        });
        this.maxAttempts = maxAttempts;
        this.backoffBaseMs = backoffBaseMs;
        this.userAgent = userAgent;
    }

    /** @throws DownloadException (STORAGE) if the target volume is too small for the batch. */
    public DownloadBatch start(String name, List<DownloadTask> tasks, Listener listener) throws DownloadException {
        DownloadBatch batch = new DownloadBatch(name, tasks);
        checkStorage(tasks);
        run(batch, listener);
        return batch;
    }

    /** Re-queues failed and cancelled tasks of a finished batch. */
    public void retry(DownloadBatch batch, Listener listener) throws DownloadException {
        batch.cancelled.set(false);
        for (DownloadTask t : batch.tasks()) {
            if (t.state == DownloadTask.State.FAILED || t.state == DownloadTask.State.CANCELLED) t.resetForRetry();
        }
        checkStorage(batch.tasks());
        run(batch, listener);
    }

    public void cancel(DownloadBatch batch) {
        if (!batch.cancelled.compareAndSet(false, true)) return;
        Log.i(TAG, "Cancelling batch " + batch.name);
        for (DownloadTask t : batch.tasks()) {
            HttpURLConnection c = t.activeConnection;
            if (c != null) c.disconnect();
            if (t.state == DownloadTask.State.QUEUED) t.state = DownloadTask.State.CANCELLED;
        }
    }

    public void shutdown() {
        workers.shutdownNow();
        ticker.shutdownNow();
    }

    private void run(DownloadBatch batch, Listener listener) {
        List<DownloadTask> tasks = batch.tasks();
        AtomicInteger remaining = new AtomicInteger(0);
        for (DownloadTask t : tasks) if (!t.isFinished()) remaining.incrementAndGet();
        if (remaining.get() == 0) {
            listener.onFinished(batch, batch.snapshot());
            return;
        }
        ScheduledFuture<?> tick = ticker.scheduleAtFixedRate(
                () -> listener.onProgress(batch, batch.snapshot()), 0, 200, TimeUnit.MILLISECONDS);
        for (DownloadTask t : tasks) {
            if (t.isFinished()) continue;
            workers.execute(() -> {
                try {
                    runTask(batch, t);
                } catch (Throwable e) {
                    t.error = e;
                    t.state = DownloadTask.State.FAILED;
                    Log.e(TAG, "Unexpected failure for " + t.label, e);
                }
                if (remaining.decrementAndGet() == 0) {
                    tick.cancel(false);
                    DownloadBatch.Snapshot s = batch.snapshot();
                    Log.i(TAG, "Batch " + batch.name + " finished: " + s.state + " (" + s.filesDone + "/" + s.filesTotal + ")");
                    listener.onFinished(batch, s);
                }
            });
        }
    }

    private void checkStorage(List<DownloadTask> tasks) throws DownloadException {
        long needed = 0;
        File probe = null;
        for (DownloadTask t : tasks) {
            if (t.isFinished()) continue;
            if (t.expectedSize > 0) needed += t.expectedSize;
            if (probe == null) probe = t.dest;
        }
        if (probe == null || needed == 0) return;
        File dir = probe.getParentFile();
        while (dir != null && !dir.exists()) dir = dir.getParentFile();
        if (dir == null) return;
        long free = dir.getUsableSpace();
        if (free > 0 && free < needed + STORAGE_MARGIN) {
            throw new DownloadException(DownloadException.Kind.STORAGE,
                    "Needs " + (needed / (1024 * 1024)) + " MB, only " + (free / (1024 * 1024)) + " MB free");
        }
    }

    private void runTask(DownloadBatch batch, DownloadTask t) throws IOException {
        if (batch.isCancelled()) {
            t.state = DownloadTask.State.CANCELLED;
            return;
        }
        if (alreadyValid(t)) {
            t.state = DownloadTask.State.SKIPPED;
            t.bytesDone = t.dest.length();
            t.totalBytes = t.dest.length();
            return;
        }
        File parent = t.dest.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new DownloadException(DownloadException.Kind.STORAGE, "Cannot create " + parent);
        }
        File part = new File(t.dest.getPath() + ".part");
        DownloadException last = null;
        while (t.attempts < maxAttempts) {
            t.attempts++;
            if (batch.isCancelled()) {
                t.state = DownloadTask.State.CANCELLED;
                return;
            }
            try {
                t.state = DownloadTask.State.RUNNING;
                transfer(batch, t, part);
                if (batch.isCancelled()) {
                    t.state = DownloadTask.State.CANCELLED;
                    return;
                }
                t.state = DownloadTask.State.VERIFYING;
                verify(t, part);
                if (t.dest.exists() && !t.dest.delete()) throw new IOException("Cannot replace " + t.dest);
                if (!part.renameTo(t.dest)) throw new IOException("Cannot move " + part + " to " + t.dest);
                t.state = DownloadTask.State.DONE;
                return;
            } catch (IOException e) {
                if (batch.isCancelled()) {
                    t.state = DownloadTask.State.CANCELLED;
                    return;
                }
                last = classify(e);
                Log.w(TAG, t.label + " attempt " + t.attempts + " failed: " + last.getMessage());
                if (last.kind == DownloadException.Kind.CHECKSUM) {
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                }
                if (!last.isTransient()) break;
                if (t.attempts < maxAttempts && !sleep(batch, backoffBaseMs << (t.attempts - 1))) {
                    t.state = DownloadTask.State.CANCELLED;
                    return;
                }
            } finally {
                t.activeConnection = null;
            }
        }
        t.error = last;
        t.state = DownloadTask.State.FAILED;
    }

    private void transfer(DownloadBatch batch, DownloadTask t, File part) throws IOException {
        long have = part.isFile() ? part.length() : 0;
        if (t.expectedSize > 0 && have > t.expectedSize) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            have = 0;
        }
        HttpURLConnection c = (HttpURLConnection) new URL(t.url).openConnection();
        t.activeConnection = c;
        c.setConnectTimeout(15_000);
        c.setReadTimeout(30_000);
        c.setRequestProperty("User-Agent", userAgent);
        if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
        int code = c.getResponseCode();
        boolean append;
        if (code == 206 && have > 0) {
            append = true;
        } else if (code == 200) {
            append = false;
            have = 0;
        } else if (code == 416 && have > 0) {
            // Our .part is already complete (or invalid): verify will decide.
            c.disconnect();
            t.bytesDone = have;
            t.totalBytes = Math.max(have, t.expectedSize);
            return;
        } else {
            c.disconnect();
            throw new DownloadException(DownloadException.Kind.HTTP, "HTTP " + code + " for " + t.label, code, null);
        }
        long len = c.getContentLengthLong();
        t.totalBytes = len >= 0 ? have + len : Math.max(t.expectedSize, 0);
        t.bytesDone = have;
        byte[] buf = new byte[32 * 1024];
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part, append)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                if (batch.isCancelled()) return;
                out.write(buf, 0, n);
                t.bytesDone += n;
            }
        } finally {
            c.disconnect();
        }
    }

    private void verify(DownloadTask t, File part) throws IOException {
        if (t.expectedSize > 0 && part.length() != t.expectedSize) {
            throw new DownloadException(DownloadException.Kind.CHECKSUM,
                    t.label + ": size " + part.length() + " != expected " + t.expectedSize);
        }
        if (t.sha1 != null) {
            String actual = Hashing.sha1(part);
            if (!actual.equals(t.sha1)) {
                throw new DownloadException(DownloadException.Kind.CHECKSUM, t.label + ": SHA-1 mismatch");
            }
        }
    }

    private static boolean alreadyValid(DownloadTask t) throws IOException {
        if (!t.dest.isFile()) return false;
        if (t.sha1 != null) return Hashing.sha1(t.dest).equals(t.sha1);
        return t.expectedSize > 0 && t.dest.length() == t.expectedSize;
    }

    static DownloadException classify(IOException e) {
        if (e instanceof DownloadException) return (DownloadException) e;
        String msg = String.valueOf(e.getMessage());
        if (msg.contains("ENOSPC") || msg.contains("No space left")) {
            return new DownloadException(DownloadException.Kind.STORAGE, "Storage full", 0, e);
        }
        if (e instanceof InterruptedIOException || e instanceof java.net.UnknownHostException
                || e instanceof java.net.ConnectException || e instanceof java.net.SocketException
                || e instanceof javax.net.ssl.SSLException) {
            return new DownloadException(DownloadException.Kind.NETWORK, e.getClass().getSimpleName() + ": " + msg, 0, e);
        }
        return new DownloadException(DownloadException.Kind.NETWORK, msg, 0, e);
    }

    private static boolean sleep(DownloadBatch batch, long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (batch.isCancelled()) return false;
            try {
                Thread.sleep(Math.min(100, ms));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }
}
