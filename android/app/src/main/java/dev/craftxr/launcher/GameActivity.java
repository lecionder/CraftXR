package dev.craftxr.launcher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;

import dev.craftxr.core.LaunchContract;
import dev.craftxr.core.Log;

/**
 * Immersive activity (VR intent category, ":game" process).
 *
 * Milestone 1: proves the 2D -> immersive -> 2D handoff only. It validates the launch
 * request, holds briefly, then finishes so Horizon OS brings the launcher panel back.
 * Milestone 4/5 replace the body with: start JVM -> Fabric -> Vivecraft (which creates
 * the OpenXR session against this activity) -> on JVM exit, finish + kill this process.
 */
public final class GameActivity extends Activity {
    public static final String ACTION_PLAY = "dev.craftxr.action.PLAY";
    private static final String TAG = "GameActivity";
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
        Log.i(TAG, "Immersive activity up (pid " + android.os.Process.myPid() + ") for Minecraft "
                + req.minecraftVersion + ", test=" + req.transitionTestOnly);

        if (req.transitionTestOnly) {
            handler.postDelayed(this::returnToLauncher, 4000);
        } else {
            Log.w(TAG, "Game runtime not integrated yet (Milestone 4/5)");
            returnToLauncher();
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
