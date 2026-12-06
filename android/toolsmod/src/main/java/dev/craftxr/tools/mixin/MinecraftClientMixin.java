package dev.craftxr.tools.mixin;

import dev.craftxr.tools.CraftXRTools;

import net.minecraft.class_310;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** MinecraftClient: check the key binding once per game tick. */
@Mixin(value = class_310.class, remap = false)
public abstract class MinecraftClientMixin {
    /** tick */
    @Inject(method = "method_1574()V", at = @At("HEAD"), remap = false)
    private void craftxr$tick(CallbackInfo ci) {
        CraftXRTools.tick((class_310) (Object) this);
    }
}
