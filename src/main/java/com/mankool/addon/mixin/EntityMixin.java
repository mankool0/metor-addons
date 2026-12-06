package com.mankool.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mankool.addon.highway.GlideSaver;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
public abstract class EntityMixin {
    // The server has the player standing every other packet while the elytra is saved, so the client keeps a standing
    // player's hitbox through the glide and steps only where that fits.
    @ModifyReturnValue(method = "getPose", at = @At("RETURN"))
    private EntityPose mankool$standWhileHeld(EntityPose original) {
        return GlideSaver.holds((Entity) (Object) this) ? EntityPose.STANDING : original;
    }
}
