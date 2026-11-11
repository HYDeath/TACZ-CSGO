package com.tacz.guns.api.item.builder;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.GunTabType;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
import com.tacz.guns.config.common.GunConfig;
import com.tacz.guns.resource.CommonAssetsManager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;
import java.util.Optional;

public final class GunDurability {
    private GunDurability() {
    }

    public static boolean isMeleeGun(ItemStack stack) {
        if (!(stack.getItem() instanceof IGun gun)) {
            return false;
        }
        Identifier gunId = gun.getGunId(stack);
        if (gunId == null || isMeleeGunId(gunId)) {
            return gunId != null && isMeleeGunId(gunId);
        }
        return TimelessAPI.getCommonGunIndex(gunId).map(index -> {
            Identifier ammoId = index.getGunData().getAmmoId();
            if (ammoId == null) {
                return false;
            }
            String path = ammoId.getPath().toLowerCase(Locale.US);
            return path.contains("melee") || path.contains("knife") || path.contains("bayonet");
        }).orElse(false);
    }

    public static void ensureDurability(ItemStack stack) {
        if (!(stack.getItem() instanceof IGun gun)) {
            return;
        }
        Identifier gunId = gun.getGunId(stack);
        if (gunId == null) {
            return;
        }
        if (stack.getItem() instanceof MeleeCompatItem) {
            int maxDamage = Optional.ofNullable(CommonAssetsManager.get().getMeleeIndex(gunId))
                    .map(index -> index.data().maxDurability())
                    .orElse(0);
            if (maxDamage <= 0) {
                stack.remove(DataComponents.MAX_DAMAGE);
                stack.remove(DataComponents.DAMAGE);
                return;
            }
            stack.set(DataComponents.MAX_DAMAGE, maxDamage);
            stack.set(DataComponents.DAMAGE, Math.clamp(stack.getOrDefault(DataComponents.DAMAGE, 0), 0, maxDamage));
            return;
        }
        if (TimelessAPI.getCommonGunIndex(gunId).isEmpty()) {
            return;
        }
        int maxDamage = stack.getOrDefault(DataComponents.MAX_DAMAGE, 0);
        if (maxDamage <= 0) {
            maxDamage = TimelessAPI.getCommonGunIndex(gunId)
                    .map(index -> getMaxDurability(index.getType()))
                    .orElse(GunConfig.MAX_DURABILITY_RIFLE.get());
            stack.set(DataComponents.MAX_DAMAGE, maxDamage);
        }
        int damage = stack.getOrDefault(DataComponents.DAMAGE, 0);
        stack.set(DataComponents.DAMAGE, Math.clamp(damage, 0, maxDamage));
    }

    public static boolean isExhausted(ItemStack stack) {
        return stack.isDamageableItem() && stack.getDamageValue() >= stack.getMaxDamage();
    }

    public static void damage(ItemStack stack, ServerLevel level, int amount) {
        if (!stack.isDamageableItem() || amount <= 0) {
            return;
        }
        int adjustedDamage = EnchantmentHelper.processDurabilityChange(level, stack, amount);
        if (adjustedDamage > 0) {
            stack.setDamageValue(Math.min(stack.getDamageValue() + adjustedDamage, stack.getMaxDamage()));
        }
    }

    private static int getMaxDurability(String gunTabTypeName) {
        GunTabType type;
        try {
            type = gunTabTypeName == null ? null : GunTabType.valueOf(gunTabTypeName.toUpperCase(Locale.US));
        } catch (IllegalArgumentException e) {
            type = null;
        }
        if (type == null) {
            return GunConfig.MAX_DURABILITY_RIFLE.get();
        }
        return switch (type) {
            case PISTOL -> GunConfig.MAX_DURABILITY_PISTOL.get();
            case SNIPER -> GunConfig.MAX_DURABILITY_SNIPER.get();
            case RIFLE -> GunConfig.MAX_DURABILITY_RIFLE.get();
            case SHOTGUN -> GunConfig.MAX_DURABILITY_SHOTGUN.get();
            case SMG -> GunConfig.MAX_DURABILITY_SMG.get();
            case RPG -> GunConfig.MAX_DURABILITY_RPG.get();
            case MG -> GunConfig.MAX_DURABILITY_MG.get();
        };
    }

    private static boolean isMeleeGunId(Identifier gunId) {
        String namespace = gunId.getNamespace().toLowerCase(Locale.US);
        String path = gunId.getPath().toLowerCase(Locale.US);
        return namespace.contains("knife") || path.contains("knife") || path.contains("karambit")
                || path.contains("bayonet") || path.contains("dagger") || path.contains("melee");
    }
}
