package dev.craftxr.minecraft;

import dev.craftxr.core.CraftXRPaths;

import java.io.File;

import dev.craftxr.core.runtime.JavaRuntime;
import dev.craftxr.core.runtime.JavaRuntimes;
import dev.craftxr.core.runtime.RuntimeInstaller;

/**
 * What is installed for a Minecraft version. Inspects the directory layout; M3 adds hash
 * verification of libraries/assets and the Fabric/Vivecraft mod set.
 */
public final class InstallState {
    public enum Status { NOT_INSTALLED, METADATA, PARTIAL, INSTALLED }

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
        Status s;
        if (json.isFile() && jar.isFile() && new File(versionDir, ".craftxr-complete").isFile()) s = Status.INSTALLED;
        else if (json.isFile() && jar.isFile()) s = Status.PARTIAL;
        else if (json.isFile()) s = Status.METADATA;
        else if (versionDir.isDirectory()) s = Status.PARTIAL;
        else s = Status.NOT_INSTALLED;
        int java = SupportedVersions.requiredJava(version);
        JavaRuntime rt = JavaRuntimes.forRequirement(java);
        boolean jre = rt != null && new RuntimeInstaller(paths.runtimesDir()).isInstalled(rt);
        return new InstallState(version, s, jre);
    }

    public String describe() {
        switch (status) {
            case INSTALLED: return "Installed";
            case METADATA: return "Metadata ready";
            case PARTIAL: return "Incomplete";
            default: return "Not installed";
        }
    }
}
