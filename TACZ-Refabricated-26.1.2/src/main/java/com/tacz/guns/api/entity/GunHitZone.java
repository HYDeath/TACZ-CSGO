package com.tacz.guns.api.entity;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public enum GunHitZone {
    HEAD,
    CHEST_ARMS,
    STOMACH,
    LEGS;

    public static GunHitZone classify(AABB hitBox, Vec3 hitPosition, boolean headshot) {
        if (headshot) {
            return HEAD;
        }
        double height = Math.max(hitBox.getYsize(), 1.0E-6D);
        double relativeY = Math.clamp((hitPosition.y - hitBox.minY) / height, 0.0D, 1.0D);
        if (relativeY <= 0.55D) {
            return LEGS;
        }
        if (relativeY <= 0.72D) {
            return STOMACH;
        }
        return CHEST_ARMS;
    }
}
