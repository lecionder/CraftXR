package dev.craftxr.tools.mixin;

import dev.craftxr.tools.CraftXRTools;

import net.minecraft.class_304;
import net.minecraft.class_315;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** GameOptions: register the key binding before the options file is read (so its saved value applies). */
@Mixin(value = class_315.class, remap = false)
public abstract class GameOptionsMixin {
    /** allKeys */
    @Shadow @Final @Mutable public class_304[] field_1839;

    /** load */
    @Inject(method = "method_1636()V", at = @At("HEAD"), remap = false)
    private void craftxr$addKey(CallbackInfo ci) {
        field_1839 = CraftXRTools.withKey(field_1839);
    }
}
