package dev.craftxr.launcher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.ThumbnailUtils;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

import dev.craftxr.core.Log;
import dev.craftxr.launcher.ui.CxDialog;
import dev.craftxr.launcher.ui.CxToast;
import dev.craftxr.launcher.ui.Motion;
import dev.craftxr.minecraft.Instance;

/**
 * My Worlds → Photos & videos: the pictures Minecraft saved in the instance's {@code screenshots/} folder and the
 * CraftXR Camera's videos in {@code recordings/}, newest first, as a grid. Tap one to view or play it, save it to
 * the headset's Pictures/CraftXR or Movies/CraftXR, share it, or delete it.
 */
final class ScreenshotsPane {
    private static final String TAG = "Screenshots";
    private static final int COLUMNS = 4;
    private static final int MAX_SHOWN = 120;
    private static final int THUMB_PX = 360;

    private final Activity a;
    private final View pane;
    private final Executor disk;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap b) {
            return b.getByteCount();
        }
    };
    private File dir;
    private String shownKey;
    private int gen;

    ScreenshotsPane(Activity a, View pane, Executor disk) {
        this.a = a;
        this.pane = pane;
        this.disk = disk;
    }

    /** Rebuilds the grid unless it already shows this folder with the same files. */
    void showIfChanged(Instance i, File instanceDir) {
        File d = i == null ? null : instanceDir;
        String key = key(d);
        if (key.equals(shownKey)) return;
        show(d, key);
    }

    private static String key(File root) {
        if (root == null) return "";
        File s = new File(root, "screenshots"), r = new File(root, "recordings");
        return root.getPath() + ":" + count(s) + ":" + s.lastModified() + ":" + count(r) + ":" + r.lastModified();
    }

    static boolean isVideo(File f) {
        return f.getName().toLowerCase(Locale.ROOT).endsWith(".mp4");
    }

    void refresh() {
        shownKey = null;
        show(dir, null);
    }

    private static int count(File d) {
        String[] n = d.list();
        return n == null ? 0 : n.length;
    }

    private void show(File d, String key) {
        dir = d;
        int g = ++gen;
        disk.execute(() -> {
            List<File> files = new ArrayList<>();
            List<File> all = new ArrayList<>();
            if (d != null) {
                File[] shots = new File(d, "screenshots").listFiles((x, n) -> n.toLowerCase(Locale.ROOT).endsWith(".png")
                        || n.toLowerCase(Locale.ROOT).endsWith(".jpg"));
                File[] videos = new File(d, "recordings").listFiles((x, n) -> n.toLowerCase(Locale.ROOT).endsWith(".mp4")
                        && new File(x, n).length() > 0);
                if (shots != null) all.addAll(Arrays.asList(shots));
                if (videos != null) all.addAll(Arrays.asList(videos));
            }
            all.sort((x, y) -> Long.compare(y.lastModified(), x.lastModified()));
            files.addAll(all.subList(0, Math.min(MAX_SHOWN, all.size())));
            main.post(() -> {
                if (g != gen) return;
                shownKey = key != null ? key : key(d);
                render(files, g);
            });
        });
    }

    private void render(List<File> files, int g) {
        LinearLayout box = pane.findViewById(R.id.shotsList);
        box.removeAllViews();
        float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout row = null;
        for (int k = 0; k < files.size(); k++) {
            if (k % COLUMNS == 0) {
                row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (int) (112 * dp));
                rp.topMargin = (int) (8 * dp);
                box.addView(row, rp);
            }
            File f = files.get(k);
            FrameLayout cell = new FrameLayout(a);
            cell.setBackgroundResource(R.drawable.bg_version_item);
            cell.setClipToOutline(true);
            cell.setClickable(true);
            cell.setFocusable(true);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (k % COLUMNS != 0) cp.leftMargin = (int) (8 * dp);
            ImageView img = new ImageView(a);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setContentDescription(f.getName());
            cell.addView(img, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            TextView when = new TextView(a);
            when.setText(DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(f.lastModified())));
            when.setTextColor(0xFFFFFFFF);
            when.setTextSize(11);
            when.setShadowLayer(4 * dp, 0, 0, 0xCC000000);
            when.setPadding((int) (8 * dp), 0, (int) (8 * dp), (int) (6 * dp));
            cell.addView(when, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START));
            if (isVideo(f)) {
                TextView play = new TextView(a);
                play.setText("\u25B6");
                play.setTextColor(0xFFFFFFFF);
                play.setTextSize(22);
                play.setShadowLayer(6 * dp, 0, 0, 0xCC000000);
                cell.addView(play, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            }
            cell.setOnClickListener(v -> open(f));
            row.addView(cell, cp);
            // Fill the last row so cells keep their width.
            if (k == files.size() - 1) {
                for (int pad = k % COLUMNS + 1; pad < COLUMNS; pad++) {
                    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, 1, 1f);
                    sp.leftMargin = (int) (8 * dp);
                    row.addView(new View(a), sp);
                }
            }
            if (k / COLUMNS < 4) Motion.enter(cell, k);
            loadThumb(f, img, g);
        }
        pane.findViewById(R.id.shotsEmpty).setVisibility(files.isEmpty() ? View.VISIBLE : View.GONE);
        TextView label = pane.findViewById(R.id.worldsLabel);
        label.setText(files.isEmpty() ? "" : String.valueOf(files.size()));
    }

    private void loadThumb(File f, ImageView into, int g) {
        String key = f.getPath() + "@" + f.lastModified();
        Bitmap cached = thumbs.get(key);
        if (cached != null) {
            into.setImageBitmap(cached);
            return;
        }
        disk.execute(() -> {
            if (g != gen) return;
            Bitmap b = isVideo(f) ? videoFrame(f, THUMB_PX) : decode(f, THUMB_PX);
            if (b == null) return;
            thumbs.put(key, b);
            main.post(() -> {
                if (g != gen) return;
                into.setAlpha(0f);
                into.setImageBitmap(b);
                into.animate().alpha(1f).setDuration(180).start();
            });
        });
    }

    static Bitmap decode(File f, int maxWidth) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= maxWidth) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        try {
            return BitmapFactory.decodeFile(f.getPath(), d);
        } catch (OutOfMemoryError e) {
            Log.w(TAG, "Too large: " + f);
            return null;
        }
    }

    /** A frame from the video, about {@code maxWidth} wide, or null. */
    static Bitmap videoFrame(File f, int maxWidth) {
        try {
            return ThumbnailUtils.createVideoThumbnail(f, new Size(maxWidth, maxWidth * 9 / 16), null);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "No thumbnail for " + f.getName() + ": " + e);
            return null;
        }
    }

    private void open(File f) {
        if (isVideo(f)) {
            openVideo(f);
            return;
        }
        float dp = a.getResources().getDisplayMetrics().density;
        ImageView big = new ImageView(a);
        big.setAdjustViewBounds(true);
        big.setScaleType(ImageView.ScaleType.FIT_CENTER);
        big.setMaxHeight((int) (380 * dp));
        big.setContentDescription(f.getName());
        disk.execute(() -> {
            Bitmap b = decode(f, 1600);
            main.post(() -> {
                if (b != null) big.setImageBitmap(b);
            });
        });
        String when = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(f.lastModified()));
        new CxDialog.Builder(a)
                .setTitle(when)
                .setView(big)
                .setPositiveButton(R.string.shot_save, (d, w) -> save(f))
                .setNeutralButton(R.string.share, (d, w) -> {
                    if (!Exports.share(a, f, "image/png", a.getString(R.string.share))) toast(a.getString(R.string.share_unavailable));
                })
                .setNegativeButton(R.string.remove, (d, w) -> confirmDelete(f))
                .show();
    }

    private void openVideo(File f) {
        float dp = a.getResources().getDisplayMetrics().density;
        FrameLayout box = new FrameLayout(a);
        VideoView video = new VideoView(a);
        box.addView(video, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (int) (340 * dp), Gravity.CENTER));
        video.setVideoPath(f.getPath());
        video.setContentDescription(f.getName());
        video.setOnPreparedListener(mp -> {
            mp.setLooping(true);
            video.start();
        });
        video.setOnErrorListener((mp, what, extra) -> {
            Log.w(TAG, "Cannot play " + f.getName() + " (" + what + "/" + extra + ")");
            toast(a.getString(R.string.video_play_failed));
            return true;
        });
        video.setOnClickListener(v -> {
            if (video.isPlaying()) video.pause();
            else video.start();
        });
        String when = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(f.lastModified()));
        new CxDialog.Builder(a)
                .setTitle(when)
                .setView(box)
                .setPositiveButton(R.string.video_save, (d, w) -> save(f))
                .setNeutralButton(R.string.share, (d, w) -> {
                    if (!Exports.share(a, f, "video/mp4", a.getString(R.string.share))) toast(a.getString(R.string.share_unavailable));
                })
                .setNegativeButton(R.string.remove, (d, w) -> confirmDelete(f))
                .setOnDismissListener(d -> video.stopPlayback())
                .show();
    }

    private void save(File f) {
        disk.execute(() -> {
            try {
                if (isVideo(f)) {
                    Exports.saveVideo(a, f, "video/mp4");
                    main.post(() -> toast(a.getString(R.string.video_saved, Exports.FOLDER)));
                    return;
                }
                Exports.saveImage(a, f, f.getName().endsWith(".jpg") ? "image/jpeg" : "image/png");
                main.post(() -> toast(a.getString(R.string.shot_saved, Exports.FOLDER)));
            } catch (Exception e) {
                Log.w(TAG, "Save failed", e);
                main.post(() -> ErrorDialogs.show(a, e, null));
            }
        });
    }

    private void confirmDelete(File f) {
        new CxDialog.Builder(a)
                .setTitle(isVideo(f) ? R.string.video_delete_title : R.string.shot_delete_title)
                .setMessage(a.getString(R.string.shot_delete_body, f.getName()))
                .setDestructive(true)
                .setPositiveButton(R.string.remove, (d, w) -> disk.execute(() -> {
                    boolean ok = f.delete();
                    main.post(() -> {
                        if (!ok) toast(a.getString(R.string.shot_delete_failed));
                        refresh();
                    });
                }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void toast(String text) {
        CxToast.make(a.findViewById(android.R.id.content), text, CxToast.LONG).show();
    }
}
