package dev.craftxr.launcher;

import android.app.Activity;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;

import dev.craftxr.core.Log;
import dev.craftxr.launcher.ui.CxDialog;
import dev.craftxr.launcher.ui.CxSegmented;
import dev.craftxr.launcher.ui.CxSwitch;
import dev.craftxr.minecraft.Instance;
import dev.craftxr.minecraft.SupportedVersions;
import dev.craftxr.minecraft.content.ContentFile;
import dev.craftxr.minecraft.content.ContentProject;
import dev.craftxr.minecraft.content.CurseForgeContent;
import dev.craftxr.minecraft.content.InstanceArchive;
import dev.craftxr.minecraft.content.ModrinthContent;
import dev.craftxr.minecraft.content.Modpacks;
import dev.craftxr.minecraft.install.InstallPlanner;
import dev.craftxr.minecraft.launch.ToolsMod;

/**
 * Instance list → Export / Import. Exports land in Download/CraftXR (and can be shared); imports accept a
 * CraftXR backup (.zip with {@value InstanceArchive#INFO}), a Modrinth .mrpack or a CurseForge modpack zip.
 */
final class InstanceTransfer {
    private static final String TAG = "Transfer";

    private InstanceTransfer() {}

    // ---- Export -----------------------------------------------------------------------------

