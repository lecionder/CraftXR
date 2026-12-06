package dev.craftxr.minecraft.launch;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import dev.craftxr.minecraft.install.VersionJson;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class LaunchPlannerTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final String TOKEN = "secret-access-token-123";

    /** Shaped like Mojang's 1.21.x JSON: rule-gated arguments, natives, OS-specific libraries. */
    private static String vanilla(String lwjgl) {
        return "{\"id\":\"1.21.1\",\"type\":\"release\",\"mainClass\":\"net.minecraft.client.main.Main\",\"assets\":\"17\","
                + "\"assetIndex\":{\"id\":\"17\",\"sha1\":\"x\",\"url\":\"u\"},"
                + "\"logging\":{\"client\":{\"argument\":\"-Dlog4j.configurationFile=${path}\",\"file\":{\"id\":\"client-1.12.xml\"}}},"
                + "\"arguments\":{\"game\":[\"--username\",\"${auth_player_name}\",\"--version\",\"${version_name}\","
                + "\"--gameDir\",\"${game_directory}\",\"--assetsDir\",\"${assets_root}\",\"--assetIndex\",\"${assets_index_name}\","
                + "\"--uuid\",\"${auth_uuid}\",\"--accessToken\",\"${auth_access_token}\",\"--clientId\",\"${clientid}\","
                + "\"--xuid\",\"${auth_xuid}\",\"--userType\",\"${user_type}\",\"--versionType\",\"${version_type}\","
                + "{\"rules\":[{\"action\":\"allow\",\"features\":{\"is_demo_user\":true}}],\"value\":\"--demo\"},"
                + "{\"rules\":[{\"action\":\"allow\",\"features\":{\"has_custom_resolution\":true}}],\"value\":[\"--width\",\"${resolution_width}\"]}],"
                + "\"jvm\":[{\"rules\":[{\"action\":\"allow\",\"os\":{\"name\":\"osx\"}}],\"value\":[\"-XstartOnFirstThread\"]},"
                + "{\"rules\":[{\"action\":\"allow\",\"os\":{\"arch\":\"x86\"}}],\"value\":[\"-Xss1M\"]},"
                + "\"-Djava.library.path=${natives_directory}\",\"-Djna.tmpdir=${natives_directory}\","
                + "\"-Dio.netty.native.workdir=${natives_directory}\",\"-Dminecraft.launcher.brand=${launcher_name}\","
                + "\"-cp\",\"${classpath}\"]},"
                + "\"libraries\":["
                + lib("org.ow2.asm:asm:9.3", null)
                + "," + lib("org.lwjgl:lwjgl:" + lwjgl, null)
                + "," + lib("org.lwjgl:lwjgl:" + lwjgl + ":natives-linux", "[{\"action\":\"allow\",\"os\":{\"name\":\"linux\"}}]")
                + "," + lib("ca.weblite:java-objc-bridge:1.1", "[{\"action\":\"allow\",\"os\":{\"name\":\"osx\"}}]")
                + "," + lib("com.mojang:brigadier:1.3.10", null)
                + "]}";
    }

    private static String lib(String name, String rules) {
        String[] p = name.split(":");
        String path = p[0].replace('.', '/') + "/" + p[1] + "/" + p[2] + "/" + p[1] + "-" + p[2] + (p.length > 3 ? "-" + p[3] : "") + ".jar";
        return "{\"name\":\"" + name + "\",\"downloads\":{\"artifact\":{\"path\":\"" + path + "\",\"sha1\":\"x\",\"url\":\"u\"}}"
                + (rules != null ? ",\"rules\":" + rules : "") + "}";
    }

    private static final String FABRIC = "{\"id\":\"fabric-loader-0.16.10-1.21.1\",\"inheritsFrom\":\"1.21.1\","
            + "\"mainClass\":\"net.fabricmc.loader.impl.launch.knot.KnotClient\","
            + "\"arguments\":{\"game\":[],\"jvm\":[\"-DFabricMcEmu= net.minecraft.client.main.Main \"]},"
            + "\"libraries\":[{\"name\":\"org.ow2.asm:asm:9.7\",\"url\":\"https://maven.fabricmc.net/\"},"
            + "{\"name\":\"net.fabricmc:fabric-loader:0.16.10\",\"url\":\"https://maven.fabricmc.net/\"}]}";

    private File home;
    private LaunchPlanner.Environment env;
    private LaunchPlanner.Session session;

    @Before
    public void setUp() throws IOException {
        home = tmp.newFolder("minecraft");
        env = new LaunchPlanner.Environment();
        env.minecraftHome = home;
        env.gameDir = tmp.newFolder("instances", "main");
        env.javaHome = new File("/data/runtimes/jre-21");
        env.nativeDir = "/data/app/lib/arm64";
        env.tmpDir = new File("/data/cache/jvm-tmp");
        env.memoryMb = 3072;
        env.launcherVersion = "0.5.0";
        session = new LaunchPlanner.Session();
        session.playerName = "Steve";
        session.uuid = "069a79f4-44e9-4726-a5be-fca90e38aaf5";
        session.accessToken = TOKEN;
    }

    private void install(String vanillaJson) throws IOException {
        write("versions/1.21.1/1.21.1.json", vanillaJson);
        write("versions/fabric-loader-0.16.10-1.21.1/fabric-loader-0.16.10-1.21.1.json", FABRIC);
        write("versions/1.21.1/1.21.1.jar", "jar");
        write("assets/indexes/17.json", "{}");
        write("assets/log_configs/client-1.12.xml", "<xml/>");
        for (VersionJson v : new VersionJson[]{VersionJson.parse(vanillaJson), VersionJson.parse(FABRIC)}) {
            for (VersionJson.Library l : v.libraries) {
                String[] p = l.name.split(":");
                write("libraries/" + p[0].replace('.', '/') + "/" + p[1] + "/" + p[2] + "/" + p[1] + "-" + p[2]
                        + (p.length > 3 ? "-" + p[3] : "") + ".jar", "jar");
            }
        }
    }

    private void write(String rel, String content) throws IOException {
        File f = new File(home, rel);
        assertTrue(f.getParentFile().isDirectory() || f.getParentFile().mkdirs());
        Files.write(f.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private LaunchPlan plan() throws Exception {
        return LaunchPlanner.plan("fabric-loader-0.16.10-1.21.1", session, env);
    }

    private static List<String> names(List<File> files) {
        List<String> l = new ArrayList<>();
        for (File f : files) l.add(f.getName());
        return l;
    }

    @Test
    public void fabricMainClassAndClasspathOrder() throws Exception {
        install(vanilla("3.3.3"));
        LaunchPlan p = plan();
        assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", p.mainClass);
        assertEquals("1.21.1", p.minecraftVersion);
        assertEquals("3.3.3", p.lwjglVersion);
        // Fabric's newer ASM replaces vanilla's; natives and macOS-only libraries are excluded; client jar last.
        assertEquals(java.util.Arrays.asList("asm-9.7.jar", "fabric-loader-0.16.10.jar", "lwjgl-3.3.3.jar",
                "brigadier-1.3.10.jar", "1.21.1.jar"), names(p.classpath));
        assertTrue(p.missing.isEmpty());
    }

    @Test
    public void jvmArgsUseClassPathPropertyAndApkNatives() throws Exception {
        install(vanilla("3.3.3"));
        List<String> jvm = plan().jvmArgs;
        assertFalse(jvm.contains("-cp"));
        assertFalse(jvm.contains("-XstartOnFirstThread"));
        assertFalse(jvm.contains("-Xss1M"));
        assertTrue(jvm.contains("-Xmx3072M"));
        assertTrue(jvm.contains("-Djava.home=" + env.javaHome.getPath()));
        assertTrue(jvm.contains("-DFabricMcEmu= net.minecraft.client.main.Main "));
        assertTrue(jvm.contains("-Dminecraft.launcher.brand=CraftXR"));
        assertTrue(jvm.contains("-Dlog4j.configurationFile=" + new File(home, "assets/log_configs/client-1.12.xml").getPath()));
        assertEquals(1, count(jvm, "-Djna.tmpdir="));
        assertTrue(jvm.contains("-Djna.tmpdir=" + env.tmpDir.getPath()));
        assertTrue(jvm.contains("-Dio.netty.native.workdir=" + env.tmpDir.getPath()));
        assertTrue(jvm.contains("-Dorg.lwjgl.glfw.libname=/data/app/lib/arm64/libglfw.so"));
        assertTrue(jvm.contains("-Dorg.lwjgl.opengl.libname=/data/app/lib/arm64/libmobileglues.so"));
        assertTrue(jvm.contains("-Dorg.lwjgl.openvr.libname=/data/app/lib/arm64/libopenvr_api.so"));
        assertTrue(jvm.contains("-Dorg.lwjgl.system.allocator=system"));
        String cp = null;
        for (String a : jvm) if (a.startsWith("-Djava.class.path=")) cp = a;
        assertNotNull(cp);
        assertEquals(1, count(jvm, "-Djava.class.path="));
        assertTrue(cp.endsWith("1.21.1.jar"));
        assertEquals(5, cp.split(File.pathSeparator).length);
    }

    @Test
    public void gameArgsDropUnknownValuesAndFeatures() throws Exception {
        install(vanilla("3.3.3"));
        env.width = 1280;
        env.height = 720;
        LaunchPlan p = plan();
        List<String> g = p.gameArgs;
        assertEquals("Steve", g.get(g.indexOf("--username") + 1));
        assertEquals("fabric-loader-0.16.10-1.21.1", g.get(g.indexOf("--version") + 1));
        assertEquals(env.gameDir.getPath(), g.get(g.indexOf("--gameDir") + 1));
        assertEquals("17", g.get(g.indexOf("--assetIndex") + 1));
        assertEquals(TOKEN, g.get(g.indexOf("--accessToken") + 1));
        assertEquals("msa", g.get(g.indexOf("--userType") + 1));
        assertFalse(g.contains("--clientId"));
        assertFalse(g.contains("--xuid"));
        assertFalse(g.contains("--demo"));
        assertEquals(1, count(g, "--width"));
        assertEquals("1280", g.get(g.indexOf("--width") + 1));
        for (String a : g) assertFalse(a, a.contains("${"));
    }

    @Test
    public void tokenNeverInLogOutput() throws Exception {
        install(vanilla("3.3.3"));
        LaunchPlan p = plan();
        assertFalse(p.redactedGameArgs().contains(TOKEN));
        assertTrue(p.redactedGameArgs().contains("<redacted>"));
        assertFalse(p.toString().contains(TOKEN));
        for (String a : p.jvmArgs) assertFalse(a.contains(TOKEN));
    }

    @Test
    public void optionalSessionValuesAreUsedWhenPresent() throws Exception {
        install(vanilla("3.3.3"));
        session.xuid = "2535400000000000";
        List<String> g = plan().gameArgs;
        assertEquals("2535400000000000", g.get(g.indexOf("--xuid") + 1));
    }

    @Test
    public void missingFilesAreReported() throws Exception {
        install(vanilla("3.3.3"));
        assertTrue(new File(home, "versions/1.21.1/1.21.1.jar").delete());
        LaunchPlan p = plan();
        assertEquals(java.util.Collections.singletonList("1.21.1.jar"), names(p.missing));
    }

    @Test
    public void olderLwjglIsRefusedWithAClearMessage() throws Exception {
        install(vanilla("3.3.1"));
        try {
            plan();
            fail();
        } catch (LaunchPlanner.LaunchException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("LWJGL 3.3.1"));
        }
    }

    @Test
    public void notInstalledOrSignedOutFails() throws Exception {
        try {
            plan();
            fail();
        } catch (LaunchPlanner.LaunchException e) {
            assertTrue(e.getMessage().contains("not installed"));
        }
        install(vanilla("3.3.3"));
        session.accessToken = null;
        try {
            plan();
            fail();
        } catch (LaunchPlanner.LaunchException e) {
            assertTrue(e.getMessage().contains("Sign in"));
        }
    }

    @Test
    public void substituteAndSetProperty() {
        java.util.Map<String, String> vars = new java.util.HashMap<>();
        vars.put("a", "x$y\\z");
        assertEquals("p=x$y\\z", LaunchPlanner.substitute("p=${a}", vars));
        assertEquals(null, LaunchPlanner.substitute("${missing}", vars));
        List<String> args = new ArrayList<>(java.util.Arrays.asList("-Dk=1", "-Xmx1G", "-Dk=2"));
        LaunchPlanner.setProperty(args, "k", "3");
        assertEquals(java.util.Arrays.asList("-Dk=3", "-Xmx1G"), args);
        assertEquals("g:a", LaunchPlanner.libraryKey("g:a:1.0"));
        assertEquals("g:a:natives-linux", LaunchPlanner.libraryKey("g:a:1.0:natives-linux"));
    }

    private static int count(List<String> l, String prefix) {
        int n = 0;
        for (String s : l) if (s.startsWith(prefix)) n++;
        return n;
    }

    @Test
    public void quickPlayJoinsAServer() throws Exception {
        install(vanilla("3.3.3"));
        env.quickPlayServer = "Play.Example.org";
        List<String> g = plan().gameArgs;
        assertEquals("play.example.org:25565", g.get(g.indexOf("--quickPlayMultiplayer") + 1));
        env.quickPlayServer = "bad host";
        try {
            plan();
            fail("accepted a bad address");
        } catch (LaunchPlanner.LaunchException expected) {
            // ok
        }
    }

    @Test
    public void quickPlayOpensTheWorldAndRejectsPaths() throws Exception {
        install(vanilla("3.3.3"));
        env.quickPlayWorld = "My World";
        List<String> g = plan().gameArgs;
        assertEquals("My World", g.get(g.indexOf("--quickPlaySingleplayer") + 1));
        assertEquals(1, count(g, "--quickPlaySingleplayer"));
        for (String bad : new String[]{"../x", "a/b", "..", "-demo", ""}) {
            env.quickPlayWorld = bad;
            try {
                plan();
                fail("accepted " + bad);
            } catch (LaunchPlanner.LaunchException expected) {
                // ok
            }
        }
    }
}
