package dev.craftxr.launcher;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

import dev.craftxr.core.Log;
import dev.craftxr.core.download.DownloadException;
import dev.craftxr.launcher.ui.CxDialog;
import dev.craftxr.launcher.ui.CxToast;
import dev.craftxr.minecraft.Instance;
import dev.craftxr.minecraft.content.ContentInstaller;
import dev.craftxr.minecraft.content.ContentProject;
import dev.craftxr.minecraft.content.ContentType;
import dev.craftxr.minecraft.content.ModCheck;
import dev.craftxr.minecraft.content.ModrinthContent;
import dev.craftxr.minecraft.install.InstallPlanner;
import dev.craftxr.minecraft.launch.CrashAdvisor;

/**
 * Runs {@link ModCheck} on an instance and, when Fabric would refuse to start, explains why and offers one fix:
 * duplicate copies and mods that break others (or are made for another Minecraft) are disabled (".disabled",
 * reversible); missing required mods are downloaded from Modrinth. CraftXR's own mods are never touched.
 */
final class ModCheckDialog {
    private static final String TAG = "ModCheck";

    private ModCheckDialog() {}

    /**
     * @param beforePlay true: called by PLAY — silent when all is well, offers "play anyway"
     * @param then       continues (the launch, or a list refresh) after a fix or "play anyway"; not after cancel
     * @param cancelled  run when the player cancels (may be null)
     */
    static void run(Activity a, CraftXRApp app, Instance inst, File dir, Executor bg, boolean beforePlay,
                    Runnable then, Runnable cancelled) {
        run(a, app, inst, dir, bg, beforePlay, beforePlay, then, cancelled);
    }

