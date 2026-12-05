package dev.craftxr.vr;

/**
 * Contract for the immersive runtime that hosts Minecraft + Vivecraft.
 *
 * Ownership rule: exactly one OpenXR session per process. In CraftXR that session is
 * created by Vivecraft's OpenXR backend inside the JVM (via LWJGL's OpenXR bindings);
 * this layer only prepares what Vivecraft needs (Android activity/JavaVM pointers for
 * XR_KHR_android_create_instance, the loader library, refresh rate, performance levels)
 * and reports lifecycle. See docs/ARCHITECTURE.md -> "VR runtime".
 */
public interface VrRuntime {
    enum State { IDLE, PREPARING, RUNNING, STOPPED, FAILED }

    interface Listener {
        void onStateChanged(State state, String detail);
    }

    State state();

    /** M5: load libopenxr_loader.so and export the pointers Vivecraft needs. */
    void prepare(Listener listener);

    void shutdown();
}
