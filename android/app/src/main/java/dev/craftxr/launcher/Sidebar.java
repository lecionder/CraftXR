package dev.craftxr.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

import androidx.core.content.ContextCompat;

/**
 * The sidebar every launcher screen shares (layout/view_sidebar.xml). Home, Account, Versions and My Worlds are
 * panes of {@link LauncherActivity}; Mods and Settings are their own screens with the same sidebar, so moving
 * between them looks like switching panes in one window (no transition animation).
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
    /** True between a page sliding out and the next one sliding in: ignores double taps. */
    private static boolean leaving;

    static final int[] ITEMS = {R.id.navHome, R.id.navMods, R.id.navAccount, R.id.navVersions, R.id.navWorlds, R.id.navSettings};

    private Sidebar() {}

    /** Marks {@code navId} as the current item. */
    static void highlight(Activity a, int navId) {
        for (int id : ITEMS) {
            TextView t = a.findViewById(id);
            boolean on = id == navId;
            t.setSelected(on);
            t.setCompoundDrawableTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(a, on ? R.color.cx_text : R.color.cx_text_dim)));
        }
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
        leaving = false;
        float d = page.getResources().getDisplayMetrics().density;
        page.animate().cancel();
        page.setAlpha(0f);
        page.setTranslationY(dir * 32 * d);
        page.setScaleX(0.985f);
        page.setScaleY(0.985f);
        page.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(IN_MS)
                .setInterpolator(new DecelerateInterpolator(2.2f)).start();
    }

    /** Slides and fades a page out, then runs {@code then}. Returns false if a transition is already running. */
    static boolean exit(View page, int dir, Runnable then) {
        if (leaving) return false;
        leaving = true;
        float d = page.getResources().getDisplayMetrics().density;
        page.animate().cancel();
        page.animate().alpha(0f).translationY(-dir * 16 * d).setDuration(OUT_MS)
                .setInterpolator(new AccelerateInterpolator(1.5f)).withEndAction(() -> {
                    leaving = false;
                    then.run();
                }).start();
        return true;
    }

    /** Mods/Settings: animate this screen's page in, from the direction of the item the user came from. */
    static void enterScreen(Activity a, int current) {
        int from = a.getIntent().getIntExtra(EXTRA_FROM, R.id.navHome);
        enter(a.findViewById(R.id.screenContent), direction(from, current));
    }

    /** For Mods and Settings: every item leaves this screen for its destination. */
    static void bind(Activity a, int current) {
        setVersion(a);
        highlight(a, current);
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
            highlight(a, R.id.navMods);
            exit(a.findViewById(R.id.screenContent), direction(current, R.id.navMods), () -> openMods(a, true, current));
        });
        a.findViewById(R.id.navSettings).setOnClickListener(v -> {
            if (current == R.id.navSettings) return;
            highlight(a, R.id.navSettings);
            exit(a.findViewById(R.id.screenContent), direction(current, R.id.navSettings), () -> openSettings(a, true, current));
        });
    }

    private static void bindPane(Activity a, int current, int navId, String pane) {
        a.findViewById(navId).setOnClickListener(v -> {
            if (current == navId) return;
            highlight(a, navId);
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
