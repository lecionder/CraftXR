package dev.craftxr.tools;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Puts "CraftXR Menu" into Vivecraft's radial menu once per instance, so the F3 menu is there without a trip
 * through Vivecraft's settings. After that the player's radial layout is never touched again (the marker file
 * remembers it), even if they move or remove the entry.
 *
 * <p>Where it goes: the first empty slot of the main ring; else the handheld-camera slot if it still holds
 * Vivecraft's default (the default ring has no empty slot); else the first empty slot of the alternate ring.
 */
final class RadialSlot {
    static final String MARKER = "config/craftxr-tools-radial.txt"; // relative to the game dir (the working dir)
    private static final String CAMERA = "vivecraft.key.toggleHandheldCam";
    private static final int CAMERA_SLOT = 4;
    /** Vivecraft creates its settings after the first ticks; give up quietly after about a minute. */
    private static final int MAX_TRIES = 1200;

    private static boolean done;
    private static int tries;

    private RadialSlot() {}

    static void tick() {
        if (done) return;
        if (++tries > MAX_TRIES) {
            done = true;
            return;
        }
        boolean placedBefore = new File(MARKER).exists();
        try {
            Class<?> holder = Class.forName("org.vivecraft.client_vr.ClientDataHolderVR");
            Object dh = holder.getMethod("getInstance").invoke(null);
            Object settings = dh == null ? null : holder.getField("vrSettings").get(dh);
            if (settings == null) return; // not ready yet
            String[] main = (String[]) settings.getClass().getField("vrRadialItems").get(settings);
            String[] alt = (String[]) settings.getClass().getField("vrRadialItemsAlt").get(settings);
            int buttons = settings.getClass().getField("vrRadialButtons").getInt(settings);
            // Version 1 was called "CraftXR F3": keep the player's slot, under the new name.
            boolean renamed = rename(main, CraftXRTools.OLD_KEY_NAME, CraftXRTools.KEY_NAME)
                    | rename(alt, CraftXRTools.OLD_KEY_NAME, CraftXRTools.KEY_NAME);
            String where = placedBefore ? null : place(main, alt, buttons, CraftXRTools.KEY_NAME);
            if (renamed || where != null) {
                settings.getClass().getMethod("saveOptions").invoke(settings);
                CraftXRTools.log("Vivecraft's radial menu: " + (renamed ? "renamed to " + CraftXRTools.KEY_NAME : "added at " + where));
            }
            done = true;
            if (!placedBefore) writeMarker(where);
        } catch (ClassNotFoundException e) {
            done = true; // no Vivecraft
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            done = true;
            CraftXRTools.log("could not add to the radial menu: " + e);
        }
    }

    /** @return the slot used ("main 4", "alt 0"), or null if the key was already there or nothing was free. */
    static String place(String[] main, String[] alt, int buttons, String key) {
        if (indexOf(main, key) >= 0 || indexOf(alt, key) >= 0) return null;
        int n = Math.min(buttons, main.length);
        for (int i = 0; i < n; i++) {
            if (main[i] == null || main[i].isEmpty()) {
                main[i] = key;
                return "main " + i;
            }
        }
        if (CAMERA_SLOT < n && CAMERA.equals(main[CAMERA_SLOT])) {
            main[CAMERA_SLOT] = key;
            return "main " + CAMERA_SLOT + " (was the handheld camera)";
        }
        for (int i = 0; i < Math.min(buttons, alt.length); i++) {
            if (alt[i] == null || alt[i].isEmpty()) {
                alt[i] = key;
                return "alt " + i;
            }
        }
        return null;
    }

    static boolean rename(String[] a, String from, String to) {
        boolean changed = false;
        for (int i = 0; i < a.length; i++) {
            if (from.equals(a[i])) {
                a[i] = to;
                changed = true;
            }
        }
        return changed;
    }

    private static int indexOf(String[] a, String key) {
        for (int i = 0; i < a.length; i++) {
            if (key.equals(a[i])) return i;
        }
        return -1;
    }

    private static void writeMarker(String where) {
        File f = new File(MARKER);
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(("CraftXR Tools checked Vivecraft's radial menu once: " + (where == null ? "no change" : where)
                    + "\nDelete this file to let it check again.\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            CraftXRTools.log("could not write " + f + ": " + e);
        }
    }
}
