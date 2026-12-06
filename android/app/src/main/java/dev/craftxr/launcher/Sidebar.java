package dev.craftxr.launcher;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.view.OneShotPreDrawListener;

/**
 * The launcher's sidebar (layout/view_sidebar.xml) and its page transitions. Every item is a pane of
 * {@link LauncherActivity}: switching never opens a new window, which on Horizon OS took 250-450 ms and could hide
 * the transition entirely.
 */
final class Sidebar {
    private static final long OUT_MS = 110;
    private static final long IN_MS = 300;

    static final int[] ITEMS = {R.id.navHome, R.id.navMods, R.id.navAccount, R.id.navVersions, R.id.navWorlds, R.id.navSettings};

    private Sidebar() {}

    /** Marks {@code navId} as the current item; the purple indicator slides to it. */
    static void highlight(Activity a, int navId) {
        highlight(a, navId, true);
    }

    static void highlight(Activity a, int navId, boolean animate) {
        markSelected(a, navId);
        moveIndicator(a, navId, animate);
    }

    /** Text and icon colours of the items, without moving the indicator. */
    private static void markSelected(Activity a, int navId) {
        for (int id : ITEMS) {
            TextView t = a.findViewById(id);
            boolean on = id == navId;
            t.setSelected(on);
            t.setCompoundDrawableTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(a, on ? R.color.cx_text : R.color.cx_text_dim)));
        }
    }

    private static void moveIndicator(Activity a, int navId, boolean animate) {
        View indicator = a.findViewById(R.id.navIndicator);
        View item = a.findViewById(navId);
        if (!item.isLaidOut()) {
            whenLaidOut(item, () -> moveIndicator(a, navId, false));
            return;
        }
        float y = item.getTop();
        indicator.animate().cancel();
        if (!animate || indicator.getAlpha() == 0f) {
            indicator.setTranslationY(y);
            indicator.setScaleX(1f);
            indicator.setAlpha(1f);
            return;
        }
        // Slide with a small overshoot, narrowing a little while it travels.
        indicator.setScaleX(0.96f);
        indicator.animate().translationY(y).scaleX(1f).setDuration(340)
                .setInterpolator(new OvershootInterpolator(1.2f)).withLayer().start();
    }

    private static void whenLaidOut(View v, Runnable r) {
        if (v.isLaidOut()) {
            r.run();
            return;
        }
        v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int l, int t, int rr, int b, int ol, int ot, int or, int ob) {
                view.removeOnLayoutChangeListener(this);
                view.post(r);
            }
        });
    }

    static void setVersion(Activity a) {
        ((TextView) a.findViewById(R.id.buildChip)).setText("v" + BuildConfig.VERSION_NAME);
    }

    // ---- Page transitions ------------------------------------------------------------------

    /** Position in the sidebar; pages below the current one come in from below, pages above from above. */
    static int order(int navId) {
        for (int k = 0; k < ITEMS.length; k++) if (ITEMS[k] == navId) return k;
        return 0;
    }

    static int direction(int fromNav, int toNav) {
        return Integer.signum(order(toNav) - order(fromNav));
    }

    /** Slides and fades a page in. {@code dir} 1: from below, -1: from above, 0: fade only. */
    static void enter(View page, int dir) {
        float d = page.getResources().getDisplayMetrics().density;
        Object token = new Object();
        page.setTag(R.id.cx_anim_token, token);
        page.setTag(R.id.cx_leaving_since, null);
        page.animate().cancel();
        page.setAlpha(0f);
        page.setTranslationY(dir * 32 * d);
        page.setScaleX(0.985f);
        page.setScaleY(0.985f);
        // Start once the page has been drawn: the first frame after a swap does its layout (and, for a pane shown
        // the first time, its inflation), which would otherwise eat most of the animation.
        afterFirstFrame(page, () -> {
            if (page.getTag(R.id.cx_anim_token) != token) return; // a newer transition took over
            page.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(IN_MS)
                    .setInterpolator(new DecelerateInterpolator(2.2f)).withLayer().start();
        });
    }

    /** Slides and fades a page out, then runs {@code then}. Returns false for a second tap while it is leaving. */
    static boolean exit(View page, int dir, Runnable then) {
        long now = SystemClock.uptimeMillis();
        Object since = page.getTag(R.id.cx_leaving_since);
        if (since instanceof Long && now - (Long) since < OUT_MS + 400) return false; // expires: never stuck
        page.setTag(R.id.cx_leaving_since, now);
        Object token = new Object();
        page.setTag(R.id.cx_anim_token, token);
        float d = page.getResources().getDisplayMetrics().density;
        page.animate().cancel();
        page.animate().alpha(0f).translationY(-dir * 16 * d).setDuration(OUT_MS)
                .setInterpolator(new AccelerateInterpolator(1.5f)).withLayer().withEndAction(() -> {
                    if (page.getTag(R.id.cx_anim_token) != token) return;
                    page.setTag(R.id.cx_leaving_since, null);
                    then.run();
                }).start();
        return true;
    }

    /**
     * Runs {@code r} on the frame after {@code v}'s next draw, so an animation starts on a cheap frame instead of the
     * one doing layout. A fallback timer covers a view that is never drawn.
     */
    static void afterFirstFrame(View v, Runnable r) {
        boolean[] done = {false};
        Runnable once = () -> {
            if (done[0]) return;
            done[0] = true;
            r.run();
        };
        OneShotPreDrawListener.add(v, () -> v.postOnAnimation(once));
        v.invalidate();
        v.postDelayed(once, 120);
    }
}
