package dev.craftxr.tools.mixin;

import dev.craftxr.tools.CraftXRTools;

import net.minecraft.class_4184;
import net.minecraft.class_757;
import net.minecraft.class_761;
import net.minecraft.class_765;
import net.minecraft.class_9779;

import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** WorldRenderer: after the world is drawn (once per eye in VR), draw the wrist panel and move the CraftXR camera. */
@Mixin(value = class_761.class, remap = false)
public abstract class WorldRendererMixin {
    /** render */
    @Inject(method = "method_22710(Lnet/minecraft/class_9779;ZLnet/minecraft/class_4184;Lnet/minecraft/class_757;Lnet/minecraft/class_765;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V",
            at = @At("TAIL"), remap = false)
    private void craftxr$wrist(class_9779 tick, boolean outlines, class_4184 camera, class_757 gameRenderer, class_765 lightmap,
                               Matrix4f positionMatrix, Matrix4f projectionMatrix, CallbackInfo ci) {
        CraftXRTools.afterWorld(camera, positionMatrix);
    }
}
