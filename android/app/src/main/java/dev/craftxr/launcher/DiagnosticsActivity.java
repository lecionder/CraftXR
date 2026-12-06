package dev.craftxr.launcher;

import dev.craftxr.core.LogRetention;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.craftxr.core.CraftXRPaths;
import dev.craftxr.core.Log;

/** Lists launcher/game logs and crash reports; shows, copies and shares them. */
public final class DiagnosticsActivity extends AppCompatActivity {
    public static final String EXTRA_FILE = "dev.craftxr.extra.DIAG_FILE";
    private static final int MAX_VIEW_BYTES = 256 * 1024;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView viewer, viewerTitle;
    private ScrollView scroll;
    private File current;
    private String currentText = "";
    private final FileAdapter adapter = new FileAdapter();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_diagnostics);
        viewer = findViewById(R.id.viewer);
        viewerTitle = findViewById(R.id.viewerTitle);
        scroll = findViewById(R.id.viewerScroll);
        RecyclerView list = findViewById(R.id.fileList);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        findViewById(R.id.backButton).setOnClickListener(v -> finish());
        findViewById(R.id.copyButton).setOnClickListener(v -> copy());
        findViewById(R.id.shareButton).setOnClickListener(v -> share());

        List<File> files = collect(CraftXRApp.get().paths());
        adapter.submit(files);
        String requested = getIntent().getStringExtra(EXTRA_FILE);
        File first = requested != null ? new File(requested) : files.isEmpty() ? null : files.get(0);
        if (first != null) open(first);
        else viewerTitle.setText(R.string.nothing_to_share);
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    static List<File> collect(CraftXRPaths paths) {
        List<File> out = new ArrayList<>();
        for (File f : new File[]{
                new File(paths.logDir(), "game/latest.log"),
                new File(paths.logDir(), "latest.log")}) {
            if (f.isFile()) out.add(f);
        }
        // Crash reports, then earlier sessions (kept for a week, LogRetention), newest first.
        List<File> older = new ArrayList<>();
        File[] crashes = paths.crashDir().listFiles((d, n) -> n.startsWith("crash-"));
        if (crashes != null) out.addAll(sortedNewestFirst(crashes));
        for (File dir : new File[]{new File(paths.logDir(), "game/" + LogRetention.HISTORY),
                new File(paths.logDir(), LogRetention.HISTORY)}) {
            File[] logs = dir.listFiles((d, n) -> n.endsWith(".log"));
            if (logs != null) older.addAll(Arrays.asList(logs));
        }
        out.addAll(sortedNewestFirst(older.toArray(new File[0])));
        return out;
    }

    private static List<File> sortedNewestFirst(File[] files) {
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return Arrays.asList(files);
    }

    private void open(File f) {
        current = f;
        adapter.select(f);
        viewerTitle.setText(describe(f));
        viewer.setText("Loading…");
        io.execute(() -> {
            String text;
            try {
                text = tail(f, MAX_VIEW_BYTES);
            } catch (IOException e) {
                text = "Could not read " + f + ": " + e.getMessage();
            }
            String t = text;
            main.post(() -> {
                currentText = t;
                viewer.setText(t.isEmpty() ? "(empty)" : t);
                if (f.getName().endsWith(".log")) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
                else scroll.scrollTo(0, 0);
            });
        });
    }

    static String tail(File f, int maxBytes) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            long len = raf.length();
            long start = Math.max(0, len - maxBytes);
            byte[] buf = new byte[(int) (len - start)];
            raf.seek(start);
            raf.readFully(buf);
            String s = new String(buf, StandardCharsets.UTF_8);
            return start > 0 ? "… (showing last " + (maxBytes / 1024) + " KB)\n" + s : s;
        }
    }

    private void copy() {
        if (currentText.isEmpty()) {
            Snackbar.make(viewer, R.string.nothing_to_share, Snackbar.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        // Clipboard has practical size limits; keep the tail where errors usually are.
        String clip = currentText.length() > 64_000 ? currentText.substring(currentText.length() - 64_000) : currentText;
        cm.setPrimaryClip(ClipData.newPlainText(current == null ? "CraftXR" : current.getName(), clip));
        Snackbar.make(viewer, R.string.copied, Snackbar.LENGTH_SHORT).show();
    }

    private void share() {
        if (current == null) {
            Snackbar.make(viewer, R.string.nothing_to_share, Snackbar.LENGTH_SHORT).show();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", current);
            Intent send = new Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .putExtra(Intent.EXTRA_SUBJECT, "CraftXR " + BuildConfig.VERSION_NAME + " - " + current.getName())
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, getString(R.string.share)));
        } catch (RuntimeException e) {
            // No share target on the headset, or the file is outside the shareable paths.
            Log.w("Diagnostics", "Share failed", e);
            copy();
        }
    }

    private static String describe(File f) {
        String when = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(f.lastModified()));
        return label(f) + " · " + Format.bytes(f.length()) + " · " + when;
    }

    private static String label(File f) {
        String parent = f.getParentFile() == null ? "" : f.getParentFile().getName();
        if (f.getName().startsWith("crash-")) {
            return "Crash " + (f.getName().contains("game") ? "(game) " : "(launcher) ")
                    + f.getName().replaceAll("crash-(\\d{8})-(\\d{6}).*", "$1 $2");
        }
        if (LogRetention.HISTORY.equals(parent)) {
            File owner = f.getParentFile().getParentFile();
            boolean game = owner != null && "game".equals(owner.getName());
            return (game ? "Game · " : "Launcher · ") + "Earlier session";
        }
        String base = f.getName().equals("latest.log") ? "Current log" : "Previous log";
        return ("game".equals(parent) ? "Game · " : "Launcher · ") + base;
    }

    private final class FileAdapter extends RecyclerView.Adapter<FileAdapter.H> {
        private final List<File> files = new ArrayList<>();
        private File selected;

        void submit(List<File> f) {
            files.clear();
            files.addAll(f);
            notifyDataSetChanged();
        }

        void select(File f) {
            selected = f;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public H onCreateViewHolder(@NonNull ViewGroup p, int type) {
            return new H(LayoutInflater.from(p.getContext()).inflate(R.layout.item_diag_file, p, false));
        }

        @Override
        public void onBindViewHolder(@NonNull H h, int pos) {
            File f = files.get(pos);
            h.title.setText(label(f));
            h.sub.setText(Format.bytes(f.length()));
            h.itemView.setSelected(f.equals(selected));
            h.itemView.setOnClickListener(v -> open(f));
        }

        @Override
        public int getItemCount() { return files.size(); }

        final class H extends RecyclerView.ViewHolder {
            final TextView title, sub;

            H(View v) {
                super(v);
                title = v.findViewById(R.id.title);
                sub = v.findViewById(R.id.sub);
            }
        }
    }
}
