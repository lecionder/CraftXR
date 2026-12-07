// Compile-time stub (never packaged): the real class comes from the game at runtime.
package org.vivecraft.api.client;

import org.vivecraft.api.data.VRPose;

/** Vivecraft public client API. */
public interface VRClientAPI {
    static VRClientAPI instance() { throw new AssertionError(); }

    boolean isVRActive();

    VRPose getWorldRenderPose();

    float getWorldScale();

    boolean isLeftHanded();

    void triggerHapticPulse(org.vivecraft.api.data.VRBodyPart part, float durationSeconds, float frequency, float amplitude, float delaySeconds);
}
