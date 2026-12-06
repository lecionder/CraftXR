package dev.craftxr.tools.mixin;

import dev.craftxr.tools.Hud;

import net.minecraft.class_329;
import net.minecraft.class_332;
import net.minecraft.class_9779;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** InGameHud: draw the coordinates / day counter after the vanilla HUD. */
@Mixin(value = class_329.class, remap = false)
public abstract class InGameHudMixin {
    /** render */
    @Inject(method = "method_1753(Lnet/minecraft/class_332;Lnet/minecraft/class_9779;)V", at = @At("TAIL"), remap = false)
    private void craftxr$overlay(class_332 context, class_9779 tickCounter, CallbackInfo ci) {
        Hud.render(context);
    }
}
