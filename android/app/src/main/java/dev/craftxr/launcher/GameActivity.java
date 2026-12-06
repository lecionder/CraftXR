package dev.craftxr.launcher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.view.WindowManager;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import dev.craftxr.core.CraftXRPaths;
import dev.craftxr.core.LaunchContract;
import dev.craftxr.core.Log;
import dev.craftxr.core.runtime.JavaRuntime;
import dev.craftxr.core.runtime.JavaRuntimes;
import dev.craftxr.core.runtime.RuntimeInstaller;
import dev.craftxr.minecraft.auth.Account;
import dev.craftxr.minecraft.install.InstallPlanner;
import dev.craftxr.minecraft.launch.LaunchPlan;
import dev.craftxr.minecraft.launch.LaunchPlanner;
import dev.craftxr.minecraft.launch.GameTuning;
import dev.craftxr.minecraft.launch.ToolsMod;
import dev.craftxr.minecraft.launch.VivecraftDefaults;

/**
 * Immersive activity (VR intent category, ":game" process).
 *
 * Modes (see {@link LaunchContract}):
 * - transition: proves the 2D -> immersive -> 2D handoff (M1).
 * - jvm-probe: boots the downloaded JRE through libcraftxr.so and runs the self-test program,
 *   writes the result for the launcher, then returns to the panel (M4).
 * - game: Minecraft + Fabric (+ Vivecraft) from an installed instance, planned by LaunchPlanner.
 *   The account (and its access token) is read from the encrypted store in this process; the
 *   launcher refreshes it just before the handoff, so the token never travels in the intent.
 * When this activity finishes its process is killed, so all JVM/GL state is discarded.
 */
public final class GameActivity extends Activity {
    public static final String ACTION_PLAY = "dev.craftxr.action.PLAY";
    private static final String TAG = "GameActivity";
    private static final String PROBE_ASSET = "probe.jar";
    private static final String PROBE_MAIN = "dev.craftxr.probe.Probe";
    private static final String LWJGL_ASSETS = "lwjgl";
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LaunchContract.Request req;
        try {
            req = LaunchContract.decode(getIntent().getStringExtra(LaunchContract.EXTRA_REQUEST));
        } catch (IllegalArgumentException e) {
            Log.e(TAG, "Rejected launch", e);
            returnToLauncher();
            return;
        }
        String mode = LaunchContract.modeOf(req);
        Log.i(TAG, "Immersive activity up (pid " + android.os.Process.myPid() + ") for Minecraft "
                + req.minecraftVersion + ", mode=" + mode);