    /** @param quiet no "all good" message when nothing is wrong */
    static void run(Activity a, CraftXRApp app, Instance inst, File dir, Executor bg, boolean quiet, boolean beforePlay,
                    Runnable then, Runnable cancelled) {
        Handler main = new Handler(Looper.getMainLooper());
        bg.execute(() -> {
            List<ModCheck.Problem> problems;
            try {
                problems = ModCheck.check(ModCheck.scan(new File(dir, "mods")), inst.minecraftVersion);
            } catch (RuntimeException e) {
                Log.w(TAG, "Mod check failed", e);
                problems = new ArrayList<>();
            }
            List<ModCheck.Problem> found = problems;
            main.post(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                if (found.isEmpty()) {
                    if (!quiet) toast(a, a.getString(R.string.modcheck_ok));
                    if (then != null) then.run();
                    return;
                }
                Log.i(TAG, found.size() + " problem(s): " + found);
                StringBuilder msg = new StringBuilder();
                for (ModCheck.Problem p : found) msg.append("• ").append(describe(a, p)).append('\n');
                msg.append('\n').append(a.getString(R.string.modcheck_fix_explain));
                CxDialog.Builder b = new CxDialog.Builder(a)
                        .setTitle(a.getResources().getQuantityString(R.plurals.modcheck_title, found.size(), found.size()))
                        .setMessage(msg.toString().trim())
                        .setPositiveButton(beforePlay ? R.string.modcheck_fix_and_play : R.string.modcheck_fix,
                                (d, w) -> fix(a, app, inst, dir, bg, found, then))
                        .setNegativeButton(android.R.string.cancel, (d, w) -> {
                            if (cancelled != null) cancelled.run();
                        });
                if (beforePlay && then != null) b.setNeutralButton(R.string.modcheck_play_anyway, (d, w) -> then.run());
                b.show();
            });
        });
    }

    static String describe(Activity a, ModCheck.Problem p) {
        switch (p.kind) {
            case DUPLICATE:
                return a.getString(R.string.modcheck_duplicate, p.mod.label(), p.mod.file.getName(), p.other.file.getName());
            case BREAKS:
                return a.getString(R.string.modcheck_breaks, p.mod.label(), p.other.label());
            default:
                if ("minecraft".equals(p.missingId)) return a.getString(R.string.modcheck_wrong_minecraft, p.mod.label(), p.wanted);
                return a.getString(R.string.modcheck_missing, p.mod.label(), p.missingId);
        }
    }

    private static void fix(Activity a, CraftXRApp app, Instance inst, File dir, Executor bg,
                            List<ModCheck.Problem> problems, Runnable then) {
        Handler main = new Handler(Looper.getMainLooper());
        Set<String> managed = LauncherActivity.managedModFiles(dir);
        bg.execute(() -> {
            Set<File> disable = new LinkedHashSet<>();
            Set<String> fetch = new LinkedHashSet<>();
            for (ModCheck.Problem p : problems) {
                switch (p.kind) {
                    case DUPLICATE: {
                        // Keep the newer copy (by version, then by file date).
                        ModCheck.Mod older = olderOf(p.mod, p.other);
                        ModCheck.Mod keep = older == p.mod ? p.other : p.mod;
                        if (!managed.contains(older.file.getName())) disable.add(older.file);
                        else if (!managed.contains(keep.file.getName())) disable.add(keep.file);
                        break;
                    }
                    case BREAKS:
                        if (!managed.contains(p.mod.file.getName())) disable.add(p.mod.file);
                        else if (!managed.contains(p.other.file.getName())) disable.add(p.other.file);
                        break;
                    default:
                        if ("minecraft".equals(p.missingId)) {
                            if (!managed.contains(p.mod.file.getName())) disable.add(p.mod.file);
                        } else {
                            fetch.add(ModCheck.modrinthSlug(p.missingId));
                        }
                }
            }
            List<String> done = new ArrayList<>();
            for (File f : disable) {
                if (!f.isFile()) continue;
                try {
                    CrashAdvisor.disable(f);
                    done.add(f.getName());
                } catch (IOException e) {
                    Log.w(TAG, "Cannot disable " + f, e);
                }
            }
            // Missing mods: one combined download from Modrinth (with their own dependencies).
            ContentInstaller.Plan all = new ContentInstaller.Plan();
            List<String> notFound = new ArrayList<>();
            ModrinthContent modrinth = new ModrinthContent(app.http());
            Set<String> managedProjects = new HashSet<>(InstallPlanner.modsFor(true));
            InstallPlanner.InstanceMarker m = InstallPlanner.readMarker(app.paths(), inst);
            if (m != null && m.managedProjects != null) managedProjects.addAll(m.managedProjects);
            for (String slug : fetch) {
                ContentProject p = new ContentProject();
                p.source = ModrinthContent.ID;
                p.id = slug;
                p.slug = slug;
                p.title = slug;
                p.type = ContentType.MOD;
                try {
                    ContentInstaller.Plan one = ContentInstaller.planAdd(modrinth, p, dir, inst.minecraftVersion, managedProjects);
                    all.tasks.addAll(one.tasks);
                    all.entries.addAll(one.entries);
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "No Modrinth download for " + slug + ": " + e.getMessage());
                    notFound.add(slug);
                }
            }
            main.post(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                if (!done.isEmpty()) toast(a, a.getString(R.string.modcheck_disabled, String.join(", ", done)));
                if (!notFound.isEmpty()) {
                    new CxDialog.Builder(a)
                            .setTitle(R.string.modcheck_not_found_title)
                            .setMessage(a.getString(R.string.modcheck_not_found_body, String.join(", ", notFound)))
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                }
                if (all.tasks.isEmpty()) {
                    if (notFound.isEmpty() && then != null) then.run();
                    return;
                }
                try {
                    app.downloads().start(a.getString(R.string.modcheck_downloading, all.tasks.size()), all.tasks, () -> bg.execute(() -> {
                        try {
                            ContentInstaller.commit(dir, all);
                            main.post(() -> {
                                app.downloads().dismiss();
                                if (notFound.isEmpty() && then != null) then.run();
                            });
                        } catch (IOException e) {
                            main.post(() -> ErrorDialogs.show(a, e, null));
                        }
                    }));
                } catch (DownloadException | IllegalStateException e) {
                    ErrorDialogs.show(a, e, null);
                }
            });
        });
    }

    private static void toast(Activity a, String text) {
        CxToast.make(a.findViewById(android.R.id.content), text, CxToast.LONG).show();
    }

    private static ModCheck.Mod olderOf(ModCheck.Mod x, ModCheck.Mod y) {
        int c = ModCheck.compareVersions(x.version, y.version);
        if (c != 0) return c < 0 ? x : y;
        return x.file.lastModified() <= y.file.lastModified() ? x : y;
    }
}
