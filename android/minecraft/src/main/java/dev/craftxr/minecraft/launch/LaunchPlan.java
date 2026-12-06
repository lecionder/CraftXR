package dev.craftxr.minecraft.launch;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** What {@link LaunchPlanner} produced: everything needed to start the game's JVM. */
public final class LaunchPlan {
    public String versionId;        // e.g. fabric-loader-0.16.10-1.21.1
    public String minecraftVersion; // e.g. 1.21.1
    public String mainClass;
    public String lwjglVersion;
    public final List<File> classpath = new ArrayList<>();
    public final List<String> jvmArgs = new ArrayList<>();
    /** Contains the access token: never log this list, use {@link #redactedGameArgs()}. */
    public final List<String> gameArgs = new ArrayList<>();
    /** Files the launch needs that are not on disk (an incomplete or damaged install). */
    public final List<File> missing = new ArrayList<>();
    final List<String> secrets = new ArrayList<>();

    /** Game arguments safe for logs: secret values replaced. */
    public List<String> redactedGameArgs() {
        List<String> out = new ArrayList<>(gameArgs.size());
        for (String a : gameArgs) out.add(secrets.contains(a) ? "<redacted>" : a);
        return out;
    }

    @Override
    public String toString() {
        return "LaunchPlan{" + versionId + ", main=" + mainClass + ", " + classpath.size() + " classpath entries, lwjgl="
                + lwjglVersion + ", missing=" + missing.size() + ", game=" + redactedGameArgs() + "}";
    }
}
