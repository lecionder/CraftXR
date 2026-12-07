package dev.craftxr.minecraft.content;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import dev.craftxr.core.download.DownloadTask;

/**
 * Turns a browser choice into downloads: the project's newest compatible file plus its required dependencies
 * (same source), skipping what the instance already has and the mods CraftXR manages itself (Vivecraft, Sodium
 * and their dependencies). Every download goes through the app's DownloadManager with the source's SHA-1.
 */
public final class ContentInstaller {
    /** Hosts a Modrinth pack may download from (Modrinth's modpack format specification). */
    static final List<String> MRPACK_HOSTS = Arrays.asList(
            "cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com");
    private static final int MAX_DEPTH = 8;

    public static final class Plan {
        public final List<DownloadTask> tasks = new ArrayList<>();
        public final List<InstalledContent.Entry> entries = new ArrayList<>();
        /** Titles/ids whose author does not allow third-party downloads, or with no compatible file. */
        public final List<String> unavailable = new ArrayList<>();
        public long knownBytes;
        /** "A ↔ B" for every file whose author says it does not work with something already in the instance. */
        public final List<String> conflicts = new ArrayList<>();
    }

    private ContentInstaller() {}

    /**
     * @param managedProjects project ids and slugs CraftXR installs itself (Modrinth: the install marker's
     *                        managedProjects plus {@code InstallPlanner.modsFor(true)})
     */
    public static Plan planAdd(ContentSource src, ContentProject project, File instanceDir, String mcVersion,
                               Set<String> managedProjects) throws IOException {
        if (project.type == ContentType.MODPACK) throw new IllegalArgumentException("Modpacks become their own instance");
        if (project.slug != null && managedProjects.contains(project.slug)) {
            throw new IOException(project.title + " is already part of CraftXR's VR setup");
        }
        InstalledContent installed = InstalledContent.read(instanceDir);
        Plan plan = new Plan();
        Set<String> seen = new HashSet<>();
        add(src, project.id, project.title, project.type, false, instanceDir, mcVersion, managedProjects, installed, plan, seen, 0);
        if (!plan.entries.isEmpty() && project.iconUrl != null) plan.entries.get(0).iconUrl = project.iconUrl;
        return plan;
    }

    private static void add(ContentSource src, String projectId, String title, ContentType type, boolean dependency,
                            File instanceDir, String mc, Set<String> managed, InstalledContent installed, Plan plan,
                            Set<String> seen, int depth) throws IOException {
        if (depth > MAX_DEPTH || !seen.add(projectId)) return;
        if (managed.contains(projectId)) {
            if (!dependency) throw new IOException((title != null ? title : projectId) + " is already part of CraftXR's VR setup");
            return;
        }
        if (dependency && installed.find(src.id(), projectId) != null) return;
        ContentFile f = src.latestFile(projectId, type, mc, null);
        if (f == null) {
            if (!dependency) throw new IOException((title != null ? title : projectId) + " has no "
                    + (type == ContentType.RESOURCE_PACK ? "" : "Fabric ") + "version for Minecraft " + mc);
            plan.unavailable.add(projectId);
            return;
        }
        if (f.url == null || !ContentPaths.isPlainFileName(f.fileName)) {
            plan.unavailable.add(title != null ? title : projectId);
            return;
        }
        File dest = new File(new File(instanceDir, type.folder), f.fileName);
        plan.tasks.add(new DownloadTask(f.url, dest, f.sha1, f.size, (title != null ? title : f.fileName)));
        if (f.size > 0) plan.knownBytes += f.size;
        InstalledContent.Entry e = new InstalledContent.Entry();
        e.source = src.id();
        e.projectId = f.projectId != null ? f.projectId : projectId;
        e.versionId = f.versionId;
        e.title = title != null ? title : f.fileName;
        e.type = type;
        e.dependency = dependency;
        e.files.add(type.folder + "/" + f.fileName);
        e.installedAt = System.currentTimeMillis();
        plan.entries.add(e);
        String name = title != null ? title : f.fileName;
        for (String bad : f.incompatibleProjects) {
            InstalledContent.Entry other = installed.find(src.id(), bad);
            if (other != null) plan.conflicts.add(name + " ↔ " + other.title);
            else if (managed.contains(bad)) plan.conflicts.add(name + " ↔ CraftXR VR (" + bad + ")");
        }
        for (String dep : f.requiredProjects) {
            add(src, dep, null, ContentType.MOD, true, instanceDir, mc, managed, installed, plan, seen, depth + 1);
        }
    }

