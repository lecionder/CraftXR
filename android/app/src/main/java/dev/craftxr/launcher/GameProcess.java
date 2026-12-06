package dev.craftxr.launcher;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Process;

import java.util.List;

/** The immersive game runs in its own process ({@code :game}); the launcher can see, resume and stop it. */
final class GameProcess {
    private GameProcess() {}

    static String processName(Context c) {
        return c.getPackageName() + ":game";
    }

    /** Pid of the running game process, or 0. */
    static int pid(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> procs = am == null ? null : am.getRunningAppProcesses();
        if (procs == null) return 0;
        String name = processName(c);
        for (ActivityManager.RunningAppProcessInfo p : procs) {
            if (name.equals(p.processName)) return p.pid;
        }
        return 0;
    }

    static boolean isRunning(Context c) {
        return pid(c) != 0;
    }

    /** Brings the game's task back to the front. Returns false if there is none. */
    static boolean resume(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return false;
        ComponentName game = new ComponentName(c, GameActivity.class);
        for (ActivityManager.AppTask t : am.getAppTasks()) {
            ActivityManager.RecentTaskInfo info = t.getTaskInfo();
            if (info != null && game.equals(info.baseActivity)) {
                t.moveToFront();
                return true;
            }
        }
        return false;
    }

    /**
     * Ends the game process. Minecraft cannot save first (it runs in that process's JVM), so progress since its
     * last autosave is lost; the UI says so.
     */
    static boolean stop(Context c) {
        int pid = pid(c);
        if (pid == 0) return false;
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ComponentName game = new ComponentName(c, GameActivity.class);
            for (ActivityManager.AppTask t : am.getAppTasks()) {
                ActivityManager.RecentTaskInfo info = t.getTaskInfo();
                if (info != null && game.equals(info.baseActivity)) t.finishAndRemoveTask();
            }
        }
        Process.killProcess(pid); // same app, same uid: allowed
        return true;
    }
}
