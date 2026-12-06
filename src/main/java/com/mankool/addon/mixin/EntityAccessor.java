package com.mankool.addon.mixin;

import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Entity.class)
public interface EntityAccessor {
    /** The shared flag as last set, by the server's reports or the client's own start, under any held glide. */
    @Invoker("getFlag")
    boolean mankool$getFlag(int index);
}
