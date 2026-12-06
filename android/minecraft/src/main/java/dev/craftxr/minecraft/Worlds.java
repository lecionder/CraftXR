package dev.craftxr.minecraft;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Singleplayer worlds of an instance ({@code saves/<folder>/level.dat}), most recently played first. */
public final class Worlds {
    private Worlds() {}

    public static final class World {
        public final String folder;
        public final long lastPlayed;
        /** Minecraft's 64x64 world thumbnail, or null. */
        public final File icon;

        World(String folder, long lastPlayed, File icon) {
            this.folder = folder;
            this.lastPlayed = lastPlayed;
            this.icon = icon;
        }
    }

    public static List<World> list(File instanceDir) {
        List<World> out = new ArrayList<>();
        File[] dirs = new File(instanceDir, "saves").listFiles(File::isDirectory);
        if (dirs == null) return out;
        for (File d : dirs) {
            File level = new File(d, "level.dat");
            if (!level.isFile()) continue;
            File icon = new File(d, "icon.png");
            out.add(new World(d.getName(), level.lastModified(), icon.isFile() ? icon : null));
        }
        Collections.sort(out, (a, b) -> Long.compare(b.lastPlayed, a.lastPlayed));
        return out;
    }

    /** "just now", "5 min ago", "3 h ago", "2 days ago". */
    public static String ago(long then, long now) {
        long s = Math.max(0, (now - then) / 1000);
        if (s < 60) return "just now";
        if (s < 3600) return (s / 60) + " min ago";
        if (s < 86400) return (s / 3600) + " h ago";
        long d = s / 86400;
        return d == 1 ? "yesterday" : d + " days ago";
    }
}
