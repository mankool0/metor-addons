package com.mankool.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mankool.addon.highway.GlideSaver;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    // The server reports the glide off every other packet while the elytra is saved; the client glides on through.
    @ModifyReturnValue(method = "isGliding", at = @At("RETURN"))
    private boolean mankool$holdGlide(boolean original) {
        return original || GlideSaver.holds((LivingEntity) (Object) this);
    }
}