        switch (mode) {
            case LaunchContract.MODE_TRANSITION:
                handler.postDelayed(this::returnToLauncher, 4000);
                break;
            case LaunchContract.MODE_JVM_PROBE:
                Thread t = new Thread(() -> {
                    runProbe(req);
                    handler.post(this::returnToLauncher);
                }, "craftxr-jvm-probe");
                t.start();
                break;
            case LaunchContract.MODE_GAME:
                Thread g = new Thread(() -> {
                    runGame(req);
                    handler.post(this::returnToLauncher);
                }, "craftxr-game");
                g.start();
                break;
            default:
                Log.w(TAG, "Unknown launch mode " + mode);
                returnToLauncher();
        }
    }

    /** Runs on a background thread; always leaves a result file for the launcher. */
    private void runProbe(LaunchContract.Request req) {
        CraftXRPaths paths = CraftXRApp.get().paths();
        File result = paths.jvmProbeResult();
        //noinspection ResultOfMethodCallIgnored
        result.delete();
        long t0 = System.currentTimeMillis();
        String xr = runXrProbe();
        String gl = runGlProbe(paths);
        int code;
        String error = null;
        try {
            JavaRuntime rt = JavaRuntimes.JRE_21;
            RuntimeInstaller installer = new RuntimeInstaller(paths.runtimesDir());
            if (!installer.isInstalled(rt)) throw new IOException(rt + " is not installed");
            File home = installer.dir(rt);
            File probeDir = new File(getCacheDir(), "probe");
            StringBuilder classPath = new StringBuilder(copyAsset(PROBE_ASSET, probeDir).getPath());
            String[] lwjglJars = getAssets().list(LWJGL_ASSETS);
            if (lwjglJars != null) {
                for (String name : lwjglJars) {
                    classPath.append(':').append(copyAsset(LWJGL_ASSETS + "/" + name, probeDir).getPath());
                }
            }
            String nativeDir = getApplicationInfo().nativeLibraryDir;
            boolean lwjgl = lwjglJars != null && lwjglJars.length > 0
                    && new File(nativeDir, "liblwjgl.so").isFile() && new File(nativeDir, "libmobileglues.so").isFile();
            File tmp = new File(getCacheDir(), "jvm-tmp");
            if (!tmp.isDirectory() && !tmp.mkdirs()) throw new IOException("Cannot create " + tmp);
            File logFile = CraftXRApp.get().logFile();

            List<String> probeArgs = new ArrayList<>(java.util.Arrays.asList(result.getPath(), "net"));
            if (lwjgl) {
                probeArgs.add("lwjgl");
                // Fonts and audio: LWJGL dlopen()s these (tools/build-lwjgl.ps1).
                if (new File(nativeDir, "libfreetype.so").isFile()) probeArgs.add("freetype");
                if (new File(nativeDir, "libopenal.so").isFile()) probeArgs.add("openal");
                // Vivecraft's VR path: LWJGL openvr -> OpenComposite -> OpenXR (tools/build-opencomposite.ps1).
                if (OpenVrHost.isAvailable(this) && new File(nativeDir, "liblwjgl_openvr.so").isFile()) {
                    String vrErr = OpenVrHost.init(this, req.refreshRateHz, req.perfLevel);
                    if (vrErr == null) probeArgs.add("openvr");
                    else Log.w(TAG, "OpenVR host setup failed: " + vrErr);
                }
            }
            String libPath = home + "/lib:" + home + "/lib/server:" + nativeDir;
            List<String> opts = new ArrayList<>();
            opts.add("-Djava.home=" + home);
            opts.add("-Djava.class.path=" + classPath);
            opts.add("-Djava.library.path=" + nativeDir);
            // LWJGL: natives come from the APK; GLFW is CraftXR's EGL implementation, GL is MobileGlues.
            opts.add("-Dorg.lwjgl.librarypath=" + nativeDir);
            opts.add("-Dorg.lwjgl.glfw.libname=" + nativeDir + "/libglfw.so");
            opts.add("-Dorg.lwjgl.opengl.libname=" + nativeDir + "/libmobileglues.so");
            opts.add("-Dorg.lwjgl.freetype.libname=" + nativeDir + "/libfreetype.so");
            opts.add("-Dorg.lwjgl.openal.libname=" + nativeDir + "/libopenal.so");
            opts.add("-Dorg.lwjgl.openvr.libname=" + nativeDir + "/" + OpenVrHost.LIBRARY);
            opts.add("-Dorg.lwjgl.system.allocator=system");
            opts.add("-Dorg.lwjgl.util.DebugLoader=true");
            opts.add("-Djava.io.tmpdir=" + tmp);
            opts.add("-Duser.home=" + getFilesDir());
            opts.add("-Dfile.encoding=UTF-8");
            opts.add("-Xms128M");
            opts.add("-Xmx" + Math.max(256, Math.min(req.memoryMb, 2048)) + "M");
            opts.add("-XX:ErrorFile=" + new File(paths.logDir(), "game/hs_err_pid%p.log"));
            Log.i(TAG, "Booting " + rt + " from " + home + " with " + opts);

            String[] err = new String[1];
            code = JvmBridge.nativeRun(home.getPath(), libPath, opts.toArray(new String[0]), PROBE_MAIN,
                    probeArgs.toArray(new String[0]), logFile == null ? null : logFile.getPath(), err);
            error = err[0];
            Log.i(TAG, "JVM probe returned " + code + (error != null ? " (" + error + ")" : ""));
        } catch (Throwable e) {
            Log.e(TAG, "JVM probe could not start", e);
            code = -100;
            error = e.toString();
        }
        writeResult(result, code, error, new String[]{xr, gl}, System.currentTimeMillis() - t0);
    }

    private File copyAsset(String asset, File dir) throws IOException {
        File f = new File(dir, asset.substring(asset.lastIndexOf('/') + 1));
        try (InputStream in = getAssets().open(asset)) {
            RuntimeInstaller.copy(in, f);
        }
        return f;
    }

    /**
     * Starts Minecraft + Fabric in this process's JVM (flat window through GLFW/MobileGlues;
     * VR arrives with Vivecraft's OpenXR backend in M5). Always leaves a session result file.
     */
    private void runGame(LaunchContract.Request req) {
        CraftXRApp app = CraftXRApp.get();
        CraftXRPaths paths = app.paths();
        File result = paths.gameResult();
        //noinspection ResultOfMethodCallIgnored
        result.delete();
        long t0 = System.currentTimeMillis();
        int code;
        String error = null;
        try {
            boolean devOffline = BuildConfig.DEBUG && req.devOfflineName != null;
            Account account = devOffline ? null : app.accounts().current();
            if (!devOffline && (account == null || !account.mcTokenValid(System.currentTimeMillis()))) {
                throw new LaunchPlanner.LaunchException("Your Minecraft session expired. Sign in again from the launcher.");
            }
            InstallPlanner.InstanceMarker marker = InstallPlanner.readMarker(
                    new File(paths.instanceDir(req.instanceId), InstallPlanner.INSTANCE_MARKER_NAME));
            if (marker == null || marker.fabricProfileId == null) {
                throw new LaunchPlanner.LaunchException("Minecraft " + req.minecraftVersion + " is not installed in this instance yet.");
            }
            JavaRuntime rt = JavaRuntimes.forRequirement(marker.javaMajor);
            RuntimeInstaller installer = new RuntimeInstaller(paths.runtimesDir());
            if (rt == null || !installer.isInstalled(rt)) {
                throw new LaunchPlanner.LaunchException("The Java " + marker.javaMajor + " runtime is not installed. Install the instance again.");
            }
            File home = installer.dir(rt);
            String nativeDir = getApplicationInfo().nativeLibraryDir;
            File mgDir = new File(paths.external, "mobileglues");
            if (!mgDir.isDirectory() && !mgDir.mkdirs()) Log.w(TAG, "Cannot create " + mgDir);
            Os.setenv("MG_DIR_PATH", mgDir.getPath(), true); // read by libmobileglues when LWJGL loads it

            LaunchPlanner.Environment env = new LaunchPlanner.Environment();
            env.minecraftHome = paths.minecraftHome();
            env.gameDir = paths.instanceDir(req.instanceId);
            env.javaHome = home;
            env.nativeDir = nativeDir;
            env.tmpDir = new File(getCacheDir(), "jvm-tmp");
            env.userHome = getFilesDir();
            env.errorFile = new File(paths.logDir(), "game/hs_err_pid%p.log");
            env.memoryMb = Math.max(1024, req.memoryMb);
            env.launcherVersion = BuildConfig.VERSION_NAME;
            if (req.quickPlayWorld != null && LaunchPlanner.isWorldFolderName(req.quickPlayWorld)
                    && new File(env.gameDir, "saves/" + req.quickPlayWorld + "/level.dat").isFile()) {
                env.quickPlayWorld = req.quickPlayWorld; // opens straight into this world
                Log.i(TAG, "Quick play: " + req.quickPlayWorld);
            } else if (req.quickPlayServer != null) {
                env.quickPlayServer = req.quickPlayServer; // checked again by LaunchPlanner
                Log.i(TAG, "Quick play server: " + req.quickPlayServer);
            }
            if (!env.tmpDir.isDirectory() && !env.tmpDir.mkdirs()) throw new IOException("Cannot create " + env.tmpDir);
            LaunchPlanner.Session session = new LaunchPlanner.Session();
            if (devOffline) {
                // Debug-only offline session (singleplayer): name-derived UUID as vanilla uses offline, no token.
                Log.w(TAG, "DEV: offline session as " + req.devOfflineName);
                session.playerName = req.devOfflineName;
                session.uuid = java.util.UUID.nameUUIDFromBytes(("OfflinePlayer:" + req.devOfflineName)
                        .getBytes(StandardCharsets.UTF_8)).toString();
                session.accessToken = "0";
                session.userType = "legacy";
            } else {
                session.playerName = account.name;
                session.uuid = account.dashedUuid();
                session.accessToken = account.mcAccessToken;
            }

            LaunchPlan plan = LaunchPlanner.plan(marker.fabricProfileId, session, env);
            if (!plan.missing.isEmpty()) {
                Log.w(TAG, "Missing game files: " + plan.missing);
                throw new LaunchPlanner.LaunchException(plan.missing.size() + " game files are missing (first: "
                        + plan.missing.get(0).getName() + "). Install the instance again to repair it.");
            }
            if (OpenVrHost.isAvailable(this)) {
                String vrErr = OpenVrHost.init(this, req.refreshRateHz, req.perfLevel);
                if (vrErr != null) Log.w(TAG, "OpenVR host setup failed (Vivecraft will stay flat): " + vrErr);
            }
            Log.i(TAG, "Launching " + plan + " with JVM options " + plan.jvmArgs);
            String libPath = home + "/lib:" + home + "/lib/server:" + nativeDir;
            if (VivecraftDefaults.ensure(env.gameDir)) Log.i(TAG, "Vivecraft: new instance starts in VR");
            try {
                boolean tools = ToolsMod.sync(env.gameDir, marker.minecraftVersion, () -> getAssets().open(ToolsMod.FILE));
                Log.i(TAG, "CraftXR Tools (F3 menu): " + (tools ? "installed" : "not used for " + marker.minecraftVersion));
            } catch (IOException e) {
                Log.w(TAG, "Could not update CraftXR Tools", e); // play without the F3 menu
            }
            try {
                List<String> tuned = GameTuning.apply(env.gameDir, req.vivecraft, req.gameOptions);
                if (!tuned.isEmpty()) Log.i(TAG, "Launcher settings applied to the game: " + tuned);
            } catch (IOException e) {
                Log.w(TAG, "Could not apply launcher settings to the game configs", e); // play anyway
            }
            int cd = JvmBridge.nativeChdir(env.gameDir.getPath()); // Minecraft uses paths relative to the game dir
            if (cd != 0) throw new IOException("Cannot enter " + env.gameDir + " (errno " + cd + ")");
            File logFile = app.logFile();
            String[] err = new String[1];
            code = JvmBridge.nativeRun(home.getPath(), libPath, plan.jvmArgs.toArray(new String[0]), plan.mainClass,
                    plan.gameArgs.toArray(new String[0]), logFile == null ? null : logFile.getPath(), err);
            error = err[0];
            Log.i(TAG, "Minecraft exited with " + code + (error != null ? " (" + error + ")" : ""));
        } catch (LaunchPlanner.LaunchException e) {
            Log.w(TAG, "Cannot launch: " + e.getMessage());
            code = -200;
            error = e.getMessage();
        } catch (Throwable e) {
            Log.e(TAG, "Game launch failed", e);
            code = -100;
            error = e.toString();
        }
        JsonObject o = new JsonObject();
        o.addProperty("minecraftVersion", req.minecraftVersion);
        o.addProperty("instanceId", req.instanceId);
        o.addProperty("exitCode", code);
        if (error != null) o.addProperty("error", error);
        o.addProperty("wallMs", System.currentTimeMillis() - t0);
        try {
            File parent = result.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
            Files.write(result.toPath(), new Gson().toJson(o).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.e(TAG, "Cannot write session result", e);
        }
    }

    /** OpenXR session + a few frames into the headset (M5). Runs first, with no JVM or GL layer loaded. */
    private String runXrProbe() {
        try {
            String json = XrProbe.nativeRun(this, 4);
            Log.i(TAG, "XR probe: " + json);
            return json;
        } catch (Throwable e) {
            Log.e(TAG, "XR probe failed", e);
            return "{\"xrOk\":false,\"xrError\":\"" + e.getClass().getSimpleName() + "\"}";
        }
    }

    /** Desktop GL through MobileGlues; runs before the JVM so a GL crash is easy to attribute. */
    private String runGlProbe(CraftXRPaths paths) {
        File mgDir = new File(paths.external, "mobileglues");
        if (!mgDir.isDirectory() && !mgDir.mkdirs()) Log.w(TAG, "Cannot create " + mgDir);
        if (!new File(getApplicationInfo().nativeLibraryDir, "libmobileglues.so").isFile()) {
            return "{\"glOk\":false,\"glError\":\"libmobileglues.so not bundled (run tools/build-mobileglues.ps1)\"}";
        }
        try {
            String json = JvmBridge.nativeGlProbe(mgDir.getPath());
            Log.i(TAG, "GL probe: " + json);
            return json;
        } catch (Throwable e) {
            Log.e(TAG, "GL probe failed", e);
            return "{\"glOk\":false,\"glError\":\"" + e.getClass().getSimpleName() + "\"}";
        }
    }

    /** Adds the native exit code (and boot error) to what the probe wrote, or creates the file. */
    private static void writeResult(File result, int code, String error, String[] stageJson, long wallMs) {
        Gson gson = new Gson();
        JsonObject o = null;
        try {
            if (result.isFile()) {
                o = gson.fromJson(new String(Files.readAllBytes(result.toPath()), StandardCharsets.UTF_8), JsonObject.class);
            }
        } catch (Exception e) {
            Log.w(TAG, "Unreadable probe result", e);
        }
        if (o == null) {
            o = new JsonObject();
            o.addProperty("ok", false);
        }
        if (code != 0) o.addProperty("ok", false);
        for (String json : stageJson) {
            try {
                JsonObject stage = gson.fromJson(json, JsonObject.class);
                if (stage == null) continue;
                for (String k : stage.keySet()) o.add(k, stage.get(k));
                // Each native stage reports <prefix>Ok (glOk, xrOk); any false fails the whole test.
                for (String k : stage.keySet()) {
                    if (k.endsWith("Ok") && !stage.get(k).getAsBoolean()) o.addProperty("ok", false);
                }
            } catch (Exception e) {
                Log.w(TAG, "Unreadable stage result: " + json, e);
                o.addProperty("ok", false);
            }
        }
        o.addProperty("exitCode", code);
        if (error != null) o.addProperty("bootError", error);
        o.addProperty("wallMs", wallMs);
        try {
            File parent = result.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
            Files.write(result.toPath(), gson.toJson(o).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.e(TAG, "Cannot write probe result", e);
        }
    }

    private void returnToLauncher() {
        Log.i(TAG, "Returning to launcher panel");
        Intent back = new Intent(this, LauncherActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(back);
        finish();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
        // The game process owns nothing the launcher needs; ending it frees all JVM/GL state.
        if (isFinishing()) android.os.Process.killProcess(android.os.Process.myPid());
    }
}
