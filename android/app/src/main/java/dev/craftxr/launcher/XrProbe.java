package dev.craftxr.launcher;

import android.app.Activity;

/**
 * Native OpenXR self-test (libcraftxr_xr.so, M5): loader -> Meta runtime -> instance -> GLES
 * session -> a few seconds of frames into the headset -> clean shutdown. Returns flat JSON.
 * Must run in the immersive GameActivity's process; it destroys its session before returning.
 */
final class XrProbe {
    static {
        System.loadLibrary("craftxr_xr");
    }

    private XrProbe() {}

    static native String nativeRun(Activity activity, int seconds);
}
