package dev.craftxr.tools.mixin;

import dev.craftxr.tools.CraftXRTools;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vivecraft's hand-held camera model: hidden while the CraftXR Camera (its own panel) is open. */
@Pseudo
@Mixin(targets = "org.vivecraft.client_vr.render.helpers.VRWidgetHelper", remap = false)
public abstract class VivecraftCameraWidgetMixin {
    @Inject(method = "renderVRHandheldCameraWidget()V", at = @At("HEAD"), cancellable = true, remap = false)
    private static void craftxr$hideCamera(CallbackInfo ci) {
        if (CraftXRTools.cameraOpen()) ci.cancel();
    }
}
