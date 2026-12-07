package dev.craftxr.launcher;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.Executor;

import dev.craftxr.core.Log;
import dev.craftxr.core.download.DownloadException;
import dev.craftxr.launcher.ui.CxDialog;
import dev.craftxr.minecraft.Instance;
import dev.craftxr.minecraft.SupportedVersions;
import dev.craftxr.minecraft.content.ContentFile;
import dev.craftxr.minecraft.content.ContentInstaller;
import dev.craftxr.minecraft.content.ContentProject;
import dev.craftxr.minecraft.content.ContentSource;
import dev.craftxr.minecraft.content.InstalledContent;
import dev.craftxr.minecraft.content.Modpacks;

/**
 * A modpack archive (.mrpack or CurseForge zip) becomes a new instance: create it, download the pack's files,
 * then unpack its overrides. Used by the content browser and by "Import" in the instance list.
 */
final class ModpackImport {
    private static final String TAG = "Modpack";

    private ModpackImport() {}

    /** {@code title}, or "title 2", "title 3"… when an instance already has that name. */
    static String uniqueName(CraftXRApp app, String title) {
        String base = title.trim();
        if (base.isEmpty()) base = "Imported";
        if (base.length() > 28) base = base.substring(0, 28).trim();
        String name = base;
        for (int i = 2; i < 100; i++) {
            try {
                app.instances().validateName(name, null);
                return name;
            } catch (IllegalArgumentException e) {
                name = base + " " + i;
            }
        }
        return base + " " + System.currentTimeMillis() % 1000;
    }

    /**
     * IO thread. {@code p}/{@code f} describe where the pack came from (for a local file: title only).
     * The archive is deleted once its overrides are unpacked.
     */
    static void create(Activity a, CraftXRApp app, Executor io, ContentSource curseForge, ContentProject p,
                       ContentFile f, File archive, Runnable onReady) {
        Handler main = new Handler(Looper.getMainLooper());
        try {
            Modpacks.Pack pack = Modpacks.read(archive);
            if (!"fabric".equals(pack.loader)) {
                throw new IOException(p.title + " uses " + (pack.loader == null ? "no mod loader" : pack.loader)
                        + "; CraftXR runs Fabric packs only (Vivecraft for VR is a Fabric mod here)");
            }
            if (SupportedVersions.find(pack.minecraftVersion) == null) {
                throw new IOException(p.title + " is for Minecraft " + pack.minecraftVersion + ", which CraftXR does not support yet");
            }
            Instance inst = app.instances().create(uniqueName(app, p.title), pack.minecraftVersion, null);
            File dir = app.instances().dirOf(inst);
            InstalledContent c = InstalledContent.read(dir);
            c.modpack = new InstalledContent.Modpack();
            c.modpack.source = p.source;
            c.modpack.projectId = p.id;
            c.modpack.versionId = f.versionId;
            c.modpack.title = p.title;
            c.modpack.versionName = f.versionName;
            c.modpack.modrinthProjects = ContentInstaller.modrinthProjectsOf(pack);
            c.write(dir);
            ContentInstaller.Plan plan = ContentInstaller.planModpackFiles(pack, dir, curseForge);
            Log.i(TAG, "Modpack " + p.title + " -> instance " + inst.id + ": " + plan.tasks.size() + " files, "
                    + plan.unavailable.size() + " unavailable");
            Runnable finish = () -> io.execute(() -> finish(a, app, p, pack, archive, inst, plan, onReady));
            main.post(() -> {
                app.downloads().dismiss();
                if (plan.tasks.isEmpty()) {
                    finish.run();
                    return;
                }
                try {
                    app.downloads().start("Modpack " + p.title + " files", plan.tasks, finish);
                } catch (DownloadException | IllegalStateException e) {
                    ErrorDialogs.show(a, e, null);
                }
            });
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Modpack install failed", e);
            main.post(() -> ErrorDialogs.show(a, e, null));
        }
    }

    private static void finish(Activity a, CraftXRApp app, ContentProject p, Modpacks.Pack pack, File archive, Instance inst,
                               ContentInstaller.Plan plan, Runnable onReady) {
        Handler main = new Handler(Looper.getMainLooper());
        try {
            int n = Modpacks.extractOverrides(archive, pack, app.instances().dirOf(inst));
            //noinspection ResultOfMethodCallIgnored
            archive.delete();
            Log.i(TAG, "Modpack " + p.title + ": " + n + " override files");
            app.config().selectedInstanceId = inst.id;
            app.saveConfig();
            main.post(() -> {
                app.downloads().dismiss();
                String missing = plan.unavailable.isEmpty() ? "" : "\n\n" + a.getString(R.string.modpack_missing_files,
                        plan.unavailable.size(), String.join(", ", plan.unavailable.subList(0, Math.min(5, plan.unavailable.size()))));
                new CxDialog.Builder(a)
                        .setTitle(a.getString(R.string.modpack_ready_title, p.title))
                        .setMessage(a.getString(R.string.modpack_ready_body, inst.name, inst.minecraftVersion) + missing)
                        .setPositiveButton(android.R.string.ok, (d, w) -> {
                            if (onReady != null) onReady.run();
                        })
                        .show();
            });
        } catch (IOException | RuntimeException e) {
            main.post(() -> ErrorDialogs.show(a, e, null));
        }
    }
}
