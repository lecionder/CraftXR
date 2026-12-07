package dev.craftxr.minecraft;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Backups of singleplayer worlds, as zips in the instance's {@code backups/} folder — the same place and layout as
 * Minecraft's own "Make Backup" ({@code <date>_<world folder>.zip} holding {@code <world folder>/...}). CraftXR's
 * automatic backups are named {@code <date>_auto_<world folder>.zip} and only the newest few are kept.
 * Pure Java, unit-tested.
 */
public final class WorldBackups {
    public static final String DIR = "backups";
    private static final String AUTO = "auto_";
    private static final String DATE = "yyyy-MM-dd_HH-mm-ss";

    public static final class Backup {
        public final File file;
        public final String world;
        public final long time;
        public final boolean auto;

        Backup(File file, String world, long time, boolean auto) {
            this.file = file;
            this.world = world;
            this.time = time;
            this.auto = auto;
        }

        public long size() {
            return file.length();
        }
    }

    private WorldBackups() {}

    public static File dir(File instanceDir) {
        return new File(instanceDir, DIR);
    }

    /** Zips {@code saves/<world>} (without Minecraft's session.lock). Written to a temp file first. */
    public static Backup create(File instanceDir, String world, boolean auto, long now) throws IOException {
        File src = new File(instanceDir, "saves/" + world);
        if (!new File(src, "level.dat").isFile()) throw new IOException("No world " + world);
        File out = dir(instanceDir);
        if (!out.isDirectory() && !out.mkdirs()) throw new IOException("Cannot create " + out);
        String stamp = new SimpleDateFormat(DATE, Locale.ROOT).format(new Date(now));
        File target = new File(out, stamp + "_" + (auto ? AUTO : "") + world + ".zip");
        for (int n = 2; target.exists(); n++) {
            target = new File(out, stamp + "_" + (auto ? AUTO : "") + world + " (" + n + ").zip");
        }
        File tmp = new File(out, target.getName() + ".part");
        try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
            z.setLevel(java.util.zip.Deflater.BEST_SPEED); // region files are compressed already; speed matters more
            add(z, src, world + "/");
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw e;
        }
        if (!tmp.renameTo(target)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("Cannot write " + target);
        }
        return parse(target, world);
    }

    private static void add(ZipOutputStream z, File dir, String prefix) throws IOException {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        java.util.Arrays.sort(kids);
        z.putNextEntry(new ZipEntry(prefix));
        z.closeEntry();
        byte[] buf = new byte[65536];
        for (File f : kids) {
            if (f.isDirectory()) {
                add(z, f, prefix + f.getName() + "/");
            } else if (!f.getName().equals("session.lock")) {
                z.putNextEntry(new ZipEntry(prefix + f.getName()));
                try (InputStream in = new FileInputStream(f)) {
                    for (int n; (n = in.read(buf)) > 0; ) z.write(buf, 0, n);
                }
                z.closeEntry();
            }
        }
    }

    /** Backups of one world (null: all worlds), newest first. */
    public static List<Backup> list(File instanceDir, String world) {
        List<Backup> out = new ArrayList<>();
        File[] files = dir(instanceDir).listFiles((d, n) -> n.endsWith(".zip"));
        if (files == null) return out;
        for (File f : files) {
            Backup b = parse(f, null);
            if (b != null && (world == null || world.equals(b.world))) out.add(b);
        }
        out.sort((a, b) -> Long.compare(b.time, a.time));
        return out;
    }

    static Backup parse(File f, String knownWorld) {
        String n = f.getName();
        if (!n.endsWith(".zip") || n.length() < DATE.length() + 6 || n.charAt(DATE.length()) != '_') return null;
        long time;
        try {
            SimpleDateFormat fmt = new SimpleDateFormat(DATE, Locale.ROOT);
            fmt.setLenient(false);
            time = fmt.parse(n.substring(0, DATE.length())).getTime();
        } catch (ParseException e) {
            return null;
        }
        String rest = n.substring(DATE.length() + 1, n.length() - 4);
        boolean auto = rest.startsWith(AUTO);
        if (auto) rest = rest.substring(AUTO.length());
        rest = rest.replaceFirst(" \\(\\d+\\)$", "");
        return new Backup(f, knownWorld != null ? knownWorld : rest, time, auto);
    }

    /** Deletes the oldest automatic backups of a world beyond {@code keep}. */
    public static void prune(File instanceDir, String world, int keep) {
        int seen = 0;
        for (Backup b : list(instanceDir, world)) {
            if (!b.auto) continue;
            //noinspection ResultOfMethodCallIgnored
            if (++seen > keep) b.file.delete();
        }
    }

    /**
     * Before a session: one automatic backup of every world changed since its newest backup (so the backup holds
     * how the player left it), keeping {@code keep} automatic backups per world. Runs while the game boots: a copy
     * of a world that changed while it was being written is deleted again (it may mix two states).
     * @return the worlds backed up
     */
    public static List<String> autoBackup(File instanceDir, int keep, long now) throws IOException {
        List<String> done = new ArrayList<>();
        File[] worlds = new File(instanceDir, "saves").listFiles(File::isDirectory);
        if (worlds == null) return done;
        for (File w : worlds) {
            File level = new File(w, "level.dat");
            if (!level.isFile()) continue;
            List<Backup> have = list(instanceDir, w.getName());
            long changed = newest(w);
            if (!have.isEmpty() && have.get(0).time >= changed - 1000) continue;
            Backup b = create(instanceDir, w.getName(), true, now);
            if (newest(w) != changed) {
                // The game wrote to the world while it was being copied: the copy may mix two states, drop it.
                //noinspection ResultOfMethodCallIgnored
                b.file.delete();
                continue;
            }
            prune(instanceDir, w.getName(), keep);
            done.add(w.getName());
        }
        return done;
    }

    private static long newest(File dir) {
        long t = dir.lastModified();
        File[] kids = dir.listFiles();
        if (kids != null) for (File f : kids) {
            if (f.getName().equals("session.lock")) continue;
            t = Math.max(t, f.isDirectory() ? newest(f) : f.lastModified());
        }
        return t;
    }

    /**
     * Puts a backup back as {@code saves/<world>}. The world as it is now is backed up first (automatic), then
     * replaced. Zip entries outside the world folder are refused.
     */
    public static void restore(File instanceDir, Backup b, long now) throws IOException {
        File saves = new File(instanceDir, "saves");
        File current = new File(saves, b.world);
        File staging = new File(saves, "." + b.world + ".restoring");
        deleteTree(staging);
        if (!staging.mkdirs()) throw new IOException("Cannot create " + staging);
        String root = b.world + "/";
        boolean any = false;
        try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(new FileInputStream(b.file)))) {
            byte[] buf = new byte[65536];
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                String name = e.getName().replace('\\', '/');
                if (!name.startsWith(root) || name.contains("../") || name.startsWith("/")) {
                    throw new IOException("Unexpected file in backup: " + e.getName());
                }
                File out = new File(staging, name.substring(root.length()));
                if (!out.getCanonicalPath().startsWith(staging.getCanonicalPath())) throw new IOException("Bad path " + name);
                if (e.isDirectory()) {
                    if (!out.isDirectory() && !out.mkdirs()) throw new IOException("Cannot create " + out);
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
                try (OutputStream o = new FileOutputStream(out)) {
                    for (int n; (n = z.read(buf)) > 0; ) o.write(buf, 0, n);
                }
                any = true;
            }
        } catch (IOException e) {
            deleteTree(staging);
            throw e;
        }
        if (!any || !new File(staging, "level.dat").isFile()) {
            deleteTree(staging);
            throw new IOException("The backup has no level.dat");
        }
        if (new File(current, "level.dat").isFile()) create(instanceDir, b.world, true, now);
        deleteTree(current);
        if (!staging.renameTo(current)) throw new IOException("Cannot restore " + b.world);
    }

    public static void deleteTree(File f) throws IOException {
        if (!f.exists()) return;
        if (f.isDirectory() && !Files.isSymbolicLink(f.toPath())) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteTree(k);
        }
        if (!f.delete()) throw new IOException("Cannot delete " + f);
    }
}
