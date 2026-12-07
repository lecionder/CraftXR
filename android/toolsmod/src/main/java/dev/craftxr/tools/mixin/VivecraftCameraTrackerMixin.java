package dev.craftxr.tools.mixin;

import dev.craftxr.tools.CraftXRTools;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vivecraft's camera tracker switches the camera off whenever it decides it is "inactive"; while the CraftXR Camera
 * is open it owns the camera, so that is skipped (and the first time, logged with where it came from).
 */
@Pseudo
@Mixin(targets = "org.vivecraft.client_vr.gameplay.trackers.CameraTracker", remap = false)
public abstract class VivecraftCameraTrackerMixin {
    @Inject(method = "inactiveProcess(Lnet/minecraft/class_746;)V", at = @At("HEAD"), cancellable = true, remap = false)
    private void craftxr$keepCamera(net.minecraft.class_746 player, CallbackInfo ci) {
        if (CraftXRTools.cameraOpen()) {
            CraftXRTools.cameraKeptOn("inactiveProcess");
            ci.cancel();
        }
    }

    @Inject(method = "toggleVisibility()V", at = @At("HEAD"), remap = false)
    private void craftxr$toggled(CallbackInfo ci) {
        if (CraftXRTools.cameraOpen()) CraftXRTools.cameraKeptOn("toggleVisibility");
    }
}
