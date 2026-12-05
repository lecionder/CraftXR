package dev.craftxr.core.download;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** A named group of tasks that progress, finish, cancel and retry together. */
public final class DownloadBatch {
    public enum State { RUNNING, DONE, FAILED, CANCELLED }

    public final String name;
    private final List<DownloadTask> tasks;
    final AtomicBoolean cancelled = new AtomicBoolean();

    DownloadBatch(String name, List<DownloadTask> tasks) {
        this.name = name;
        this.tasks = Collections.unmodifiableList(new ArrayList<>(tasks));
    }

    public List<DownloadTask> tasks() { return tasks; }

    public boolean isCancelled() { return cancelled.get(); }

    /** Consistent-enough view of progress for display. */
    public Snapshot snapshot() {
        Snapshot s = new Snapshot();
        s.filesTotal = tasks.size();
        boolean anyRunning = false;
        for (DownloadTask t : tasks) {
            long total = Math.max(t.totalBytes, t.expectedSize);
            s.totalBytes += Math.max(total, 0);
            switch (t.state) {
                case DONE:
                case SKIPPED:
                    s.filesDone++;
                    s.doneBytes += Math.max(total, t.bytesDone);
                    break;
                case FAILED:
                    s.filesFailed++;
                    s.doneBytes += t.bytesDone;
                    if (s.firstError == null) s.firstError = t.error;
                    break;
                case CANCELLED:
                    s.filesCancelled++;
                    s.doneBytes += t.bytesDone;
                    break;
                default:
                    anyRunning = true;
                    s.doneBytes += t.bytesDone;
                    if (t.state == DownloadTask.State.RUNNING || t.state == DownloadTask.State.VERIFYING) {
                        s.activeLabels.add(t.label);
                    }
            }
        }
        if (anyRunning) s.state = State.RUNNING;
        else if (s.filesFailed > 0) s.state = State.FAILED;
        else if (s.filesCancelled > 0 || cancelled.get()) s.state = State.CANCELLED;
        else s.state = State.DONE;
        return s;
    }

    public static final class Snapshot {
        public State state;
        public int filesTotal, filesDone, filesFailed, filesCancelled;
        public long totalBytes, doneBytes;
        public Throwable firstError;
        public final List<String> activeLabels = new ArrayList<>();

        /** 0..1, by bytes when sizes are known, otherwise by file count. */
        public float fraction() {
            if (totalBytes > 0) return Math.min(1f, doneBytes / (float) totalBytes);
            return filesTotal == 0 ? 1f : (filesDone + filesFailed) / (float) filesTotal;
        }

        public boolean isFinished() { return state != State.RUNNING; }
    }
}
