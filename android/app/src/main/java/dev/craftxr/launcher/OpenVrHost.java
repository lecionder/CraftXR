package dev.craftxr.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import dev.craftxr.core.Log;

/**
 * Prepares libopenvr_api.so (OpenComposite + CraftXR glue, tools/build-opencomposite.ps1) in the :game process
 * before the JVM starts. Vivecraft's OpenVR calls become an OpenXR session, which needs ART's JavaVM and an
 * activity. The game boots in {@link GameService} behind the launcher panel, so the activity comes late: when
 * Vivecraft connects, OpenComposite calls {@link #awaitActivity()} (from native code), which starts
 * {@link GameActivity} and waits for it to {@link #attach} itself. The EGL half is handed over later from the
 * render thread.
 */
final class OpenVrHost {
    static final String LIBRARY = "libopenvr_api.so";
    private static final String TAG = "OpenVrHost";
    /** Horizon OS takes a moment to switch to an immersive activity; past this the game stays flat. */
    private static final long ACTIVITY_TIMEOUT_S = 30;

    static {
        System.loadLibrary("craftxr");
    }

    private static Context appContext;
    private static volatile String launchRequest;
    private static final CountDownLatch attached = new CountDownLatch(1);

    private OpenVrHost() {}

    static boolean isAvailable(Context c) {
        return new File(c.getApplicationInfo().nativeLibraryDir, LIBRARY).isFile();
    }

    /**
     * @param request       the encoded launch request, passed on to GameActivity when VR starts
     * @param refreshRateHz display refresh rate to request (closest supported); 0 = runtime's highest
     * @param perfLevel     XR_EXT_performance_settings CPU/GPU level: 25 sustained low, 50 sustained high
     * @return null on success, otherwise an error message.
     */
    @Nullable
    static String init(Context c, String request, int refreshRateHz, int perfLevel) {
        appContext = c.getApplicationContext();
        launchRequest = request;
        return nativeInit(new File(c.getApplicationInfo().nativeLibraryDir, LIBRARY).getPath(), refreshRateHz, perfLevel);
    }

    /** GameActivity, once created: hands itself to OpenComposite. */
    @Nullable
    static String attach(Activity activity) {
        String err = nativeAttachActivity(activity);
        if (err == null) attached.countDown();
        return err;
    }

    static boolean isAttached() {
        return attached.getCount() == 0;
    }

    /** Starts the immersive activity (from any process state the app is allowed to start activities in). */
    static void startActivity(Context c, String request) {
        Intent i = new Intent(c, GameActivity.class)
                .setAction(GameActivity.ACTION_PLAY)
                .putExtra(dev.craftxr.core.LaunchContract.EXTRA_REQUEST, request)
                .putExtra(GameActivity.EXTRA_ATTACH, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    /**
     * Called by native code on the game's render thread when Vivecraft connects (OpenComposite is about to create
     * the OpenXR instance). Starts GameActivity unless it is already there and waits for it.
     */
    @SuppressWarnings("unused") // native
    static boolean awaitActivity() {
        if (isAttached()) return true;
        Context c = appContext;
        String req = launchRequest;
        if (c == null || req == null) return false;
        Log.i(TAG, "VR is starting: opening the immersive activity");
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                startActivity(c, req);
            } catch (RuntimeException e) {
                Log.e(TAG, "Cannot start the immersive activity", e);
            }
        });
        try {
            boolean ok = attached.await(ACTIVITY_TIMEOUT_S, TimeUnit.SECONDS);
            if (!ok) Log.w(TAG, "The immersive activity did not appear within " + ACTIVITY_TIMEOUT_S + " s");
            return ok;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static native String nativeInit(String libPath, int refreshRateHz, int perfLevel);

    private static native String nativeAttachActivity(Activity activity);
}
