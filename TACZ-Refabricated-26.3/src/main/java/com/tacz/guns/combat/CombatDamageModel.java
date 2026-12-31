package com.tacz.guns.combat;

import com.tacz.guns.api.entity.GunHitZone;
import com.tacz.guns.cs2data.Cs2DamagePipeline;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.cs2data.Cs2WeaponRegistry;
import net.minecraft.resources.Identifier;

public final class CombatDamageModel {
    private CombatDamageModel() {
    }

    public static float apply(Identifier gunId, CombatProfile profile, GunHitZone zone, float currentDamage,
                              float closeDamage, double distance) {
        Cs2WeaponDefinition definition = Cs2WeaponRegistry.get().outsideMatch(gunId == null ? null : gunId.toString());
        if (definition != null) {
            return applyCs2(definition, zone, distance);
        }
        return apply(profile, zone, currentDamage, closeDamage, distance);
    }

    public static float apply(CombatProfile profile, GunHitZone zone, float currentDamage,
                              float closeDamage, double distance) {
        float nonNegativeDamage = Math.max(currentDamage, 0.0F);
        if (!profile.isConfigured()) {
            return nonNegativeDamage * fallbackMultiplier(zone);
        }
        float falloff = closeDamage > 0.0F
                ? Math.clamp(nonNegativeDamage / closeDamage, 0.0F, 1.0F)
                : 0.0F;
        return profile.baseDamage(zone) * falloff;
    }

    public static float applyCs2(Cs2WeaponDefinition definition, GunHitZone zone, double distance) {
        double range = Cs2DamagePipeline.rangeDamage(definition, distance);
        double hit = range * Cs2DamagePipeline.hitboxMultiplier(definition, zone);
        return (float) Cs2DamagePipeline.toMinecraft20Hp(hit);
    }

    private static float fallbackMultiplier(GunHitZone zone) {
        return switch (zone) {
            case HEAD -> 4.0F;
            case CHEST_ARMS -> 1.0F;
            case STOMACH -> 1.25F;
            case LEGS -> 0.75F;
        };
    }
}
