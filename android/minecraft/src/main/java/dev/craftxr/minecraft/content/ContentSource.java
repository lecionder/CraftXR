package dev.craftxr.minecraft.content;

import java.io.IOException;
import java.util.List;

/** A place to find mods, modpacks and resource packs (Modrinth, CurseForge). */
public interface ContentSource {
    String id();

    String displayName();

    /** False when the source cannot be used (e.g. no CurseForge API key in this build). */
    boolean available();

    /**
     * Projects of {@code type} for Fabric on {@code mcVersion} (modpacks: on any of {@code modpackVersions}),
     * most popular first.
     */
    List<ContentProject> search(ContentType type, String query, String mcVersion, List<String> modpackVersions,
                                int offset, int limit) throws IOException;

    /**
     * The newest file of the project for {@code mcVersion} (releases preferred); modpacks: newest whose
     * game version is in {@code modpackVersions}. Null if none.
     */
    ContentFile latestFile(String projectId, ContentType type, String mcVersion, List<String> modpackVersions) throws IOException;

    /**
     * Icon URLs of projects (one request per batch). Projects without an icon map to "" so callers can tell
     * "checked, none" from "not checked"; unknown projects are left out.
     */
    java.util.Map<String, String> iconUrls(List<String> projectIds) throws IOException;

    /** A specific file (modpack manifests list files by id). */
    ContentFile file(String projectId, String fileId) throws IOException;
}
