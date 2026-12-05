package dev.craftxr.launcher;

import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import dev.craftxr.core.download.DownloadBatch;
import dev.craftxr.core.download.DownloadException;
import dev.craftxr.core.download.DownloadManager;
import dev.craftxr.core.download.DownloadTask;

/**
 * App-wide download state: one active batch at a time, observed by the launcher and the
 * downloads screen. Lives in the launcher process; survives activity recreation.
 * While a batch runs, {@link DownloadService} keeps the process in the foreground.
 */
public final class Downloads {
    public interface Observer {
        /** Main thread. {@code finished} is true exactly once per run. */
        void onDownloadUpdate(DownloadBatch batch, DownloadBatch.Snapshot snapshot, boolean finished);
    }

    private final DownloadManager manager = new DownloadManager(8, "CraftXR-Launcher/" + BuildConfig.VERSION_NAME);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Observer> observers = new CopyOnWriteArrayList<>();
    private DownloadBatch current;
    private DownloadBatch.Snapshot last;
    private Runnable onSuccess;

    private final DownloadManager.Listener listener = new DownloadManager.Listener() {
        @Override
        public void onProgress(DownloadBatch batch, DownloadBatch.Snapshot s) {
            main.post(() -> dispatch(batch, s, false));
        }

        @Override
        public void onFinished(DownloadBatch batch, DownloadBatch.Snapshot s) {
            main.post(() -> {
                dispatch(batch, s, true);
                if (s.state == DownloadBatch.State.DONE && onSuccess != null && batch == current) {
                    Runnable r = onSuccess;
                    onSuccess = null;
                    r.run();
                }
            });
        }
    };

    public boolean isBusy() {
        return current != null && (last == null || !last.isFinished());
    }

    public DownloadBatch current() { return current; }
    public DownloadBatch.Snapshot lastSnapshot() { return last; }

    /** Must be called on the main thread. {@code onSuccess} runs on the main thread after a DONE result. */
    public void start(String name, List<DownloadTask> tasks, Runnable onSuccess) throws DownloadException {
        if (isBusy()) throw new IllegalStateException("A download is already running");
        this.onSuccess = onSuccess;
        current = null;
        last = null;
        current = manager.start(name, tasks, listener);
        DownloadService.start(CraftXRApp.get());
    }

    public void cancel() {
        if (current != null) manager.cancel(current);
    }

    public void retry() throws DownloadException {
        if (current == null || isBusy()) return;
        last = null;
        manager.retry(current, listener);
        DownloadService.start(CraftXRApp.get());
    }

    /** Hides a finished batch from the UI. */
    public void dismiss() {
        if (!isBusy()) {
            current = null;
            last = null;
            onSuccess = null;
            for (Observer o : observers) o.onDownloadUpdate(null, null, false);
        }
    }

    public void addObserver(Observer o) {
        observers.addIfAbsent(o);
        if (current != null && last != null) o.onDownloadUpdate(current, last, false);
    }

    public void removeObserver(Observer o) { observers.remove(o); }

    private void dispatch(DownloadBatch batch, DownloadBatch.Snapshot s, boolean finished) {
        if (batch != current) return;
        if (last != null && last.isFinished() && !finished) return; // late tick after finish
        last = s;
        for (Observer o : observers) o.onDownloadUpdate(batch, s, finished);
    }
}
