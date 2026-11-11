package com.tacz.guns.csgo;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.item.ItemStack;

/**
 * Client-only hooks registered from {@code TaCZFabricClient}. Common code must
 * not import {@code csgo.client} types, or a dedicated server load would crash.
 */
public final class CsgoClientHooks {
    @FunctionalInterface
    public interface ArenaSpeed {
        boolean apply(LivingEntity shooter, ItemStack stack, AttributeInstance speed);
    }

    public static ArenaSpeed ARENA_SPEED = (shooter, stack, speed) -> false;

    private CsgoClientHooks() {}

    public static boolean applyArenaSpeed(LivingEntity shooter, ItemStack stack, AttributeInstance speed) {
        return ARENA_SPEED.apply(shooter, stack, speed);
    }
}
