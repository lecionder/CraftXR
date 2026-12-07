package dev.craftxr.launcher;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Executor;

import dev.craftxr.core.Log;
import dev.craftxr.launcher.ui.CxButton;
import dev.craftxr.launcher.ui.CxDialog;
import dev.craftxr.launcher.ui.CxMenu;
import dev.craftxr.launcher.ui.CxToast;
import dev.craftxr.minecraft.WorldBackups;

/** My Worlds → a world's menu: back up now, see backups, restore one. All file work on the disk executor. */
final class BackupDialogs {
    private static final String TAG = "Backups";

    interface Host {
        boolean gameRunning();

        void playWorld(String world);

        /** Something changed on disk (refresh the list). */
        void refresh();
    }

    private BackupDialogs() {}

    static void worldMenu(Activity a, Executor disk, File instanceDir, String world, View anchor, Host host) {
        disk.execute(() -> {
            int count = WorldBackups.list(instanceDir, world).size();
            a.runOnUiThread(() -> {
                if (a.isDestroyed()) return;
                new CxMenu(a, anchor)
                        .add(1, R.string.play)
                        .addDivider()
                        .add(2, R.string.backup_now)
                        .add(3, a.getString(R.string.backup_list, count))
                        .setOnItemClickListener(id -> {
                            if (id == 1) host.playWorld(world);
                            else if (id == 2) backupNow(a, disk, instanceDir, world, host);
                            else list(a, disk, instanceDir, world, host);
                        })
                        .show();
            });
        });
    }

    private static boolean blockedByGame(Activity a, Host host) {
        if (!host.gameRunning()) return false;
        toast(a, a.getString(R.string.backup_game_running));
        return true;
    }

    static void backupNow(Activity a, Executor disk, File instanceDir, String world, Host host) {
        if (blockedByGame(a, host)) return;
        toast(a, a.getString(R.string.backup_working, world));
        disk.execute(() -> {
            try {
                WorldBackups.Backup b = WorldBackups.create(instanceDir, world, false, System.currentTimeMillis());
                Log.i(TAG, "Backed up " + world + " → " + b.file.getName());
                a.runOnUiThread(() -> toast(a, a.getString(R.string.backup_done, world, Format.bytes(b.size()))));
            } catch (IOException e) {
                Log.w(TAG, "Backup of " + world + " failed", e);
                a.runOnUiThread(() -> ErrorDialogs.show(a, e, null));
            }
        });
    }

    static void list(Activity a, Executor disk, File instanceDir, String world, Host host) {
        disk.execute(() -> {
            List<WorldBackups.Backup> backups = WorldBackups.list(instanceDir, world);
            a.runOnUiThread(() -> {
                if (!a.isDestroyed()) showList(a, disk, instanceDir, world, backups, host);
            });
        });
    }

    private static void showList(Activity a, Executor disk, File instanceDir, String world, List<WorldBackups.Backup> backups, Host host) {
        float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Math.round(24 * dp), 0, Math.round(24 * dp), 0);
        TextView hint = new TextView(a);
        hint.setTextAppearance(R.style.CX_Body);
        hint.setTextSize(13);
        hint.setText(backups.isEmpty() ? a.getString(R.string.backup_none)
                : a.getString(R.string.backup_hint, GameService.AUTO_BACKUPS_KEPT));
        box.addView(hint);
        CxDialog[] dialog = new CxDialog[1];
        DateFormat fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        for (WorldBackups.Backup b : backups) {
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_version_item);
            row.setPadding(Math.round(14 * dp), Math.round(8 * dp), Math.round(8 * dp), Math.round(8 * dp));
            LinearLayout text = new LinearLayout(a);
            text.setOrientation(LinearLayout.VERTICAL);
            TextView when = new TextView(a);
            when.setTextColor(a.getColor(R.color.cx_text));
            when.setTextSize(14);
            when.setText(fmt.format(new Date(b.time)));
            TextView what = new TextView(a);
            what.setTextColor(a.getColor(R.color.cx_text_faint));
            what.setTextSize(12);
            what.setText(a.getString(b.auto ? R.string.backup_auto : R.string.backup_manual) + " · " + Format.bytes(b.size()));
            text.addView(when);
            text.addView(what);
            row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            CxButton restore = CxButton.create(a, R.style.CX_GhostButton, a.getString(R.string.backup_restore));
            restore.setOnClickListener(v -> confirmRestore(a, disk, instanceDir, b, host, dialog[0]));
            row.addView(restore);
            CxButton delete = CxButton.create(a, R.style.CX_TextButton, a.getString(R.string.delete));
            delete.setTextColor(a.getColor(R.color.cx_error));
            delete.setOnClickListener(v -> confirmDelete(a, disk, instanceDir, world, b, host, dialog[0]));
            row.addView(delete);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Math.round(8 * dp);
            box.addView(row, lp);
        }
        dialog[0] = new CxDialog.Builder(a)
                .setTitle(a.getString(R.string.backup_title, world))
                .setView(box)
                .setNeutralButton(R.string.backup_now, (d, w) -> backupNow(a, disk, instanceDir, world, host))
                .setPositiveButton(R.string.close, null)
                .show();
    }

    private static void confirmRestore(Activity a, Executor disk, File instanceDir, WorldBackups.Backup b, Host host, CxDialog list) {
        if (blockedByGame(a, host)) return;
        DateFormat fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        new CxDialog.Builder(a)
                .setTitle(a.getString(R.string.backup_restore_title, b.world))
                .setMessage(a.getString(R.string.backup_restore_body, fmt.format(new Date(b.time))))
                .setDestructive(true)
                .setPositiveButton(R.string.backup_restore, (d, w) -> {
                    if (list != null) list.dismiss();
                    toast(a, a.getString(R.string.backup_restoring, b.world));
                    disk.execute(() -> {
                        try {
                            WorldBackups.restore(instanceDir, b, System.currentTimeMillis());
                            WorldBackups.prune(instanceDir, b.world, GameService.AUTO_BACKUPS_KEPT + 1);
                            Log.i(TAG, "Restored " + b.world + " from " + b.file.getName());
                            a.runOnUiThread(() -> {
                                toast(a, a.getString(R.string.backup_restored, b.world));
                                host.refresh();
                            });
                        } catch (IOException e) {
                            Log.w(TAG, "Restore failed", e);
                            a.runOnUiThread(() -> ErrorDialogs.show(a, e, null));
                        }
                    });
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private static void confirmDelete(Activity a, Executor disk, File instanceDir, String world, WorldBackups.Backup b, Host host, CxDialog list) {
        DateFormat fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        new CxDialog.Builder(a)
                .setTitle(R.string.backup_delete_title)
                .setMessage(a.getString(R.string.backup_delete_body, fmt.format(new Date(b.time))))
                .setDestructive(true)
                .setPositiveButton(R.string.delete, (d, w) -> disk.execute(() -> {
                    boolean ok = b.file.delete();
                    a.runOnUiThread(() -> {
                        if (!ok) toast(a, a.getString(R.string.backup_delete_failed));
                        if (list != null) list.dismiss();
                        list(a, disk, instanceDir, world, host);
                    });
                }))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private static void toast(Activity a, String text) {
        View root = a.findViewById(android.R.id.content);
        if (root != null) CxToast.make(root, text, CxToast.LONG).setAnchorView(R.id.footer).show();
    }
}
