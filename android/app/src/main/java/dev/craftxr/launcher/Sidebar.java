package dev.craftxr.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

import androidx.core.content.ContextCompat;
import androidx.core.view.OneShotPreDrawListener;

/**
 * The sidebar every launcher screen shares (layout/view_sidebar.xml). Home, Account, Versions and My Worlds are
 * panes of {@link LauncherActivity}; Mods and Settings are their own screens with the same sidebar, so moving
 * between them looks like switching panes in one window (the page slides, the window does not).
 */
final class Sidebar {
    static final String EXTRA_PANE = "dev.craftxr.extra.PANE";
    static final String PANE_HOME = "home";
    static final String PANE_ACCOUNT = "account";
    static final String PANE_VERSIONS = "versions";
    static final String PANE_WORLDS = "worlds";
    /** Sidebar item the user came from; sets the direction of the page transition. */
    static final String EXTRA_FROM = "dev.craftxr.extra.FROM_NAV";

    private static final long OUT_MS = 110;
    private static final long IN_MS = 300;

    static final int[] ITEMS = {R.id.navHome, R.id.navMods, R.id.navAccount, R.id.navVersions, R.id.navWorlds, R.id.navSettings};

    private Sidebar() {}

    /** Last Mods/Settings screen shown, so the launcher can slide the indicator back from it. */
    static int lastScreen = R.id.navHome;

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

    /** Puts the indicator on {@code fromNav}, then slides it to {@code toNav} (a screen opened from another item). */
    static void slideIndicator(Activity a, int fromNav, int toNav) {
        markSelected(a, toNav);
        whenLaidOut(a.findViewById(toNav), () -> {
            moveIndicator(a, fromNav, false);
            View indicator = a.findViewById(R.id.navIndicator);
            Object token = new Object();
            indicator.setTag(R.id.cx_anim_token, token);
            afterFirstFrame(indicator, () -> {
                if (indicator.getTag(R.id.cx_anim_token) == token) moveIndicator(a, toNav, true);
            });
        });
    }

    private static void moveIndicator(Activity a, int navId, boolean animate) {
        View indicator = a.findViewById(R.id.navIndicator);
        View item = a.findViewById(navId);
        if (!item.isLaidOut()) {
            whenLaidOut(item, () -> moveIndicator(a, navId, false));
            return;
        }
        float y = item.getTop();
        indicator.setTag(R.id.cx_anim_token, null); // cancels a pending slideIndicator start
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
                .setInterpolator(new OvershootInterpolator(1.2f)).start();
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
        // Start once the page has been drawn: the first frame after a pane swap or a new screen does the layout
        // (and in onCreate the inflation), which used to eat most of the animation or delay it.
        afterFirstFrame(page, () -> {
            if (page.getTag(R.id.cx_anim_token) != token) return; // a newer transition took over
            page.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(IN_MS)
                    .setInterpolator(new DecelerateInterpolator(2.2f)).withLayer().start();
        });
    }

    /**
     * Slides and fades a page out, then runs {@code then}. Returns false (and does nothing) for a second tap while
     * this page is already leaving; the guard expires on its own, so a lost end action can never block navigation.
     */
    static boolean exit(View page, int dir, Runnable then) {
        long now = SystemClock.uptimeMillis();
        Object since = page.getTag(R.id.cx_leaving_since);
        if (since instanceof Long && now - (Long) since < OUT_MS + 400) return false;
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

    /** Mods/Settings: animate this screen's page in, from the direction of the item the user came from. */
    static void enterScreen(Activity a, int current) {
        int from = a.getIntent().getIntExtra(EXTRA_FROM, R.id.navHome);
        lastScreen = current;
        slideIndicator(a, from, current);
        enter(a.findViewById(R.id.screenContent), direction(from, current));
    }

    /** For Mods and Settings: every item leaves this screen for its destination. */
    static void bind(Activity a, int current) {
        setVersion(a);
        markSelected(a, current);
        if (a instanceof ComponentActivity) {
            ((ComponentActivity) a).getOnBackPressedDispatcher().addCallback((ComponentActivity) a, new OnBackPressedCallback(true) {
                @Override
                public void handleOnBackPressed() {
                    exit(a.findViewById(R.id.screenContent), -1, () -> leave(a, true));
                }
            });
        }
        bindPane(a, current, R.id.navHome, PANE_HOME);
        bindPane(a, current, R.id.navAccount, PANE_ACCOUNT);
        bindPane(a, current, R.id.navVersions, PANE_VERSIONS);
        bindPane(a, current, R.id.navWorlds, PANE_WORLDS);
        a.findViewById(R.id.navMods).setOnClickListener(v -> {
            if (current == R.id.navMods) return;
            exit(a.findViewById(R.id.screenContent), direction(current, R.id.navMods), () -> openMods(a, true, current));
        });
        a.findViewById(R.id.navSettings).setOnClickListener(v -> {
            if (current == R.id.navSettings) return;
            exit(a.findViewById(R.id.screenContent), direction(current, R.id.navSettings), () -> openSettings(a, true, current));
        });
    }

    private static void bindPane(Activity a, int current, int navId, String pane) {
        a.findViewById(navId).setOnClickListener(v -> {
            if (current == navId) return;
            exit(a.findViewById(R.id.screenContent), direction(current, navId), () -> {
                a.startActivity(new Intent(a, LauncherActivity.class).putExtra(EXTRA_PANE, pane).putExtra(EXTRA_FROM, current)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                leave(a, true);
            });
        });
    }

    /** Mods for the selected instance. */
    static void openMods(Activity a, boolean finishCurrent, int fromNav) {
        CraftXRApp app = CraftXRApp.get();
        String id = app.config().selectedInstanceId;
        if (id == null || app.instances().get(id) == null) {
            if (app.instances().list().isEmpty()) return;
            id = app.instances().list().get(0).id;
        }
        a.startActivity(new Intent(a, ContentActivity.class).putExtra(ContentActivity.EXTRA_INSTANCE, id)
                .putExtra(EXTRA_FROM, fromNav));
        leave(a, finishCurrent);
    }

    static void openSettings(Activity a, boolean finishCurrent, int fromNav) {
        a.startActivity(new Intent(a, SettingsActivity.class).putExtra(EXTRA_FROM, fromNav));
        leave(a, finishCurrent);
    }

    @SuppressWarnings("deprecation")
    private static void leave(Activity a, boolean finish) {
        if (finish) a.finish();
        a.overridePendingTransition(0, 0);
    }
}
