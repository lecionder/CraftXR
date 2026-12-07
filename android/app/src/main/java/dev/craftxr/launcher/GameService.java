package dev.craftxr.launcher;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.system.Os;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import dev.craftxr.core.CraftXRPaths;
import dev.craftxr.core.LaunchContract;
import dev.craftxr.core.Log;
import dev.craftxr.core.runtime.JavaRuntime;
import dev.craftxr.core.runtime.JavaRuntimes;
import dev.craftxr.core.runtime.RuntimeInstaller;
import dev.craftxr.minecraft.auth.Account;
import dev.craftxr.minecraft.install.InstallPlanner;
import dev.craftxr.minecraft.launch.GameTuning;
import dev.craftxr.minecraft.launch.LaunchPlan;
import dev.craftxr.minecraft.launch.LaunchPlanner;
import dev.craftxr.minecraft.launch.ToolsMod;
import dev.craftxr.minecraft.launch.VivecraftDefaults;

/**
 * Runs Minecraft in the {@code :game} process without an activity, so the game boots behind the launcher panel
 * (which shows its progress, see LoadingPane) instead of in front of a black immersive view. GLFW renders into
 * a pbuffer, so nothing here needs a window. When Vivecraft connects, OpenComposite asks {@link OpenVrHost} for
 * the immersive activity and {@link GameActivity} opens; the XR session is still created only by Vivecraft.
 *
 * <p>The launcher binds to this service while it shows the loading screen, which keeps the process at
 * foreground priority. When the game ends, the session result is written and the process ends.
 */
public final class GameService extends Service {
    private static final String TAG = "GameService";
    private static volatile boolean running;
    private final Handler main = new Handler(Looper.getMainLooper());

    static boolean isRunning() {
        return running;
    }

