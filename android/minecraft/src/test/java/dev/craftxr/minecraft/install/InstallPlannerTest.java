package dev.craftxr.minecraft.install;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;

import dev.craftxr.core.CraftXRPaths;
import dev.craftxr.core.download.DownloadTask;
import dev.craftxr.minecraft.FakeTransport;
import dev.craftxr.minecraft.Instance;
import dev.craftxr.minecraft.VersionManifest;
import dev.craftxr.minecraft.auth.Account;

public class InstallPlannerTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    static final String ASSET_INDEX = "{\"objects\":{"
            + "\"minecraft/sounds/a.ogg\":{\"hash\":\"aa11111111111111111111111111111111111111\",\"size\":100},"
            + "\"minecraft/sounds/b.ogg\":{\"hash\":\"bb22222222222222222222222222222222222222\",\"size\":200},"
            + "\"minecraft/sounds/dup.ogg\":{\"hash\":\"aa11111111111111111111111111111111111111\",\"size\":100}}}";

    static String versionJson(String assetIndexSha1) {
        return "{\"id\":\"1.21.1\",\"type\":\"release\",\"mainClass\":\"net.minecraft.client.main.Main\","
                + "\"javaVersion\":{\"component\":\"java-runtime-delta\",\"majorVersion\":21},"
                + "\"assetIndex\":{\"id\":\"17\",\"sha1\":\"" + assetIndexSha1 + "\",\"size\":10,\"totalSize\":300,"
                + "\"url\":\"https://piston-meta.mojang.com/v1/packages/x/17.json\"},"
                + "\"downloads\":{\"client\":{\"sha1\":\"c0ffee0000000000000000000000000000000000\",\"size\":26000000,"
                + "\"url\":\"https://piston-data.mojang.com/v1/objects/c0ffee/client.jar\"}},"
                + "\"logging\":{\"client\":{\"argument\":\"-Dlog4j.configurationFile=${path}\",\"type\":\"log4j2-xml\","
                + "\"file\":{\"id\":\"client-1.12.xml\",\"sha1\":\"bd65e7d2e3c237be76cfbef4c2405033d7f91521\",\"size\":888,"
                + "\"url\":\"https://piston-data.mojang.com/v1/objects/bd65/client-1.12.xml\"}}},"
                + "\"libraries\":["
                + lib("com.mojang:brigadier:1.3.10", null)
                + "," + lib("org.lwjgl:lwjgl:3.3.3", null)
                + "," + lib("org.lwjgl:lwjgl:3.3.3:natives-linux", "{\"action\":\"allow\",\"os\":{\"name\":\"linux\"}}")
                + "," + lib("ca.weblite:java-objc-bridge:1.1", "{\"action\":\"allow\",\"os\":{\"name\":\"osx\"}}")
                + "," + lib("com.example:not-on-linux:1.0", "{\"action\":\"allow\"},{\"action\":\"disallow\",\"os\":{\"name\":\"linux\"}}")
                + "]}";
    }

    static String lib(String name, String rule) {
        String path = Maven.path(name);
        return "{\"name\":\"" + name + "\",\"downloads\":{\"artifact\":{\"path\":\"" + path + "\",\"sha1\":\"" + "1".repeat(40)
                + "\",\"size\":1000,\"url\":\"https://libraries.minecraft.net/" + path + "\"}}"
                + (rule == null ? "" : ",\"rules\":[" + rule + "]") + "}";
    }

    static final String FABRIC_LOADERS = "[{\"loader\":{\"version\":\"0.17.0-beta\",\"stable\":false}},{\"loader\":{\"version\":\"0.16.10\",\"stable\":true}}]";
    static final String FABRIC_PROFILE = "{\"id\":\"fabric-loader-0.16.10-1.21.1\",\"inheritsFrom\":\"1.21.1\",\"mainClass\":\"net.fabricmc.loader.impl.launch.knot.KnotClient\","
            + "\"libraries\":[{\"name\":\"net.fabricmc:fabric-loader:0.16.10\",\"url\":\"https://maven.fabricmc.net/\",\"sha1\":\"" + "2".repeat(40) + "\",\"size\":1500000},"
            + "{\"name\":\"net.fabricmc:intermediary:1.21.1\",\"url\":\"https://maven.fabricmc.net/\"},"
            + "{\"name\":\"com.mojang:brigadier:1.3.10\",\"url\":\"https://libraries.minecraft.net/\"}]}";

    static String modVersions(String projectId, String file, String deps) {
        return "[{\"project_id\":\"" + projectId + "\",\"version_number\":\"1.0\",\"version_type\":\"release\","
                + "\"files\":[{\"primary\":true,\"filename\":\"" + file + "\",\"url\":\"https://cdn.modrinth.com/" + file
                + "\",\"size\":5000,\"hashes\":{\"sha1\":\"" + "3".repeat(40) + "\"}}],\"dependencies\":[" + deps + "]}]";
    }

    private FakeTransport transport(String assetIndexSha1) {
        return new FakeTransport()
                .on("https://piston-meta.mojang.com/v1/packages/v/1.21.1.json", 200, versionJson(assetIndexSha1))
                .on("https://piston-meta.mojang.com/v1/packages/x/17.json", 200, ASSET_INDEX)
                .on("https://meta.fabricmc.net/v2/versions/loader/1.21.1/0.16.10/profile/json", 200, FABRIC_PROFILE)
                .on("https://meta.fabricmc.net/v2/versions/loader/1.21.1", 200, FABRIC_LOADERS)
                .on("https://api.modrinth.com/v2/project/vivecraft/", 200,
                        modVersions("VIVE", "vivecraft-1.21.1-fabric.jar", "{\"project_id\":\"FAPI\",\"dependency_type\":\"required\"},{\"project_id\":\"OPT\",\"dependency_type\":\"optional\"}"))
                .on("https://api.modrinth.com/v2/project/FAPI/", 200, modVersions("FAPI", "fabric-api.jar", ""))
                .on("https://api.modrinth.com/v2/project/sodium/", 200, modVersions("SOD", "sodium.jar", ""));
    }

    private Fixture fixture(boolean perf) throws Exception {
        Fixture f = new Fixture();
        f.paths = new CraftXRPaths(tmp.newFolder("int"), tmp.newFolder("ext"));
        f.http = transport(InstallPlanner.sha1(ASSET_INDEX.getBytes(StandardCharsets.UTF_8)));
        f.planner = new InstallPlanner(f.paths, f.http, new FabricMeta(f.http), new Modrinth(f.http));
        f.instance = new Instance();
        f.instance.id = "abc12345";
        f.instance.minecraftVersion = "1.21.1";
        f.entry = new VersionManifest.Entry();
        f.entry.id = "1.21.1";
        f.entry.url = "https://piston-meta.mojang.com/v1/packages/v/1.21.1.json";
        f.entry.sha1 = InstallPlanner.sha1(versionJson(InstallPlanner.sha1(ASSET_INDEX.getBytes(StandardCharsets.UTF_8))).getBytes(StandardCharsets.UTF_8));
        f.account = new Account();
        f.account.uuid = "u";
        f.account.name = "Steve";
        f.account.mcAccessToken = "t";
        f.plan = f.planner.plan(f.account, f.instance, f.entry, perf);
        return f;
    }

    static final class Fixture {
        CraftXRPaths paths;
        FakeTransport http;
        InstallPlanner planner;
        Instance instance;
        VersionManifest.Entry entry;
        Account account;
        InstallPlanner.Plan plan;

        DownloadTask find(String suffix) {
            for (DownloadTask t : plan.tasks) if (t.dest.getPath().replace('\\', '/').endsWith(suffix)) return t;
            return null;
        }
    }

    @Test public void plansVanillaFabricAndMods() throws Exception {
        Fixture f = fixture(true);
        InstallPlanner.Plan p = f.plan;
        assertEquals(21, p.javaMajor);
        assertEquals("0.16.10", p.loaderVersion); // newest *stable*
        assertEquals("fabric-loader-0.16.10-1.21.1", p.fabricProfileId);

        assertNotNull(f.find("versions/1.21.1/1.21.1.jar"));
        assertEquals("c0ffee0000000000000000000000000000000000", f.find("versions/1.21.1/1.21.1.jar").sha1);
        assertNotNull(f.find("libraries/com/mojang/brigadier/1.3.10/brigadier-1.3.10.jar"));
        assertNotNull(f.find("libraries/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar"));
        assertNull("desktop natives excluded", f.find("lwjgl-3.3.3-natives-linux.jar"));
        assertNull("osx-only library excluded", f.find("java-objc-bridge-1.1.jar"));
        assertNull("linux-disallowed library excluded", f.find("not-on-linux-1.0.jar"));
        assertNotNull(f.find("assets/log_configs/client-1.12.xml"));

        assertEquals(2, p.assets); // duplicate hash collapsed
        DownloadTask asset = f.find("assets/objects/aa/aa11111111111111111111111111111111111111");
        assertEquals("https://resources.download.minecraft.net/aa/aa11111111111111111111111111111111111111", asset.url);

        assertNotNull(f.find("libraries/net/fabricmc/fabric-loader/0.16.10/fabric-loader-0.16.10.jar"));
        assertEquals("https://maven.fabricmc.net/net/fabricmc/intermediary/1.21.1/intermediary-1.21.1.jar",
                f.find("intermediary-1.21.1.jar").url);
        // brigadier appears in both vanilla and fabric lists: planned once
        long brig = p.tasks.stream().filter(t -> t.dest.getName().equals("brigadier-1.3.10.jar")).count();
        assertEquals(1, brig);
        // vanilla: brigadier + lwjgl; fabric: loader + intermediary (+ brigadier, deduplicated)
        assertEquals(4, p.libraries);

        assertFalse("planning downloads no mod files itself", new File(f.paths.instanceDir("abc12345"), "mods").exists());
        assertNotNull(f.find("instances/abc12345/mods/vivecraft-1.21.1-fabric.jar"));
        assertNotNull("required dependency resolved", f.find("instances/abc12345/mods/fabric-api.jar"));
        assertNull("optional dependency skipped", f.find("OPT"));
        assertNotNull(f.find("instances/abc12345/mods/sodium.jar"));

        assertTrue(new File(f.paths.minecraftHome(), "versions/fabric-loader-0.16.10-1.21.1/fabric-loader-0.16.10-1.21.1.json").isFile());
        assertTrue(new File(f.paths.minecraftHome(), "assets/indexes/17.json").isFile());
        assertTrue(p.knownBytes > 26_000_000);
    }

    @Test public void withoutPerformanceMods() throws Exception {
        Fixture f = fixture(false);
        assertNull(f.find("sodium.jar"));
        assertEquals(2, f.plan.mods.size());
    }

    @Test public void finishWritesMarkersAndRemovesStaleManagedMods() throws Exception {
        Fixture f = fixture(true);
        File mods = new File(f.paths.instanceDir("abc12345"), "mods");
        assertTrue(mods.mkdirs());
        File stale = new File(mods, "vivecraft-old.jar");
        File userMod = new File(mods, "my-own-mod.jar");
        Files.write(stale.toPath(), new byte[]{1});
        Files.write(userMod.toPath(), new byte[]{1});
        File marker = new File(f.paths.instanceDir("abc12345"), ".craftxr-install.json");
        Files.write(marker.toPath(), "{\"managedMods\":[\"vivecraft-old.jar\",\"../escape.jar\"]}".getBytes(StandardCharsets.UTF_8));

        f.planner.finish(f.instance, f.plan);
        assertFalse(stale.exists());
        assertTrue("user-added mods are never touched", userMod.exists());
        InstallPlanner.InstanceMarker m = InstallPlanner.readMarker(f.paths, f.instance);
        assertEquals("0.16.10", m.loaderVersion);
        assertTrue(m.managedMods.contains("vivecraft-1.21.1-fabric.jar"));
        assertTrue(new File(f.paths.minecraftHome(), "versions/1.21.1/.craftxr-complete").isFile());
    }

    @Test public void reusesVerifiedMetadataWithoutRefetching() throws Exception {
        Fixture f = fixture(false);
        int before = f.http.count("https://piston-meta.mojang.com/");
        f.planner.plan(f.account, f.instance, f.entry, false);
        assertEquals(before, f.http.count("https://piston-meta.mojang.com/"));
    }

    @Test public void corruptMetadataIsRejected() throws Exception {
        CraftXRPaths paths = new CraftXRPaths(tmp.newFolder("i2"), tmp.newFolder("e2"));
        FakeTransport http = transport("0000000000000000000000000000000000000000");
        InstallPlanner planner = new InstallPlanner(paths, http, new FabricMeta(http), new Modrinth(http));
        Instance inst = new Instance();
        inst.id = "x";
        inst.minecraftVersion = "1.21.1";
        VersionManifest.Entry e = new VersionManifest.Entry();
        e.id = "1.21.1";
        e.url = "https://piston-meta.mojang.com/v1/packages/v/1.21.1.json";
        e.sha1 = "0000000000000000000000000000000000000000"; // wrong
        Account a = new Account();
        a.uuid = "u";
        a.mcAccessToken = "t";
        try {
            planner.plan(a, inst, e, false);
            fail("expected checksum failure");
        } catch (dev.craftxr.core.download.DownloadException ex) {
            assertEquals(dev.craftxr.core.download.DownloadException.Kind.CHECKSUM, ex.kind);
        }
    }

    @Test public void localImportNeverDownloadsMojangFiles() throws Exception {
        Fixture f = fixture(false);
        InstallPlanner.Plan p = f.planner.planLocalImport(f.instance, f.entry, false);
        for (DownloadTask t : p.tasks) {
            assertFalse("no Mojang download in local import: " + t.url,
                    t.url.contains("mojang.com") || t.url.contains("minecraft.net"));
        }
        // Open-source libraries may come from Maven Central; Mojang's own (brigadier) must be local.
        boolean lwjglFromCentral = false;
        for (DownloadTask t : p.tasks) {
            if (t.url.equals("https://repo1.maven.org/maven2/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar")) lwjglFromCentral = true;
            assertFalse(t.url.contains("brigadier"));
        }
        assertTrue(lwjglFromCentral);
        assertEquals(2, p.mods.size()); // Vivecraft + required dependency, still downloaded
        int vanillaFiles = 0;
        for (DownloadTask t : p.localFiles) if (t.dest.getPath().replace('\\', '/').endsWith("versions/1.21.1/1.21.1.jar")) vanillaFiles++;
        assertEquals(1, vanillaFiles);
        assertEquals("everything is missing before the import", p.localFiles.size(), InstallPlanner.missingLocalFiles(p).size());

        // A copied file with the right content passes; a wrong one does not.
        DownloadTask asset = null;
        for (DownloadTask t : p.localFiles) if (t.dest.getPath().contains("objects")) { asset = t; break; }
        assertNotNull(asset);
        assertTrue(asset.dest.getParentFile().mkdirs() || asset.dest.getParentFile().isDirectory());
        java.nio.file.Files.write(asset.dest.toPath(), new byte[(int) Math.max(asset.expectedSize, 1)]);
        assertTrue("wrong content is reported", InstallPlanner.missingLocalFiles(p).contains(asset));
    }

    @Test(expected = IllegalStateException.class)
    public void refusesWithoutAccount() throws Exception {
        Fixture f = fixture(false);
        f.planner.plan(null, f.instance, f.entry, false);
    }

    @Test public void rulesAndMaven() {
        assertEquals("net/fabricmc/fabric-loader/0.16.10/fabric-loader-0.16.10.jar", Maven.path("net.fabricmc:fabric-loader:0.16.10"));
        assertEquals("org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar", Maven.path("org.lwjgl:lwjgl:3.3.3:natives-linux"));
        assertEquals("a/b/1/b-1.zip", Maven.path("a:b:1@zip"));
        assertTrue(LibraryRules.isNativeCoordinate("org.lwjgl:lwjgl:3.3.3:natives-linux-arm64"));
        assertFalse(LibraryRules.isNativeCoordinate("org.lwjgl:lwjgl:3.3.3"));
        assertTrue(LibraryRules.allowed(Collections.<VersionJson.Rule>emptyList()));
    }
}
