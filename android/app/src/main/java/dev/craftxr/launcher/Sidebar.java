package dev.craftxr.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.widget.TextView;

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

    /** For Mods and Settings: every item leaves this screen for its destination. */
    static void bind(Activity a, int current) {
        setVersion(a);
        highlight(a, current);
        bindPane(a, current, R.id.navHome, PANE_HOME);
        bindPane(a, current, R.id.navAccount, PANE_ACCOUNT);
        bindPane(a, current, R.id.navVersions, PANE_VERSIONS);
        bindPane(a, current, R.id.navWorlds, PANE_WORLDS);
        a.findViewById(R.id.navMods).setOnClickListener(v -> {
            if (current != R.id.navMods) openMods(a, true);
        });
        a.findViewById(R.id.navSettings).setOnClickListener(v -> {
            if (current != R.id.navSettings) openSettings(a, true);
        });
    }

    private static void bindPane(Activity a, int current, int navId, String pane) {
        a.findViewById(navId).setOnClickListener(v -> {
            if (current == navId) return;
            a.startActivity(new Intent(a, LauncherActivity.class).putExtra(EXTRA_PANE, pane)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            leave(a, true);
        });
    }

    /** Mods for the selected instance. */
    static void openMods(Activity a, boolean finishCurrent) {
        CraftXRApp app = CraftXRApp.get();
        String id = app.config().selectedInstanceId;
        if (id == null || app.instances().get(id) == null) {
            if (app.instances().list().isEmpty()) return;
            id = app.instances().list().get(0).id;
        }
        a.startActivity(new Intent(a, ContentActivity.class).putExtra(ContentActivity.EXTRA_INSTANCE, id));
        leave(a, finishCurrent);
    }

    static void openSettings(Activity a, boolean finishCurrent) {
        a.startActivity(new Intent(a, SettingsActivity.class));
        leave(a, finishCurrent);
    }

    @SuppressWarnings("deprecation")
    private static void leave(Activity a, boolean finish) {
        if (finish) a.finish();
        a.overridePendingTransition(0, 0);
    }
}
