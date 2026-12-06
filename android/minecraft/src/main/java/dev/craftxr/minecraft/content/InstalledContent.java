package dev.craftxr.minecraft.content;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * What the player added to an instance through the content browser ({@code .craftxr-content.json} in the
 * instance folder). CraftXR's own mods (Vivecraft, Sodium) are tracked separately by the install marker.
 */
public final class InstalledContent {
    public static final String FILE = ".craftxr-content.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final class Entry {
        public String source;
        public String projectId;
        public String versionId;
        public String title;
        public ContentType type;
        /** Paths relative to the instance folder. */
        public List<String> files = new ArrayList<>();
        /** Installed only because another entry requires it. */
        public boolean dependency;
        public long installedAt;
        /** Project icon (https), "" when the project has none, null when not looked up yet. */
        public String iconUrl;
    }

    /** Set when the instance was created from a modpack. */
    public static final class Modpack {
        public String source;
        public String projectId;
        public String versionId;
        public String title;
        public String versionName;
        /** Modrinth project ids the pack ships (CraftXR does not add its own copy of those). */
        public List<String> modrinthProjects = new ArrayList<>();
    }

    public List<Entry> entries = new ArrayList<>();
    public Modpack modpack;

    public static InstalledContent read(File instanceDir) {
        File f = new File(instanceDir, FILE);
        if (!f.isFile()) return new InstalledContent();
        try {
            InstalledContent c = GSON.fromJson(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), InstalledContent.class);
            if (c == null) return new InstalledContent();
            if (c.entries == null) c.entries = new ArrayList<>();
            return c;
        } catch (IOException | RuntimeException e) {
            return new InstalledContent();
        }
    }

    public void write(File instanceDir) throws IOException {
        if (!instanceDir.isDirectory() && !instanceDir.mkdirs()) throw new IOException("Cannot create " + instanceDir);
        File tmp = new File(instanceDir, FILE + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(GSON.toJson(this).getBytes(StandardCharsets.UTF_8));
        }
        File f = new File(instanceDir, FILE);
        if (!tmp.renameTo(f)) {
            Files.copy(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    public Entry find(String source, String projectId) {
        for (Entry e : entries) if (e.source.equals(source) && e.projectId.equals(projectId)) return e;
        return null;
    }

    /** Modrinth project ids present in the instance (browser entries and the modpack's mods). */
    public Set<String> modrinthProjects() {
        Set<String> out = new HashSet<>();
        for (Entry e : entries) if (ModrinthContent.ID.equals(e.source)) out.add(e.projectId);
        if (modpack != null && modpack.modrinthProjects != null) out.addAll(modpack.modrinthProjects);
        return out;
    }

    /**
     * Looks up icons of entries that have none recorded (installs from before icons were kept, dependencies) and
     * saves them. Failures are ignored: icons are cosmetic. @return true if anything was saved
     */
    public static boolean fillIcons(File instanceDir, List<ContentSource> sources) {
        InstalledContent c = read(instanceDir);
        boolean changed = false;
        for (ContentSource src : sources) {
            if (!src.available()) continue;
            List<String> missing = new ArrayList<>();
            for (Entry e : c.entries) if (e.iconUrl == null && src.id().equals(e.source)) missing.add(e.projectId);
            if (missing.isEmpty()) continue;
            java.util.Map<String, String> icons;
            try {
                icons = src.iconUrls(missing);
            } catch (IOException | RuntimeException ex) {
                continue;
            }
            for (Entry e : c.entries) {
                String icon = src.id().equals(e.source) ? icons.get(e.projectId) : null;
                if (e.iconUrl == null && icon != null) {
                    e.iconUrl = icon;
                    changed = true;
                }
            }
        }
        if (changed) {
            try {
                c.write(instanceDir);
            } catch (IOException ex) {
                return false;
            }
        }
        return changed;
    }

    /** Short summary for the instance list, e.g. "Pack · 3 mods · 1 resource pack"; empty when nothing was added. */
    public String summary() {
        int mods = 0, packs = 0;
        for (Entry e : entries) {
            if (e.type == ContentType.MOD) mods++;
            else if (e.type == ContentType.RESOURCE_PACK) packs++;
        }
        StringBuilder sb = new StringBuilder();
        if (modpack != null && modpack.title != null) sb.append(modpack.title);
        if (mods > 0) sb.append(sb.length() > 0 ? " · " : "").append(mods).append(mods == 1 ? " mod" : " mods");
        if (packs > 0) sb.append(sb.length() > 0 ? " · " : "").append(packs).append(packs == 1 ? " resource pack" : " resource packs");
        return sb.toString();
    }

    /**
     * Removes the entry and deletes its files (only inside the instance's mods/ and resourcepacks/ folders).
     * Dependencies nothing else needs are kept; the player can remove them separately.
     */
    public boolean remove(File instanceDir, String source, String projectId) {
        for (Iterator<Entry> it = entries.iterator(); it.hasNext(); ) {
            Entry e = it.next();
            if (!e.source.equals(source) || !e.projectId.equals(projectId)) continue;
            for (String rel : e.files) {
                File f = ContentPaths.resolveInside(instanceDir, rel);
                if (f != null && ContentPaths.isRemovable(rel) && f.isFile()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
            it.remove();
            return true;
        }
        return false;
    }
}
