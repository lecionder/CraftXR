package dev.craftxr.minecraft.content;

import java.util.ArrayList;
import java.util.List;

/** A downloadable file of a project version, plus the projects it requires. */
public final class ContentFile {
    public String source;
    public String projectId;
    public String versionId;
    public String versionName;
    public String fileName;
    /** Null when the author does not allow third-party downloads (CurseForge). */
    public String url;
    /** Null when the source publishes none. */
    public String sha1;
    public long size = -1;
    /** Minecraft versions this file is for (modpacks: pick a supported one). */
    public final List<String> gameVersions = new ArrayList<>();
    public final List<String> requiredProjects = new ArrayList<>();
    /** Projects the author marked as not working together with this file. */
    public final List<String> incompatibleProjects = new ArrayList<>();
}