    static void start(Context c, String encodedRequest) {
        c.startService(new Intent(c, GameService.class).putExtra(LaunchContract.EXTRA_REQUEST, encodedRequest));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // Created without a launch request (e.g. Android restarting it after the game was closed): end this
        // process instead of leaving an empty one the launcher would take for a running game.
        main.postDelayed(() -> {
            if (!running) {
                Log.w(TAG, "Started without a game to run; ending the process");
                stopSelf();
                android.os.Process.killProcess(android.os.Process.myPid());
            }
        }, 3000);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return new Binder(); // binding only raises the process priority
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String encoded = intent == null ? null : intent.getStringExtra(LaunchContract.EXTRA_REQUEST);
        if (running || encoded == null) return START_NOT_STICKY; // one game per process
        LaunchContract.Request req;
        try {
            req = LaunchContract.decode(encoded);
        } catch (IllegalArgumentException e) {
            Log.e(TAG, "Rejected launch", e);
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        Log.i(TAG, "Game booting in the background (pid " + android.os.Process.myPid() + ") for Minecraft "
                + req.minecraftVersion);
        new Thread(() -> {
            runGame(req, encoded);
            main.post(this::gameEnded);
        }, "craftxr-game").start();
        return START_NOT_STICKY;
    }

    /** The JVM returned: leave VR if it is up, else bring the panel forward; then end the process. */
    private void gameEnded() {
        running = false;
        GameActivity activity = GameActivity.current;
        if (activity != null) {
            activity.gameEnded(); // its onDestroy ends the process
            return;
        }
        Log.i(TAG, "Game ended before VR started; back to the launcher");
        startActivity(new Intent(this, LauncherActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        stopSelf();
        main.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 500);
    }

    /**
     * Starts Minecraft + Fabric in this process's JVM (GLFW/MobileGlues render offscreen; VR arrives with
     * Vivecraft through OpenComposite). Always leaves a session result file.
     */
    private void runGame(LaunchContract.Request req, String encodedRequest) {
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
            env.timeZone = gmtOffsetId(); // in-game clocks show the headset's local time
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
                String vrErr = OpenVrHost.init(this, encodedRequest, req.refreshRateHz, req.perfLevel);
                if (vrErr != null) Log.w(TAG, "OpenVR host setup failed (Vivecraft will stay flat): " + vrErr);
            } else {
                Log.w(TAG, "No OpenVR library: opening the immersive activity now (the game stays flat)");
                main.post(() -> OpenVrHost.startActivity(this, encodedRequest));
            }
            Log.i(TAG, "Launching " + plan + " with JVM options " + plan.jvmArgs);
            String libPath = home + "/lib:" + home + "/lib/server:" + nativeDir;
            if (VivecraftDefaults.ensure(env.gameDir)) Log.i(TAG, "Vivecraft: new instance starts in VR");
            try {
                boolean tools = ToolsMod.sync(env.gameDir, marker.minecraftVersion, req.craftxrMods,
                        () -> getAssets().open(ToolsMod.FILE));
                Log.i(TAG, "CraftXR Tools (CraftXR Menu): " + (tools ? "installed"
                        : !req.craftxrMods ? "turned off in settings" : "not used for " + marker.minecraftVersion));
            } catch (IOException e) {
                Log.w(TAG, "Could not update CraftXR Tools", e); // play without the F3 menu
            }
            try {
                List<String> tuned = GameTuning.apply(env.gameDir, req.vivecraft, req.gameOptions);
                if (!tuned.isEmpty()) Log.i(TAG, "Launcher settings applied to the game: " + tuned);
            } catch (IOException e) {
                Log.w(TAG, "Could not apply launcher settings to the game configs", e); // play anyway
            }
            if (req.autoBackup) {
                // Alongside the game's boot (it opens no world for the first ~25 s) instead of before it. A backup
                // the game wrote into while it was being copied is dropped by autoBackup.
                File backupDir = env.gameDir;
                Thread backup = new Thread(() -> {
                    long b0 = System.currentTimeMillis();
                    try {
                        List<String> saved = dev.craftxr.minecraft.WorldBackups.autoBackup(backupDir, AUTO_BACKUPS_KEPT, b0);
                        if (!saved.isEmpty()) Log.i(TAG, "Automatic world backups: " + saved + " in "
                                + (System.currentTimeMillis() - b0) + " ms");
                    } catch (IOException | RuntimeException e) {
                        Log.w(TAG, "Automatic world backup failed (playing anyway)", e);
                    }
                }, "craftxr-backup");
                backup.setDaemon(true);
                backup.setPriority(Thread.MIN_PRIORITY);
                backup.start();
            }
            refreshHz = req.refreshRateHz;
            startPlayClock(env.gameDir, t0);
            int cd = JvmBridge.nativeChdir(env.gameDir.getPath()); // Minecraft uses paths relative to the game dir
            if (cd != 0) throw new IOException("Cannot enter " + env.gameDir + " (errno " + cd + ")");
            File logFile = app.logFile();
            String[] err = new String[1];
            code = JvmBridge.nativeRun(home.getPath(), libPath, plan.jvmArgs.toArray(new String[0]), plan.mainClass,
                    plan.gameArgs.toArray(new String[0]), logFile == null ? null : logFile.getPath(), err);
            error = err[0];
            stopPlayClock();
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
        stopPlayClock();
        JsonObject o = new JsonObject();
        o.addProperty("minecraftVersion", req.minecraftVersion);
        o.addProperty("instanceId", req.instanceId);
        o.addProperty("exitCode", code);
        if (error != null) o.addProperty("error", error);
        o.addProperty("wallMs", System.currentTimeMillis() - t0);
        o.addProperty("startedAt", t0);
        try {
            File parent = result.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
            Files.write(result.toPath(), new Gson().toJson(o).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.e(TAG, "Cannot write session result", e);
        }
    }

    /** Automatic backups kept per world (manual backups are never removed). */
    static final int AUTO_BACKUPS_KEPT = 3;
    private java.util.Timer playClock;
    private volatile int refreshHz;

    /** Play time: the session's end is written every 30 s, so quitting from the Quest menu (a kill) loses little. */
    private void startPlayClock(File gameDir, long start) {
        playClock = new java.util.Timer("craftxr-playtime", true);
        playClock.scheduleAtFixedRate(new java.util.TimerTask() {
            @Override
            public void run() {
                try {
                    dev.craftxr.minecraft.PlayStats.touch(gameDir, start, System.currentTimeMillis());
                } catch (IOException e) {
                    Log.w(TAG, "Cannot record play time", e);
                }
                writeDeviceStatus(gameDir);
            }
        }, 0, 30_000);
    }

    /**
     * Battery level for CraftXR Tools' wrist panel ({@code config/craftxr-device.txt}): the JVM cannot ask Android
     * itself. Two numbers, nothing else.
     */
    private void writeDeviceStatus(File gameDir) {
        try {
            android.os.BatteryManager bm = (android.os.BatteryManager) getSystemService(BATTERY_SERVICE);
            if (bm == null) return;
            int pct = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
            boolean charging = bm.isCharging();
            File dir = new File(gameDir, "config");
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            File tmp = new File(dir, "craftxr-device.txt.tmp");
            Files.write(tmp.toPath(), ("battery=" + pct + "\ncharging=" + (charging ? 1 : 0) + "\nrefresh=" + refreshHz + "\n")
                    .getBytes(StandardCharsets.UTF_8));
            if (!tmp.renameTo(new File(dir, "craftxr-device.txt"))) //noinspection ResultOfMethodCallIgnored
                tmp.delete();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Cannot write device status", e);
        }
    }

    private void stopPlayClock() {
        java.util.Timer t = playClock;
        if (t == null) return;
        t.cancel();
        playClock = null;
    }

    /** "GMT+03:00" for the headset's current offset: works even if the game's Java has no time zone database. */
    static String gmtOffsetId() {
        int minutes = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000;
        int a = Math.abs(minutes);
        return String.format(java.util.Locale.ROOT, "GMT%s%02d:%02d", minutes < 0 ? "-" : "+", a / 60, a % 60);
    }
}