    static void export(Activity a, CraftXRApp app, Instance inst, Executor bg) {
        View v = a.getLayoutInflater().inflate(R.layout.dialog_export, null);
        CxSegmented format = v.findViewById(R.id.exportFormat);
        TextView explain = v.findViewById(R.id.exportExplain);
        CxSwitch worlds = v.findViewById(R.id.exportWorlds);
        format.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            boolean zip = id == R.id.formatZip;
            explain.setText(zip ? R.string.export_zip_explain : R.string.export_mrpack_explain);
            worlds.setVisibility(zip ? View.VISIBLE : View.GONE);
        });
        new CxDialog.Builder(a)
                .setTitle(a.getString(R.string.export_title, inst.name))
                .setView(v)
                .setPositiveButton(R.string.export, (d, w) ->
                        run(a, app, inst, bg, format.getCheckedButtonId() == R.id.formatZip, worlds.isChecked()))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void run(Activity a, CraftXRApp app, Instance inst, Executor bg, boolean zip, boolean withWorlds) {
        Handler main = new Handler(Looper.getMainLooper());
        CxDialog busy = new CxDialog.Builder(a)
                .setTitle(R.string.export_working)
                .setMessage(a.getString(R.string.export_working_body, inst.name))
                .setCancelable(false)
                .show();
        bg.execute(() -> {
            File dir = app.instances().dirOf(inst);
            String stamp = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
            String base = safe(inst.name) + "-" + inst.minecraftVersion + "-" + stamp;
            File outDir = app.paths().cacheFile("exports");
            File[] old = outDir.listFiles();
            if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
                f.delete();
            //noinspection ResultOfMethodCallIgnored
            outDir.mkdirs();
            Set<String> managed = LauncherActivity.managedModFiles(dir);
            try {
                File out;
                String detail;
                if (zip) {
                    out = new File(outDir, base + (withWorlds ? "-worlds" : "") + ".zip");
                    InstanceArchive.Info info = new InstanceArchive.Info();
                    info.name = inst.name;
                    info.minecraftVersion = inst.minecraftVersion;
                    info.worlds = withWorlds;
                    info.exportedAt = System.currentTimeMillis();
                    int n = InstanceArchive.writeZip(dir, info, managed, out);
                    detail = a.getString(R.string.export_zip_done, n);
                } else {
                    out = new File(outDir, base + ".mrpack");
                    InstallPlanner.InstanceMarker m = InstallPlanner.readMarker(app.paths(), inst);
                    ModrinthContent modrinth = new ModrinthContent(app.http());
                    // CraftXR's tools mod is ours alone; Vivecraft/Sodium are on Modrinth and stay as downloads.
                    InstanceArchive.Stats st = InstanceArchive.writeMrpack(dir, inst.name, inst.minecraftVersion,
                            m != null ? m.loaderVersion : null, java.util.Collections.singleton(ToolsMod.FILE), hashes -> {
                                try {
                                    return modrinth.hostedFiles(hashes);
                                } catch (IOException e) {
                                    Log.w(TAG, "Modrinth lookup failed; copying every file", e);
                                    return java.util.Collections.emptyMap();
                                }
                            }, out);
                    detail = a.getString(R.string.export_mrpack_done, st.downloads, st.copied);
                }
                Exports.saveDownload(a, out, zip ? "application/zip" : "application/x-modrinth-modpack+zip");
                Log.i(TAG, "Exported " + inst.id + " -> " + out.getName() + " (" + out.length() + " bytes)");
                File done = out;
                main.post(() -> {
                    busy.dismiss();
                    if (a.isFinishing()) return;
                    new CxDialog.Builder(a)
                            .setTitle(R.string.export_done_title)
                            .setMessage(a.getString(R.string.export_done_body, Exports.FOLDER, done.getName(),
                                    Format.bytes(done.length())) + "\n\n" + detail)
                            .setPositiveButton(android.R.string.ok, null)
                            .setNeutralButton(R.string.share, (d, w) -> {
                                if (!Exports.share(a, done, zip ? "application/zip" : "application/octet-stream", a.getString(R.string.share))) {
                                    ErrorDialogs.show(a, new IOException(a.getString(R.string.share_unavailable)), null);
                                }
                            })
                            .show();
                });
            } catch (Exception e) {
                Log.w(TAG, "Export failed", e);
                main.post(() -> {
                    busy.dismiss();
                    ErrorDialogs.show(a, e, null);
                });
            }
        });
    }

    private static String safe(String name) {
        String s = name.replaceAll("[^A-Za-z0-9._-]+", "_").replaceAll("^_+|_+$", "");
        return s.isEmpty() ? "instance" : s;
    }

    // ---- Import -----------------------------------------------------------------------------

    /** The file the player picked (ACTION_OPEN_DOCUMENT result). */
    static void importUri(Activity a, CraftXRApp app, Uri uri, Executor bg, Runnable onDone) {
        Handler main = new Handler(Looper.getMainLooper());
        String shown = displayName(a, uri);
        CxDialog busy = new CxDialog.Builder(a)
                .setTitle(R.string.import_working)
                .setMessage(shown)
                .setCancelable(false)
                .show();
        bg.execute(() -> {
            File dir = app.paths().cacheFile("imports");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File copy = new File(dir, "import-" + System.currentTimeMillis() + ".zip");
            try {
                try (InputStream in = a.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(copy)) {
                    if (in == null) throw new IOException("Cannot open " + shown);
                    byte[] buf = new byte[65536];
                    long total = 0;
                    for (int n; (n = in.read(buf)) > 0; ) {
                        total += n;
                        if (total > 8L * 1024 * 1024 * 1024) throw new IOException("File is too large");
                        out.write(buf, 0, n);
                    }
                }
                InstanceArchive.Info info = InstanceArchive.readInfo(copy);
                if (info != null) {
                    if (SupportedVersions.find(info.minecraftVersion) == null) {
                        throw new IOException(a.getString(R.string.import_unsupported_version, info.minecraftVersion));
                    }
                    Instance inst = app.instances().create(ModpackImport.uniqueName(app, info.name), info.minecraftVersion, null);
                    int n;
                    try {
                        n = InstanceArchive.extractZip(copy, app.instances().dirOf(inst));
                    } catch (IOException e) {
                        app.instances().delete(inst.id);
                        throw e;
                    }
                    //noinspection ResultOfMethodCallIgnored
                    copy.delete();
                    app.config().selectedInstanceId = inst.id;
                    app.saveConfig();
                    Log.i(TAG, "Imported backup " + shown + " -> " + inst.id + " (" + n + " files)");
                    main.post(() -> {
                        busy.dismiss();
                        new CxDialog.Builder(a)
                                .setTitle(R.string.import_done_title)
                                .setMessage(a.getString(R.string.import_done_body, inst.name, inst.minecraftVersion))
                                .setPositiveButton(android.R.string.ok, null)
                                .show();
                        if (onDone != null) onDone.run();
                    });
                    return;
                }
                Modpacks.Pack pack;
                try {
                    pack = Modpacks.read(copy);
                } catch (IOException | RuntimeException e) {
                    throw new IOException(a.getString(R.string.import_unknown_file, shown), e);
                }
                ContentProject p = new ContentProject();
                p.title = pack.name != null ? pack.name : shown.replaceAll("\\.(mrpack|zip)$", "");
                ContentFile f = new ContentFile();
                f.versionName = pack.version;
                main.post(busy::dismiss);
                ModpackImport.create(a, app, bg, new CurseForgeContent(app.http(), BuildConfig.CURSEFORGE_API_KEY), p, f, copy, onDone);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Import failed", e);
                //noinspection ResultOfMethodCallIgnored
                copy.delete();
                main.post(() -> {
                    busy.dismiss();
                    ErrorDialogs.show(a, e, null);
                });
            }
        });
    }

    private static String displayName(Activity a, Uri uri) {
        try (Cursor c = a.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null) return n;
            }
        } catch (RuntimeException ignored) {
            // fall through
        }
        String last = uri.getLastPathSegment();
        return last != null ? last : "file";
    }
}
