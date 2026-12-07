package dev.craftxr.tools;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Properties;

/** CraftXR Menu settings of an instance: {@code config/craftxr-tools.properties} (the game dir is the working dir). */
final class Prefs {
    private static final File FILE = new File("config/craftxr-tools.properties");
    private static Prefs instance;
    private static final String WRIST_V2 = "wristPanelV2";

    boolean showCoords;
    boolean showDays;
    boolean wristPanel;
    int camMode, camSmooth = 1, camDist = 1;

    static synchronized Prefs get() {
        if (instance == null) {
            instance = new Prefs();
            Properties p = new Properties();
            if (FILE.isFile()) {
                try (InputStream in = new FileInputStream(FILE)) {
                    p.load(in);
                } catch (IOException e) {
                    CraftXRTools.log("could not read " + FILE + ": " + e);
                }
            }
            instance.showCoords = Boolean.parseBoolean(p.getProperty("showCoordinates", "false"));
            instance.showDays = Boolean.parseBoolean(p.getProperty("showDayCounter", "false"));
            instance.wristPanel = Boolean.parseBoolean(p.getProperty("wristPanel", "true"));
            instance.camMode = intOf(p, "cameraMode", FloatCam.FIXED);
            instance.camSmooth = intOf(p, "cameraSmoothing", 1);
            instance.camDist = intOf(p, "cameraDistance", 1);
            // Tools 2.3 rebuilt the wrist panel (strapped to the wrist, smaller): turn it back on once, since the
            // old one may have been switched off for being in the way (or by a mis-tap in the old crowded menu).
            if (!p.containsKey(WRIST_V2)) {
                instance.wristPanel = true;
                instance.save();
            }
        }
        return instance;
    }

    private static int intOf(Properties p, String key, int def) {
        try {
            return Integer.parseInt(p.getProperty(key, String.valueOf(def)).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    void setCam(int mode, int smooth, int dist) {
        camMode = mode;
        camSmooth = smooth;
        camDist = dist;
        save();
    }

    void setShowCoords(boolean v) {
        showCoords = v;
        save();
    }

    void setShowDays(boolean v) {
        showDays = v;
        save();
    }

    void setWristPanel(boolean v) {
        wristPanel = v;
        save();
    }

    private void save() {
        Properties p = new Properties();
        p.setProperty("showCoordinates", String.valueOf(showCoords));
        p.setProperty("showDayCounter", String.valueOf(showDays));
        p.setProperty("wristPanel", String.valueOf(wristPanel));
        p.setProperty(WRIST_V2, "true");
        p.setProperty("cameraMode", String.valueOf(camMode));
        p.setProperty("cameraSmoothing", String.valueOf(camSmooth));
        p.setProperty("cameraDistance", String.valueOf(camDist));
        File dir = FILE.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
        try (OutputStream out = new FileOutputStream(FILE)) {
            p.store(out, "CraftXR Menu");
        } catch (IOException e) {
            CraftXRTools.log("could not write " + FILE + ": " + e);
        }
    }
}
