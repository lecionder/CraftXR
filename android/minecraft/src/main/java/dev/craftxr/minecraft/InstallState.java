package dev.craftxr.minecraft;

import dev.craftxr.core.CraftXRPaths;

import java.io.File;

/**
 * What is installed for a Minecraft version. M1 only inspects the directory layout;
 * M3 adds hash verification of libraries/assets and the Fabric/Vivecraft mod set.
 */
public final class InstallState {
    public enum Status { NOT_INSTALLED, PARTIAL, INSTALLED }

    public final String version;
    public final Status status;
    public final boolean javaRuntimePresent;

    private InstallState(String version, Status status, boolean javaRuntimePresent) {
        this.version = version;
        this.status = status;
        this.javaRuntimePresent = javaRuntimePresent;
    }

    public static InstallState inspect(CraftXRPaths paths, String version) {
        File versionDir = new File(paths.minecraftHome(), "versions/" + version);
        File json = new File(versionDir, version + ".json");
        File jar = new File(versionDir, version + ".jar");
        Status s = json.isFile() && jar.isFile() ? Status.INSTALLED
                : versionDir.isDirectory() ? Status.PARTIAL : Status.NOT_INSTALLED;
        int java = SupportedVersions.requiredJava(version);
        boolean jre = new File(paths.runtimesDir(), "jre-" + java + "/release").isFile();
        return new InstallState(version, s, jre);
    }
}
