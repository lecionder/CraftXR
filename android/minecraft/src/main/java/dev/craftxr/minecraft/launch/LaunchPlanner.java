package dev.craftxr.minecraft.launch;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.craftxr.minecraft.install.LibraryRules;
import dev.craftxr.minecraft.install.Maven;
import dev.craftxr.minecraft.install.VersionJson;

/**
 * Builds the JVM command for an installed Fabric instance: classpath, JVM options and game
 * arguments, from the Fabric profile JSON and the vanilla version JSON it inherits from.
 * Pure Java (no Android APIs) so it is unit-tested; GameActivity hands the result to libcraftxr.
 *
 * The JVM is created through JNI_CreateJavaVM, so there is no "-cp": the classpath becomes
 * -Djava.class.path. Native libraries come from the APK (CraftXR-built LWJGL 3.3.3, GLFW,
 * MobileGlues, FreeType, OpenAL), never from Mojang's desktop native jars.
 */
public final class LaunchPlanner {
    /** LWJGL version of the natives in the APK (tools/build-lwjgl.ps1). */
    public static final String NATIVE_LWJGL = "3.3.3";
    public static final String LAUNCHER_NAME = "CraftXR";
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([a-zA-Z0-9_]+)\\}"); // "}" escaped: Android's ICU regex requires it

    /** Who is playing. The access token is a secret: it only ever appears in {@link LaunchPlan#gameArgs}. */
    public static final class Session {
        public String playerName;
        public String uuid;         // dashed
        public String accessToken;
        public String xuid;         // optional
        public String clientId;     // optional
        /** "msa" for a Microsoft account; "legacy" for a debug-build offline session (singleplayer only). */
        public String userType = "msa";
    }

    /** Where things are on the device and how the JVM should be sized. */
    public static final class Environment {
        public File minecraftHome;  // versions/, libraries/, assets/
        public File gameDir;        // the instance directory (mods/, saves/, options.txt)
        public File javaHome;
        public String nativeDir;    // APK native library directory (read-only, exec)
        public File tmpDir;         // app-internal, writable + exec (JNA/netty extract natives here)
        public File userHome;
        public File errorFile;      // HotSpot crash log pattern, e.g. .../hs_err_pid%p.log
        public int memoryMb = 2048;
        public String launcherVersion = "0";
        /** The device's time zone id (the JVM on Android cannot find it by itself and falls back to UTC); null = leave. */
        public String timeZone;
        public int width;           // 0 = Minecraft's default
        /** Singleplayer world folder to open directly (Minecraft 1.20+ Quick Play); null = title screen. */
        public String quickPlayWorld;
        /** Multiplayer server to join directly ("host:port", Quick Play); null = title screen. */
        public String quickPlayServer;
        public int height;
    }

    public static final class LaunchException extends Exception {
        public LaunchException(String message) { super(message); }
    }

    private LaunchPlanner() {}

    /** Reads versions/&lt;profileId&gt;/&lt;profileId&gt;.json (+ its parent) and plans the launch. */
    public static LaunchPlan plan(String profileId, Session session, Environment env) throws IOException, LaunchException {
        VersionJson child = read(env.minecraftHome, profileId);
        VersionJson parent = null;
        if (child.inheritsFrom != null) parent = read(env.minecraftHome, child.inheritsFrom);
        return plan(child, parent, session, env);
    }

    static VersionJson read(File home, String id) throws IOException, LaunchException {
        File f = new File(home, "versions/" + id + "/" + id + ".json");
        if (!f.isFile()) throw new LaunchException("Version " + id + " is not installed (missing " + f.getName() + ")");
        return VersionJson.parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }

    /** @param parent the vanilla version {@code child} inherits from, or null if child is vanilla itself */
    public static LaunchPlan plan(VersionJson child, VersionJson parent, Session session, Environment env) throws LaunchException {
        if (session == null || session.playerName == null || session.uuid == null || session.accessToken == null) {
            throw new LaunchException("Sign in with the Microsoft account that owns Minecraft to play");
        }
        VersionJson vanilla = parent != null ? parent : child;
        LaunchPlan plan = new LaunchPlan();
        plan.versionId = child.id;
        plan.minecraftVersion = vanilla.id;
        plan.mainClass = child.mainClass != null ? child.mainClass : vanilla.mainClass;
        if (plan.mainClass == null) throw new LaunchException("Version " + child.id + " has no main class");

        // ---- classpath: child libraries win over parent ones with the same group:artifact[:classifier]
        Map<String, File> libs = new LinkedHashMap<>();
        addLibraries(libs, child, env.minecraftHome);
        if (parent != null) addLibraries(libs, parent, env.minecraftHome);
        plan.classpath.addAll(libs.values());
        plan.classpath.add(new File(env.minecraftHome, "versions/" + vanilla.id + "/" + vanilla.id + ".jar"));
        for (File f : plan.classpath) if (!f.isFile()) plan.missing.add(f);

        for (String key : libs.keySet()) {
            if (key.equals("org.lwjgl:lwjgl")) {
                String name = libraryName(child, parent, key);
                plan.lwjglVersion = name == null ? null : name.split(":")[2];
            }
        }
        if (plan.lwjglVersion != null && !NATIVE_LWJGL.equals(plan.lwjglVersion)) {
            throw new LaunchException("Minecraft " + vanilla.id + " uses LWJGL " + plan.lwjglVersion
                    + ", but CraftXR's headset libraries are LWJGL " + NATIVE_LWJGL
                    + ". Choose Minecraft 1.21.1 or newer for now.");
        }

        String assetIndex = vanilla.assetIndex != null ? vanilla.assetIndex.id : vanilla.assets;
        File assetsRoot = new File(env.minecraftHome, "assets");
        if (assetIndex != null) {
            File idx = new File(assetsRoot, "indexes/" + assetIndex + ".json");
            if (!idx.isFile()) plan.missing.add(idx);
        }

        Map<String, String> vars = new HashMap<>();
        String sep = File.pathSeparator;
        StringBuilder cp = new StringBuilder();
        for (File f : plan.classpath) {
            if (cp.length() > 0) cp.append(sep);
            cp.append(f.getPath());
        }
        vars.put("classpath", cp.toString());
        vars.put("classpath_separator", sep);
        vars.put("natives_directory", env.nativeDir);
        vars.put("library_directory", new File(env.minecraftHome, "libraries").getPath());
        vars.put("launcher_name", LAUNCHER_NAME);
        vars.put("launcher_version", env.launcherVersion);
        vars.put("version_name", child.id);
        vars.put("version_type", vanilla.type != null ? vanilla.type : "release");
        vars.put("game_directory", env.gameDir.getPath());
        vars.put("assets_root", assetsRoot.getPath());
        vars.put("game_assets", assetsRoot.getPath());
        vars.put("assets_index_name", assetIndex);
        vars.put("auth_player_name", session.playerName);
        vars.put("auth_uuid", session.uuid);
        vars.put("auth_access_token", session.accessToken);
        vars.put("auth_session", session.accessToken);
        vars.put("auth_xuid", session.xuid);
        vars.put("clientid", session.clientId);
        vars.put("user_type", session.userType != null ? session.userType : "msa");
        vars.put("user_properties", "{}");

        // ---- JVM options
        List<String> jvm = plan.jvmArgs;
        jvm.add("-Xms" + Math.min(512, env.memoryMb) + "M");
        jvm.add("-Xmx" + env.memoryMb + "M");
        if (env.javaHome != null) jvm.add("-Djava.home=" + env.javaHome.getPath());
        List<String> vanillaJvm = expand(vanilla.arguments != null ? vanilla.arguments.jvm : null, vars);
        if (vanilla.arguments == null || vanilla.arguments.jvm == null || vanilla.arguments.jvm.isEmpty()) {
            vanillaJvm = expand(defaultJvmArgs(), vars); // pre-1.13 versions list none
        }
        for (int i = 0; i < vanillaJvm.size(); i++) {
            String a = vanillaJvm.get(i);
            if ((a.equals("-cp") || a.equals("-classpath")) && i + 1 < vanillaJvm.size()) {
                jvm.add("-Djava.class.path=" + vanillaJvm.get(++i));
            } else {
                jvm.add(a);
            }
        }
        if (!hasProperty(jvm, "java.class.path")) jvm.add("-Djava.class.path=" + cp);
        if (vanilla.logging != null && vanilla.logging.client != null && vanilla.logging.client.file != null
                && vanilla.logging.client.argument != null) {
            File cfg = new File(assetsRoot, "log_configs/" + vanilla.logging.client.file.id);
            if (cfg.isFile()) jvm.add(vanilla.logging.client.argument.replace("${path}", cfg.getPath()));
        }
        if (parent != null && child.arguments != null) jvm.addAll(expand(child.arguments.jvm, vars));

        // CraftXR: natives from the APK, extraction into an exec-capable private dir.
        String tmp = env.tmpDir.getPath();
        setProperty(jvm, "java.io.tmpdir", tmp);
        setProperty(jvm, "jna.tmpdir", tmp);
        if (env.timeZone != null && !env.timeZone.isEmpty()) setProperty(jvm, "user.timezone", env.timeZone);
        setProperty(jvm, "org.lwjgl.system.SharedLibraryExtractPath", tmp);
        setProperty(jvm, "io.netty.native.workdir", tmp);
        setProperty(jvm, "java.library.path", env.nativeDir);
        setProperty(jvm, "org.lwjgl.librarypath", env.nativeDir);
        setProperty(jvm, "org.lwjgl.glfw.libname", env.nativeDir + "/libglfw.so");
        setProperty(jvm, "org.lwjgl.opengl.libname", env.nativeDir + "/libmobileglues.so");
        setProperty(jvm, "org.lwjgl.freetype.libname", env.nativeDir + "/libfreetype.so");
        setProperty(jvm, "org.lwjgl.openvr.libname", env.nativeDir + "/libopenvr_api.so"); // OpenComposite (Vivecraft)
        setProperty(jvm, "org.lwjgl.openal.libname", env.nativeDir + "/libopenal.so");
        setProperty(jvm, "org.lwjgl.system.allocator", "system");
        if (env.userHome != null) setProperty(jvm, "user.home", env.userHome.getPath());
        setProperty(jvm, "file.encoding", "UTF-8");
        // JNA ships glibc builds only; unpacking one at every start just to fail on Android (OSHI's system info)
        // is wasted work. Without unpacking it fails at once, and Minecraft carries on the same way.
        setProperty(jvm, "jna.nounpack", "true");
        if (env.errorFile != null) jvm.add("-XX:ErrorFile=" + env.errorFile.getPath());

        // ---- game arguments
        List<JsonElement> game = new ArrayList<>();
        if (vanilla.arguments != null && vanilla.arguments.game != null) game.addAll(vanilla.arguments.game);
        else if (vanilla.minecraftArguments != null) {
            for (String t : vanilla.minecraftArguments.trim().split("\\s+")) game.add(new com.google.gson.JsonPrimitive(t));
        }
        if (parent != null && child.arguments != null && child.arguments.game != null) game.addAll(child.arguments.game);
        plan.gameArgs.addAll(gameArgs(flatten(game), vars));
        if (env.width > 0 && env.height > 0) {
            Collections.addAll(plan.gameArgs, "--width", String.valueOf(env.width), "--height", String.valueOf(env.height));
        }
        if (env.quickPlayWorld != null) {
            if (!isWorldFolderName(env.quickPlayWorld)) throw new LaunchException("Invalid world name: " + env.quickPlayWorld);
            Collections.addAll(plan.gameArgs, "--quickPlaySingleplayer", env.quickPlayWorld);
        } else if (env.quickPlayServer != null) {
            String target;
            try {
                target = dev.craftxr.minecraft.servers.ServerList.parse(env.quickPlayServer).toString();
            } catch (IllegalArgumentException e) {
                throw new LaunchException("Invalid server address: " + env.quickPlayServer);
            }
            Collections.addAll(plan.gameArgs, "--quickPlayMultiplayer", target);
        }
        plan.secrets.add(session.accessToken);
        return plan;
    }

    // ---- libraries -------------------------------------------------------------------------------

    private static void addLibraries(Map<String, File> out, VersionJson v, File home) {
        for (VersionJson.Library lib : v.libraries) {
            if (lib.name == null || !LibraryRules.include(lib)) continue;
            String key = libraryKey(lib.name);
            if (out.containsKey(key)) continue;
            String path;
            if (lib.downloads != null && lib.downloads.artifact != null) {
                path = lib.downloads.artifact.path != null ? lib.downloads.artifact.path : Maven.path(lib.name);
            } else if (lib.downloads != null) {
                continue; // classifier-only (legacy natives)
            } else {
                path = Maven.path(lib.name); // Fabric style: name + url
            }
            out.put(key, new File(home, "libraries/" + path));
        }
    }

    /** group:artifact[:classifier] - the identity used to let a child profile override a parent library. */
    static String libraryKey(String name) {
        String[] p = name.split(":");
        if (p.length < 3) return name;
        return p.length > 3 ? p[0] + ":" + p[1] + ":" + p[3] : p[0] + ":" + p[1];
    }

    private static String libraryName(VersionJson child, VersionJson parent, String key) {
        for (VersionJson v : parent == null ? Collections.singletonList(child) : Arrays.asList(child, parent)) {
            for (VersionJson.Library l : v.libraries) {
                if (l.name != null && LibraryRules.include(l) && libraryKey(l.name).equals(key)) return l.name;
            }
        }
        return null;
    }

    // ---- arguments ------------------------------------------------------------------------------

    /** Strings stay; {"rules","value"} objects contribute their value when the rules allow it. */
    static List<String> flatten(List<JsonElement> entries) {
        List<String> out = new ArrayList<>();
        if (entries == null) return out;
        for (JsonElement e : entries) {
            if (e == null || e.isJsonNull()) continue;
            if (e.isJsonPrimitive()) {
                out.add(e.getAsString());
                continue;
            }
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            List<VersionJson.Rule> rules = o.has("rules")
                    ? new com.google.gson.Gson().fromJson(o.get("rules"), new TypeToken<List<VersionJson.Rule>>() {}.getType())
                    : null;
            if (!LibraryRules.allowed(rules)) continue;
            JsonElement value = o.get("value");
            if (value == null) continue;
            if (value.isJsonArray()) {
                for (JsonElement v : (JsonArray) value) out.add(v.getAsString());
            } else {
                out.add(value.getAsString());
            }
        }
        return out;
    }

    private static List<String> expand(List<JsonElement> entries, Map<String, String> vars) {
        List<String> out = new ArrayList<>();
        for (String s : flatten(entries)) {
            String v = substitute(s, vars);
            if (v != null) out.add(v);
        }
        return out;
    }

    /** A plain folder name under saves/ (no path separators, not "." or "..", not an option). */
    public static boolean isWorldFolderName(String s) {
        return s != null && !s.isEmpty() && s.length() <= 255 && !s.equals(".") && !s.equals("..")
                && !s.startsWith("-") && s.indexOf('/') < 0 && s.indexOf('\\') < 0 && s.indexOf('\0') < 0;
    }

    /** Game args come as "--flag value" pairs; a pair whose value is unknown or empty is dropped whole. */
    static List<String> gameArgs(List<String> tokens, Map<String, String> vars) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            String t = tokens.get(i);
            if (t.startsWith("--") && i + 1 < tokens.size() && !tokens.get(i + 1).startsWith("--")) {
                String v = substitute(tokens.get(++i), vars);
                if (v != null && !v.isEmpty()) {
                    out.add(t);
                    out.add(v);
                }
            } else {
                String v = substitute(t, vars);
                if (v != null && !v.isEmpty()) out.add(v);
            }
        }
        return out;
    }

    /** Replaces ${name} placeholders; returns null if any placeholder has no value. */
    static String substitute(String s, Map<String, String> vars) {
        Matcher m = PLACEHOLDER.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String v = vars.get(m.group(1));
            if (v == null) return null;
            m.appendReplacement(sb, Matcher.quoteReplacement(v));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static List<JsonElement> defaultJvmArgs() {
        List<JsonElement> l = new ArrayList<>();
        for (String s : new String[]{"-Djava.library.path=${natives_directory}", "-Dminecraft.launcher.brand=${launcher_name}",
                "-Dminecraft.launcher.version=${launcher_version}", "-cp", "${classpath}"}) {
            l.add(new com.google.gson.JsonPrimitive(s));
        }
        return l;
    }

    private static boolean hasProperty(List<String> args, String key) {
        for (String a : args) if (a.startsWith("-D" + key + "=")) return true;
        return false;
    }

    /** Replaces an existing -Dkey=… in place (so there is exactly one), or appends it. */
    static void setProperty(List<String> args, String key, String value) {
        String prefix = "-D" + key + "=";
        boolean done = false;
        for (int i = 0; i < args.size(); i++) {
            if (args.get(i).startsWith(prefix)) {
                if (done) {
                    args.remove(i--);
                } else {
                    args.set(i, prefix + value);
                    done = true;
                }
            }
        }
        if (!done) args.add(prefix + value);
    }
}
