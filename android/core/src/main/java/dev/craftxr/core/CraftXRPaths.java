package dev.craftxr.core;

import java.io.File;

/**
 * On-device directory layout. Everything lives in app-private storage so no
 * storage permission is needed and uninstall cleans up.
 *
 * <pre>
 * filesDir/                      (internal, exec-capable: native libs & JRE must live here)
 *   runtimes/jre-21/             Java runtime for Minecraft 1.20.5+
 *   runtimes/jre-17/             Java runtime for 1.18 - 1.20.4
 * externalFilesDir/              (large, user-visible via MTP)
 *   config/launcher.json
 *   logs/latest.log
 *   crashes/
 *   minecraft/                   shared assets, libraries, versions
 *   instances/&lt;name&gt;/          per-instance game dir (mods, saves, options.txt)
 * </pre>
 */
public final class CraftXRPaths {
    public final File internal;
    public final File external;

    public CraftXRPaths(File filesDir, File externalFilesDir) {
        this.internal = filesDir;
        this.external = externalFilesDir != null ? externalFilesDir : filesDir;
    }

    public File configFile() { return new File(external, "config/launcher.json"); }
    public File logDir() { return new File(external, "logs"); }
    public File crashDir() { return new File(external, "crashes"); }
    public File minecraftHome() { return new File(external, "minecraft"); }
    public File instancesDir() { return new File(external, "instances"); }
    public File instanceDir(String name) { return new File(instancesDir(), name); }
    public File runtimesDir() { return new File(internal, "runtimes"); }
    public File cacheDir() { return new File(external, "cache"); }
    public File cacheFile(String name) { return new File(cacheDir(), name); }
    /** Result of the last JVM self-test run in the game process (M4). */
    public File jvmProbeResult() { return new File(external, "logs/game/jvm-probe.json"); }
    /** How the last game session ended (exit code, error), read by the launcher on resume. */
    public File gameResult() { return new File(external, "logs/game/last-session.json"); }
    public File instancesIndex() { return new File(external, "config/instances.json"); }
}
