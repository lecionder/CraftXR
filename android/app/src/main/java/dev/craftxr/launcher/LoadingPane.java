package dev.craftxr.launcher;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;

import dev.craftxr.minecraft.launch.BootProgress;

/**
 * The loading screen over the launcher while Minecraft boots behind it (GameService). Follows the game's log
 * (instance logs/latest.log) to show the stage, with a bar that keeps creeping inside a stage so a slow step
 * never looks frozen. Hidden when the immersive view takes over (the panel stops), when the game process ends,
 * or on Cancel.
 */
final class LoadingPane {
    private static final long TICK_MS = 200;
    private static final long SLOW_MS = 120_000;

    private final Activity a;
    private final View overlay;
    private final Executor disk;
    private final Runnable onCancel;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ProgressBar bar;
    private final TextView stageText, percent, elapsed, tip;
    private ObjectAnimator pulse;

    private boolean showing;
    private int gen;
    private long startedAt, startedWall, stageAt;
    private BootProgress progress;
    private float shown;
    // log reading (disk thread)
    private File log;
    private long offset;
    private final StringBuilder partial = new StringBuilder();
    private boolean reading;

    LoadingPane(Activity a, View overlay, Executor disk, Runnable onCancel) {
        this.a = a;
        this.overlay = overlay;
        this.disk = disk;
        this.onCancel = onCancel;
        bar = overlay.findViewById(R.id.loadingBar);
        stageText = overlay.findViewById(R.id.loadingStage);
        percent = overlay.findViewById(R.id.loadingPercent);
        elapsed = overlay.findViewById(R.id.loadingElapsed);
        tip = overlay.findViewById(R.id.loadingTip);
        overlay.findViewById(R.id.loadingCancel).setOnClickListener(v -> this.onCancel.run());
    }

    boolean isShowing() {
        return showing;
    }

    /** @param gameLog the instance's logs/latest.log (Minecraft replaces it when it starts) */
    void show(String instanceLine, File gameLog) {
        int g = ++gen;
        showing = true;
        startedAt = stageAt = SystemClock.uptimeMillis();
        startedWall = System.currentTimeMillis();
        progress = new BootProgress();
        shown = 0;
        log = gameLog;
        offset = 0;
        partial.setLength(0);
        reading = false;
        ((TextView) overlay.findViewById(R.id.loadingInstance)).setText(instanceLine);
        tip.setText(R.string.loading_tip);
        bar.setProgress(0);
        render();
        overlay.setAlpha(0f);
        overlay.setVisibility(View.VISIBLE);
        overlay.animate().alpha(1f).setDuration(220).start();
        View logo = overlay.findViewById(R.id.loadingLogo);
        pulse = ObjectAnimator.ofFloat(logo, View.ALPHA, 1f, 0.55f);
        pulse.setDuration(900);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.start();
        main.postDelayed(() -> tick(g), TICK_MS);
    }

    void hide() {
        if (!showing) return;
        showing = false;
        gen++;
        main.removeCallbacksAndMessages(null);
        if (pulse != null) pulse.cancel();
        overlay.animate().cancel();
        overlay.setVisibility(View.GONE);
    }

    private void tick(int g) {
        if (g != gen || !showing || a.isDestroyed()) return;
        if (!reading) readLog(g);
        render();
        main.postDelayed(() -> tick(g), TICK_MS);
    }

    private void render() {
        long now = SystemClock.uptimeMillis();
        BootProgress.Stage s = progress.stage();
        float target = BootProgress.display(s, now - stageAt, typicalMs(s));
        shown = Math.max(shown, shown + (target - shown) * 0.25f); // eases, never goes back
        bar.setProgress(Math.round(shown * 1000));
        percent.setText(a.getString(R.string.loading_percent, Math.round(shown * 100)));
        long secs = (now - startedAt) / 1000;
        elapsed.setText(a.getString(R.string.loading_elapsed, (int) secs));
        stageText.setText(stageLabel(s));
        if (now - startedAt > SLOW_MS) tip.setText(R.string.loading_slow);
    }

    private int stageLabel(BootProgress.Stage s) {
        switch (s) {
            case MODS: return R.string.loading_stage_mods;
            case GAME: return R.string.loading_stage_game;
            case GRAPHICS: return R.string.loading_stage_graphics;
            case RESOURCES: return R.string.loading_stage_resources;
            case RESOURCES_LATE: return R.string.loading_stage_almost;
            case VR: return R.string.loading_stage_vr;
            default: return R.string.loading_stage_java;
        }
    }

    /** How long each stage usually takes on a Quest 3S (measured), for the creeping bar. */
    private static long typicalMs(BootProgress.Stage s) {
        switch (s) {
            case JAVA: return 3000;
            case MODS: return 4000;
            case GAME: return 8000;
            case GRAPHICS: return 3000;
            case RESOURCES: return 4000;
            case RESOURCES_LATE: return 2500;
            default: return 4000;
        }
    }

    /** Reads what the game appended to its log since last time (disk thread), then updates the stage. */
    private void readLog(int g) {
        reading = true;
        File f = log;
        long since = startedWall - 2000;
        disk.execute(() -> {
            BootProgress.Stage reached = null;
            try {
                // Until Minecraft replaces latest.log, the file is the previous session's.
                if (f.isFile() && f.lastModified() >= since) {
                    try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
                        long len = raf.length();
                        if (len < offset) {
                            offset = 0;
                            partial.setLength(0);
                        }
                        if (len > offset) {
                            byte[] buf = new byte[(int) Math.min(len - offset, 1 << 20)];
                            raf.seek(offset);
                            raf.readFully(buf);
                            offset += buf.length;
                            partial.append(new String(buf, StandardCharsets.UTF_8));
                            int nl;
                            while ((nl = partial.indexOf("\n")) >= 0) {
                                String line = partial.substring(0, nl);
                                partial.delete(0, nl + 1);
                                synchronized (this) {
                                    if (progress.line(line)) reached = progress.stage();
                                }
                            }
                        }
                    }
                }
            } catch (IOException ignored) {
                // try again next tick
            }
            BootProgress.Stage r = reached;
            main.post(() -> {
                if (g != gen) return;
                reading = false;
                if (r != null) stageAt = SystemClock.uptimeMillis();
            });
        });
    }
}
