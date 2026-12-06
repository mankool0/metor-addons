package com.mankool.addon.mixin;

import com.mankool.addon.highway.HighwayFly;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ClientPlayerEntity.class)
public abstract class ClientPlayerEntityMixin {
    // After Meteor's move event, so the flight's step is the one taken.
    @ModifyArg(
        method = "move",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/network/AbstractClientPlayerEntity;move(Lnet/minecraft/entity/MovementType;Lnet/minecraft/util/math/Vec3d;)V"
        ),
        index = 1
    )
    private Vec3d mankool$highwayStep(MovementType type, Vec3d movement) {
        return HighwayFly.onMove((ClientPlayerEntity) (Object) this, type, movement);
    }
}
