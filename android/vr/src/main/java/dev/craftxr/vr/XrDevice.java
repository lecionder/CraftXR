package dev.craftxr.vr;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

/** Detects whether we run on a Meta Horizon OS headset (vs. a phone/emulator during development). */
public final class XrDevice {
    private XrDevice() {}

    public static boolean isMetaHeadset() {
        return "Oculus".equalsIgnoreCase(Build.MANUFACTURER) || "Meta".equalsIgnoreCase(Build.MANUFACTURER);
    }

    public static boolean hasHeadTracking(Context ctx) {
        return ctx.getPackageManager().hasSystemFeature("android.hardware.vr.headtracking");
    }

    /** Human-readable device label for diagnostics. */
    public static String describe() {
        return Build.MANUFACTURER + " " + Build.MODEL + " (API " + Build.VERSION.SDK_INT + ")";
    }

    /** True when the immersive (OpenXR) path can be attempted on this device. */
    public static boolean immersiveSupported(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        return isMetaHeadset() && pm.hasSystemFeature("android.hardware.vr.headtracking");
    }
}
