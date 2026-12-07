package dev.craftxr.minecraft.launch;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * CraftXR Tools ({@code craftxr-tools.jar}, built from {@code android/toolsmod}): the F3 menu for Vivecraft's
 * radial menu. It is written against Minecraft 1.21.1's names, so it is kept in the mods folder of 1.21.1
 * instances only and removed from others (Fabric would refuse to start with it there). A player who renamed it
 * to {@code craftxr-tools.jar.disabled} keeps it off, and so does the launcher's "CraftXR mods" switch.
 */
public final class ToolsMod {
    public static final String FILE = "craftxr-tools.jar";
    public static final String MOD_ID = "craftxr_tools";
    public static final String MINECRAFT_VERSION = "1.21.1";

    public interface Source {
        InputStream open() throws IOException;
    }

    private ToolsMod() {}

    /** @return true if the mod is in place for this launch. */
    public static boolean sync(File gameDir, String minecraftVersion, boolean enabled, Source jar) throws IOException {
        File mods = new File(gameDir, "mods");
        File target = new File(mods, FILE);
        if (!enabled || !MINECRAFT_VERSION.equals(minecraftVersion)) {
            if (target.isFile() && !target.delete()) throw new IOException("Cannot remove " + target);
            return false;
        }
        if (new File(mods, FILE + ".disabled").exists()) {
            if (target.isFile() && !target.delete()) throw new IOException("Cannot remove " + target);
            return false;
        }
        if (!mods.isDirectory() && !mods.mkdirs()) throw new IOException("Cannot create " + mods);
        // Always rewrite (a few KB): an updated launcher brings an updated mod.
        File tmp = new File(mods, FILE + ".tmp");
        try (InputStream in = jar.open(); OutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw e;
        }
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return true;
    }
}
