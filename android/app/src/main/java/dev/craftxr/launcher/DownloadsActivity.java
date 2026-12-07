package dev.craftxr.launcher;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import dev.craftxr.core.download.DownloadBatch;
import dev.craftxr.core.download.DownloadException;
import dev.craftxr.core.download.DownloadTask;
import dev.craftxr.core.error.UserError;
import dev.craftxr.launcher.ui.CxButton;

/** Per-file view of the current download batch, with cancel and retry. */
public final class DownloadsActivity extends AppCompatActivity implements Downloads.Observer {
    private Downloads downloads;
    private TextView summary, empty;
    private ProgressBar overall;
    private CxButton retry, cancel;
    private final TaskAdapter adapter = new TaskAdapter();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_downloads);
        downloads = CraftXRApp.get().downloads();
        summary = findViewById(R.id.summary);
        empty = findViewById(R.id.empty);
        overall = findViewById(R.id.overall);
        retry = findViewById(R.id.retryButton);
        cancel = findViewById(R.id.cancelButton);
        RecyclerView list = findViewById(R.id.taskList);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        findViewById(R.id.backButton).setOnClickListener(v -> finish());
        cancel.setOnClickListener(v -> downloads.cancel());
        retry.setOnClickListener(v -> {
            try {
                downloads.retry();
            } catch (DownloadException e) {
                ErrorDialogs.show(this, e, null);
            }
        });
        render(downloads.current(), downloads.lastSnapshot());
    }

    @Override
    protected void onStart() {
        super.onStart();
        downloads.addObserver(this);
    }

    @Override
    protected void onStop() {
        downloads.removeObserver(this);
        super.onStop();
    }

    @Override
    public void onDownloadUpdate(DownloadBatch batch, DownloadBatch.Snapshot s, boolean finished) {
        render(batch, s);
    }

    private void render(DownloadBatch batch, DownloadBatch.Snapshot s) {
        boolean has = batch != null && s != null;
        empty.setVisibility(has ? View.GONE : View.VISIBLE);
        overall.setVisibility(has ? View.VISIBLE : View.GONE);
        cancel.setEnabled(has && s.state == DownloadBatch.State.RUNNING);
        retry.setEnabled(has && (s.state == DownloadBatch.State.FAILED || s.state == DownloadBatch.State.CANCELLED));
        if (!has) {
            summary.setText("");
            adapter.submit(new ArrayList<>());
            return;
        }
        String bytes = s.totalBytes > 0 ? Format.bytes(s.doneBytes) + " of " + Format.bytes(s.totalBytes) : Format.bytes(s.doneBytes);
        summary.setText(batch.name + "\n" + s.filesDone + " of " + s.filesTotal + " files · " + bytes
                + (s.filesFailed > 0 ? " · " + s.filesFailed + " failed" : "")
                + " · " + s.state.name().toLowerCase(java.util.Locale.ROOT));
        overall.setProgress((int) (s.fraction() * 1000), true);
        adapter.submit(batch.tasks());
    }

    private static final class TaskAdapter extends RecyclerView.Adapter<TaskAdapter.H> {
        private final List<DownloadTask> tasks = new ArrayList<>();

        void submit(List<DownloadTask> t) {
            tasks.clear();
            tasks.addAll(t);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public H onCreateViewHolder(@NonNull ViewGroup p, int type) {
            return new H(LayoutInflater.from(p.getContext()).inflate(R.layout.item_download, p, false));
        }

        @Override
        public void onBindViewHolder(@NonNull H h, int pos) {
            DownloadTask t = tasks.get(pos);
            h.label.setText(t.label);
            long total = Math.max(t.totalBytes(), t.expectedSize);
            String state;
            int color = R.color.cx_text_dim;
            switch (t.state()) {
                case RUNNING: state = total > 0 ? Format.bytes(t.bytesDone()) + " / " + Format.bytes(total) : Format.bytes(t.bytesDone()); break;
                case VERIFYING: state = "Verifying"; break;
                case DONE: state = "Done"; color = R.color.cx_ok; break;
                case SKIPPED: state = "Already up to date"; color = R.color.cx_ok; break;
                case FAILED: state = "Failed"; color = R.color.cx_err; break;
                case CANCELLED: state = "Cancelled"; color = R.color.cx_warn; break;
                default: state = "Queued"; break;
            }
            if (t.attempts() > 1 && !t.isFinished()) state += " · attempt " + t.attempts();
            h.state.setText(state);
            h.state.setTextColor(ContextCompat.getColor(h.itemView.getContext(), color));
            int pct = t.isSuccessful() ? 1000 : total > 0 ? (int) Math.min(1000, t.bytesDone() * 1000 / total) : 0;
            h.bar.setProgress(pct, true);
            if (t.state() == DownloadTask.State.FAILED && t.error() != null) {
                UserError e = UserError.from(t.error());
                h.error.setText(e.title + " - " + t.error().getMessage());
                h.error.setVisibility(View.VISIBLE);
            } else {
                h.error.setVisibility(View.GONE);
            }
        }

        @Override
        public int getItemCount() { return tasks.size(); }

        static final class H extends RecyclerView.ViewHolder {
            final TextView label, state, error;
            final ProgressBar bar;

            H(View v) {
                super(v);
                label = v.findViewById(R.id.label);
                state = v.findViewById(R.id.state);
                error = v.findViewById(R.id.error);
                bar = v.findViewById(R.id.bar);
            }
        }
    }
}