    /**
     * Files of a modpack for a new instance. Modrinth packs list URLs + SHA-1 (only from the hosts the format
     * allows); CurseForge packs list file ids, resolved through {@code curseForge} (needs its API key).
     */
    public static Plan planModpackFiles(Modpacks.Pack pack, File instanceDir, ContentSource curseForge) throws IOException {
        Plan plan = new Plan();
        for (Modpacks.PackFile pf : pack.files) {
            if (pf.path != null) {
                File dest = ContentPaths.resolveInside(instanceDir, pf.path);
                if (dest == null || pf.url == null || !allowedMrpackUrl(pf.url)) {
                    if (pf.required) plan.unavailable.add(pf.path);
                    continue;
                }
                plan.tasks.add(new DownloadTask(pf.url, dest, pf.sha1, pf.size, dest.getName()));
                if (pf.size > 0) plan.knownBytes += pf.size;
            } else {
                if (curseForge == null || !curseForge.available()) throw new IOException("CurseForge modpacks need the CurseForge API key");
                ContentFile f = curseForge.file(pf.cfProjectId, pf.cfFileId);
                if (f.url == null || !ContentPaths.isPlainFileName(f.fileName)) {
                    if (pf.required) plan.unavailable.add(f.fileName != null ? f.fileName : pf.cfProjectId);
                    continue;
                }
                // CurseForge packs mix mods and resource packs; resource packs are zips without a jar extension.
                String folder = f.fileName.endsWith(".jar") ? "mods" : "resourcepacks";
                plan.tasks.add(new DownloadTask(f.url, new File(new File(instanceDir, folder), f.fileName), f.sha1, f.size, f.fileName));
                if (f.size > 0) plan.knownBytes += f.size;
            }
        }
        return plan;
    }

    static boolean allowedMrpackUrl(String url) {
        try {
            URI u = URI.create(url);
            return "https".equals(u.getScheme()) && u.getHost() != null && MRPACK_HOSTS.contains(u.getHost().toLowerCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** After the downloads succeeded: record the new entries. */
    public static void commit(File instanceDir, Plan plan) throws IOException {
        InstalledContent c = InstalledContent.read(instanceDir);
        for (InstalledContent.Entry e : plan.entries) {
            InstalledContent.Entry old = c.find(e.source, e.projectId);
            if (old != null) {
                // An update: drop the older file if its name changed.
                for (String rel : old.files) {
                    if (!e.files.contains(rel) && ContentPaths.isRemovable(rel)) {
                        File f = ContentPaths.resolveInside(instanceDir, rel);
                        if (f != null) {
                            //noinspection ResultOfMethodCallIgnored
                            f.delete();
                        }
                    }
                }
                c.entries.remove(old);
                if (e.iconUrl == null) e.iconUrl = old.iconUrl;
                e.dependency = old.dependency && e.dependency;
            }
            c.entries.add(e);
        }
        c.write(instanceDir);
    }

    /** Modrinth project ids of a pack's mods (from their CDN URLs). */
    public static List<String> modrinthProjectsOf(Modpacks.Pack pack) {
        List<String> out = new ArrayList<>();
        for (Modpacks.PackFile pf : pack.files) {
            String id = ModrinthContent.projectIdFromCdnUrl(pf.url);
            if (id != null && !out.contains(id)) out.add(id);
        }
        return out;
    }
}
