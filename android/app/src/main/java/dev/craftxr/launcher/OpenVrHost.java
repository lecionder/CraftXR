package dev.craftxr.launcher;

import android.app.Activity;

import androidx.annotation.Nullable;

import java.io.File;

/**
 * Prepares libopenvr_api.so (OpenComposite + CraftXR glue, tools/build-opencomposite.ps1) in the
 * :game process before the JVM starts: Vivecraft's OpenVR calls become an OpenXR session, which needs
 * ART's JavaVM and the activity. The EGL half is handed over later from the render thread.
 */
final class OpenVrHost {
    static final String LIBRARY = "libopenvr_api.so";

    static {
        System.loadLibrary("craftxr");
    }

    private OpenVrHost() {}

    static boolean isAvailable(Activity activity) {
        return new File(activity.getApplicationInfo().nativeLibraryDir, LIBRARY).isFile();
    }

    /**
     * @param refreshRateHz display refresh rate to request (closest supported); 0 = runtime's highest
     * @param perfLevel     XR_EXT_performance_settings CPU/GPU level: 25 sustained low, 50 sustained high
     * @return null on success, otherwise an error message.
     */
    @Nullable
    static String init(Activity activity, int refreshRateHz, int perfLevel) {
        return nativeInit(activity, new File(activity.getApplicationInfo().nativeLibraryDir, LIBRARY).getPath(),
                refreshRateHz, perfLevel);
    }

    private static native String nativeInit(Activity activity, String libPath, int refreshRateHz, int perfLevel);
}
