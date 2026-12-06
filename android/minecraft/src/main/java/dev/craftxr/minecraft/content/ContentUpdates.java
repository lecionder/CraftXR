package dev.craftxr.minecraft.content;

import java.io.File;
import java.io.IOException;
import java.util.List;

import dev.craftxr.core.download.DownloadTask;

/**
 * Finds newer files for what the browser added to an instance (same source, same Minecraft version, Fabric).
 * The result is a normal install plan: download the new files, then {@link ContentInstaller#commit} records them
 * and deletes the replaced files. Modpack-provided mods are not touched (the pack decides their versions).
 */
public final class ContentUpdates {
    private ContentUpdates() {}

    public static ContentInstaller.Plan plan(List<ContentSource> sources, File instanceDir, String mcVersion) {
        InstalledContent installed = InstalledContent.read(instanceDir);
        ContentInstaller.Plan plan = new ContentInstaller.Plan();
        for (InstalledContent.Entry e : installed.entries) {
            ContentSource src = find(sources, e.source);
            if (src == null || !src.available() || e.type == null || e.type == ContentType.MODPACK) continue;
            ContentFile f;
            try {
                f = src.latestFile(e.projectId, e.type, mcVersion, null);
            } catch (IOException | RuntimeException ex) {
                plan.unavailable.add(e.title);
                continue;
            }
            if (f == null || f.versionId == null || f.versionId.equals(e.versionId)) continue;
            if (f.url == null || !ContentPaths.isPlainFileName(f.fileName)) {
                plan.unavailable.add(e.title);
                continue;
            }
            File dest = new File(new File(instanceDir, e.type.folder), f.fileName);
            plan.tasks.add(new DownloadTask(f.url, dest, f.sha1, f.size, e.title));
            if (f.size > 0) plan.knownBytes += f.size;
            InstalledContent.Entry n = new InstalledContent.Entry();
            n.source = e.source;
            n.projectId = e.projectId;
            n.versionId = f.versionId;
            n.title = e.title;
            n.type = e.type;
            n.dependency = e.dependency;
            n.iconUrl = e.iconUrl;
            n.files.add(e.type.folder + "/" + f.fileName);
            n.installedAt = System.currentTimeMillis();
            plan.entries.add(n);
        }
        return plan;
    }

    private static ContentSource find(List<ContentSource> sources, String id) {
        for (ContentSource s : sources) if (s.id().equals(id)) return s;
        return null;
    }
}
