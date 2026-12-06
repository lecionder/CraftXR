package dev.craftxr.minecraft.content;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import dev.craftxr.minecraft.FakeTransport;

public class ContentTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final String MR = "https://mr.test/v2";

    private static String version(String project, String id, String file, String type, String... requiredDeps) {
        StringBuilder deps = new StringBuilder();
        for (String d : requiredDeps) {
            if (deps.length() > 0) deps.append(',');
            deps.append("{\"project_id\":\"").append(d).append("\",\"dependency_type\":\"required\"}");
        }
        return "{\"id\":\"" + id + "\",\"project_id\":\"" + project + "\",\"version_number\":\"1.0\",\"version_type\":\"" + type + "\","
                + "\"game_versions\":[\"1.21.1\"],\"dependencies\":[" + deps + "],"
                + "\"files\":[{\"primary\":true,\"filename\":\"" + file + "\",\"url\":\"https://cdn.modrinth.com/data/" + project
                + "/versions/" + id + "/" + file + "\",\"size\":10,\"hashes\":{\"sha1\":\"aa\"}}]}";
    }

    @Test
    public void modrinthSearchFiltersByTypeVersionAndFabric() throws Exception {
        FakeTransport http = new FakeTransport().on(MR + "/search", 200,
                "{\"hits\":[{\"project_id\":\"P1\",\"slug\":\"lithium\",\"title\":\"Lithium\",\"author\":\"x\",\"downloads\":5}]}");
        List<ContentProject> hits = new ModrinthContent(http, MR).search(ContentType.MOD, "lith", "1.21.1",
                Collections.<String>emptyList(), 0, 20);
        assertEquals(1, hits.size());
        assertEquals("Lithium", hits.get(0).title);
        String url = java.net.URLDecoder.decode(http.calls.get(0).url, "UTF-8");
        assertTrue(url, url.contains("project_type:mod"));
        assertTrue(url, url.contains("categories:fabric"));
        assertTrue(url, url.contains("versions:1.21.1"));
    }

    @Test
    public void addResolvesRequiredDependenciesButNotManagedOnes() throws Exception {
        FakeTransport http = new FakeTransport()
                .on(MR + "/project/A/version", 200, "[" + version("A", "va", "a.jar", "release", "B", "SODIUM") + "]")
                .on(MR + "/project/B/version", 200, "[" + version("B", "vb", "b.jar", "release") + "]");
        File inst = tmp.newFolder("inst");
        ContentProject p = new ContentProject();
        p.id = "A";
        p.title = "Mod A";
        p.type = ContentType.MOD;
        ContentInstaller.Plan plan = ContentInstaller.planAdd(new ModrinthContent(http, MR), p, inst, "1.21.1",
                new HashSet<>(Collections.singletonList("SODIUM")));
        assertEquals(2, plan.tasks.size());
        assertEquals(new File(inst, "mods/a.jar"), plan.tasks.get(0).dest);
        assertEquals("aa", plan.tasks.get(0).sha1);
        assertEquals(0, http.count(MR + "/project/SODIUM"));
        assertTrue(plan.entries.get(1).dependency);

        ContentInstaller.commit(inst, plan);
        InstalledContent c = InstalledContent.read(inst);
        assertNotNull(c.find("modrinth", "A"));
        assertTrue(c.modrinthProjects().contains("B"));
    }

    @Test
    public void managedProjectCannotBeAddedTwice() throws Exception {
        ContentProject p = new ContentProject();
        p.id = "AANobbMI";
        p.slug = "sodium";
        p.title = "Sodium";
        p.type = ContentType.MOD;
        try {
            ContentInstaller.planAdd(new ModrinthContent(new FakeTransport(), MR), p, tmp.newFolder("i"), "1.21.1",
                    new HashSet<>(Collections.singletonList("sodium")));
            fail();
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("VR setup"));
        }
    }

    @Test
    public void resourcePacksGoToResourcepacksAndRemoveDeletesThem() throws Exception {
        FakeTransport http = new FakeTransport()
                .on(MR + "/project/R/version", 200, "[" + version("R", "vr", "pack.zip", "release") + "]");
        File inst = tmp.newFolder("inst");
        ContentProject p = new ContentProject();
        p.id = "R";
        p.title = "Pack";
        p.type = ContentType.RESOURCE_PACK;
        ContentInstaller.Plan plan = ContentInstaller.planAdd(new ModrinthContent(http, MR), p, inst, "1.21.1", Collections.<String>emptySet());
        assertEquals(new File(inst, "resourcepacks/pack.zip"), plan.tasks.get(0).dest);
        assertTrue(java.net.URLDecoder.decode(http.calls.get(0).url, "UTF-8").contains("[\"minecraft\"]"));
        ContentInstaller.commit(inst, plan);
        File f = new File(inst, "resourcepacks/pack.zip");
        assertTrue(f.getParentFile().mkdirs());
        Files.write(f.toPath(), new byte[]{1});
        InstalledContent c = InstalledContent.read(inst);
        assertTrue(c.remove(inst, "modrinth", "R"));
        assertFalse(f.exists());
    }

    @Test
    public void curseForgeWebsiteOnlyFilesAreNotDownloaded() throws Exception {
        String cf = "https://cf.test/v1";
        FakeTransport http = new FakeTransport().on(cf + "/mods/42/files", 200,
                "{\"data\":[{\"id\":7,\"modId\":42,\"displayName\":\"X 1\",\"fileName\":\"x.jar\",\"downloadUrl\":null,"
                        + "\"releaseType\":1,\"fileDate\":\"2026-01-01T00:00:00Z\",\"gameVersions\":[\"1.21.1\",\"Fabric\"],"
                        + "\"hashes\":[{\"value\":\"BB\",\"algo\":1}],\"dependencies\":[]}]}");
        CurseForgeContent src = new CurseForgeContent(http, "key", cf);
        ContentProject p = new ContentProject();
        p.id = "42";
        p.title = "X";
        p.type = ContentType.MOD;
        ContentInstaller.Plan plan = ContentInstaller.planAdd(src, p, tmp.newFolder("i"), "1.21.1", Collections.<String>emptySet());
        assertTrue(plan.tasks.isEmpty());
        assertEquals(Collections.singletonList("X"), plan.unavailable);
        assertEquals("key", http.calls.get(0).headers.get("x-api-key"));
        assertFalse(new CurseForgeContent(http, "", cf).available());
    }

    @Test
    public void pathsMustStayInsideTheInstance() throws Exception {
        File root = tmp.newFolder("root");
        assertNotNull(ContentPaths.resolveInside(root, "mods/a.jar"));
        assertNull(ContentPaths.resolveInside(root, "../evil.jar"));
        assertNull(ContentPaths.resolveInside(root, "mods/../../evil.jar"));
        assertNull(ContentPaths.resolveInside(root, "/etc/passwd"));
        assertNull(ContentPaths.resolveInside(root, "C:/x"));
        assertTrue(ContentInstaller.allowedMrpackUrl("https://cdn.modrinth.com/data/x/versions/y/z.jar"));
        assertFalse(ContentInstaller.allowedMrpackUrl("http://cdn.modrinth.com/data/x.jar"));
        assertFalse(ContentInstaller.allowedMrpackUrl("https://evil.example/x.jar"));
    }

    @Test
    public void mrpackIsReadAndOverridesExtractedSafely() throws Exception {
        File pack = tmp.newFile("p.mrpack");
        String index = "{\"formatVersion\":1,\"game\":\"minecraft\",\"versionId\":\"2.0\",\"name\":\"Pack\","
                + "\"dependencies\":{\"minecraft\":\"1.21.1\",\"fabric-loader\":\"0.16.0\"},\"files\":["
                + "{\"path\":\"mods/a.jar\",\"hashes\":{\"sha1\":\"cc\"},\"fileSize\":3,\"downloads\":[\"https://cdn.modrinth.com/data/PA/versions/V/a.jar\"]},"
                + "{\"path\":\"mods/server.jar\",\"env\":{\"client\":\"unsupported\",\"server\":\"required\"},\"downloads\":[\"https://cdn.modrinth.com/data/PS/versions/V/s.jar\"]},"
                + "{\"path\":\"../escape.jar\",\"downloads\":[\"https://cdn.modrinth.com/data/PE/versions/V/e.jar\"]},"
                + "{\"path\":\"mods/b.jar\",\"downloads\":[\"https://evil.example/b.jar\"]}]}";
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(pack))) {
            put(z, "modrinth.index.json", index);
            put(z, "overrides/config/a.json", "{}");
            put(z, "overrides/../../evil.txt", "x");
            put(z, "client-overrides/options.txt", "o");
        }
        Modpacks.Pack p = Modpacks.read(pack);
        assertEquals("1.21.1", p.minecraftVersion);
        assertEquals("fabric", p.loader);
        assertEquals(3, p.files.size()); // server-only file dropped
        File inst = tmp.newFolder("inst");
        ContentInstaller.Plan plan = ContentInstaller.planModpackFiles(p, inst, null);
        assertEquals(1, plan.tasks.size());
        assertEquals(Arrays.asList("../escape.jar", "mods/b.jar"), plan.unavailable);
        assertEquals(Collections.singletonList("PA"), ContentInstaller.modrinthProjectsOf(p).subList(0, 1));
        assertEquals(2, Modpacks.extractOverrides(pack, p, inst));
        assertTrue(new File(inst, "config/a.json").isFile());
        assertTrue(new File(inst, "options.txt").isFile());
        assertFalse(new File(tmp.getRoot(), "evil.txt").exists());
    }

    @Test
    public void curseForgeManifestIsRead() throws Exception {
        Modpacks.Pack p = Modpacks.readCurseForge("{\"minecraft\":{\"version\":\"1.20.1\",\"modLoaders\":[{\"id\":\"fabric-0.15.0\",\"primary\":true}]},"
                + "\"name\":\"CF\",\"version\":\"1\",\"files\":[{\"projectID\":1,\"fileID\":2,\"required\":true}],\"overrides\":\"ov\"}");
        assertEquals("fabric", p.loader);
        assertEquals("0.15.0", p.loaderVersion);
        assertEquals("1", p.files.get(0).cfProjectId);
        assertEquals(Collections.singletonList("ov/"), p.overrides);
    }

    @Test
    public void updatesReplaceOlderFilesAndSkipCurrentOnes() throws Exception {
        File inst = tmp.newFolder("inst");
        FakeTransport v1 = new FakeTransport()
                .on(MR + "/project/A/version", 200, "[" + version("A", "va1", "a-1.jar", "release") + "]")
                .on(MR + "/project/B/version", 200, "[" + version("B", "vb1", "b-1.jar", "release") + "]");
        for (String id : new String[]{"A", "B"}) {
            ContentProject p = new ContentProject();
            p.id = id;
            p.title = "Mod " + id;
            p.type = ContentType.MOD;
            ContentInstaller.commit(inst, ContentInstaller.planAdd(new ModrinthContent(v1, MR), p, inst, "1.21.1",
                    Collections.<String>emptySet()));
        }
        File oldA = new File(inst, "mods/a-1.jar");
        assertTrue(oldA.getParentFile().mkdirs());
        Files.write(oldA.toPath(), new byte[]{1});

        FakeTransport v2 = new FakeTransport()
                .on(MR + "/project/A/version", 200, "[" + version("A", "va2", "a-2.jar", "release") + "]")
                .on(MR + "/project/B/version", 200, "[" + version("B", "vb1", "b-1.jar", "release") + "]");
        ContentInstaller.Plan plan = ContentUpdates.plan(
                Collections.<ContentSource>singletonList(new ModrinthContent(v2, MR)), inst, "1.21.1");
        assertEquals(1, plan.tasks.size());
        assertEquals(new File(inst, "mods/a-2.jar"), plan.tasks.get(0).dest);
        assertEquals("Mod A", plan.entries.get(0).title);

        ContentInstaller.commit(inst, plan);
        assertFalse(oldA.exists());
        InstalledContent c = InstalledContent.read(inst);
        assertEquals(2, c.entries.size());
        assertEquals("va2", c.find("modrinth", "A").versionId);
    }

    @Test
    public void installedEntriesKeepAndBackfillIcons() throws Exception {
        File inst = tmp.newFolder("inst");
        FakeTransport http = new FakeTransport()
                .on(MR + "/project/A/version", 200, "[" + version("A", "va", "a.jar", "release", "B") + "]")
                .on(MR + "/project/B/version", 200, "[" + version("B", "vb", "b.jar", "release") + "]")
                .on(MR + "/projects", 200, "[{\"id\":\"B\",\"icon_url\":\"https://cdn.modrinth.com/b.png\"}]");
        ContentProject p = new ContentProject();
        p.id = "A";
        p.title = "Mod A";
        p.type = ContentType.MOD;
        p.iconUrl = "https://cdn.modrinth.com/a.png";
        ModrinthContent src = new ModrinthContent(http, MR);
        ContentInstaller.commit(inst, ContentInstaller.planAdd(src, p, inst, "1.21.1", Collections.<String>emptySet()));
        InstalledContent c = InstalledContent.read(inst);
        assertEquals("https://cdn.modrinth.com/a.png", c.find("modrinth", "A").iconUrl);
        assertNull(c.find("modrinth", "B").iconUrl);

        assertTrue(InstalledContent.fillIcons(inst, Collections.<ContentSource>singletonList(src)));
        assertEquals("https://cdn.modrinth.com/b.png", InstalledContent.read(inst).find("modrinth", "B").iconUrl);
        String url = java.net.URLDecoder.decode(http.calls.get(http.calls.size() - 1).url, "UTF-8");
        assertTrue(url, url.endsWith("[\"B\"]"));
        assertFalse(InstalledContent.fillIcons(inst, Collections.<ContentSource>singletonList(src)));
    }

    @Test
    public void summaryCountsModsAndPacks() {
        InstalledContent c = new InstalledContent();
        assertEquals("", c.summary());
        for (ContentType t : new ContentType[]{ContentType.MOD, ContentType.MOD, ContentType.RESOURCE_PACK}) {
            InstalledContent.Entry e = new InstalledContent.Entry();
            e.type = t;
            c.entries.add(e);
        }
        assertEquals("2 mods · 1 resource pack", c.summary());
        c.modpack = new InstalledContent.Modpack();
        c.modpack.title = "Fabulously";
        assertEquals("Fabulously · 2 mods · 1 resource pack", c.summary());
    }

    private static void put(ZipOutputStream z, String name, String text) throws Exception {
        z.putNextEntry(new ZipEntry(name));
        z.write(text.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }
}
