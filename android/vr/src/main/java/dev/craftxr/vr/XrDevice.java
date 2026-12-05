package dev.craftxr.vr;

import android.content.Context;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Detects whether we run on a Meta Horizon OS headset (vs. a phone/emulator during development).
 *
 * Note: on a Quest 3S (Horizon OS, API 34) {@code hasSystemFeature("android.hardware.vr.headtracking")}
 * returns false even though immersive activities work (verified on device 2026-12-06), so the
 * manufacturer and Oculus/Meta-prefixed system features are used instead.
 */
public final class XrDevice {
    private XrDevice() {}

    public static boolean isMetaHeadset() {
        String m = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(Locale.ROOT);
        return m.equals("oculus") || m.equals("meta");
    }

    /** Oculus/Meta-specific system features this device declares (diagnostics). */
    public static List<String> metaFeatures(Context ctx) {
        List<String> out = new ArrayList<>();
        FeatureInfo[] all = ctx.getPackageManager().getSystemAvailableFeatures();
        if (all == null) return out;
        for (FeatureInfo f : all) {
            if (f.name == null) continue;
            String n = f.name.toLowerCase(Locale.ROOT);
            if (n.startsWith("oculus.") || n.startsWith("com.oculus") || n.startsWith("horizonos")
                    || n.startsWith("com.meta") || n.contains("vr.headtracking")) {
                out.add(f.name);
            }
        }
        return out;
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
        return isMetaHeadset() || pm.hasSystemFeature("android.hardware.vr.headtracking") || !metaFeatures(ctx).isEmpty();
    }
}
