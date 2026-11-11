package cn.yaoguang.taczbridge.damage;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * CSGO match kevlar written by Arena ({@code yg_arena:armor}). Vest reduces
 * body shots; helmet reduces headshots. Gun {@code armor-ignore} still applies.
 */
public final class CsgoKevlar {
    public static final String NAMESPACE = "yg_arena";
    public static final String KEY = "armor";
    public static final String VEST = "vest";
    public static final String HELMET = "helmet";
    /** Fraction of remaining (non-armor-ignored) damage removed by kevlar. */
    public static final double REDUCTION = 1.0;

    private CsgoKevlar() {}

    public static double reduction(boolean vest, boolean helmet, boolean headShot) {
        if (headShot) return helmet ? REDUCTION : 0.0;
        return vest ? REDUCTION : 0.0;
    }

    public static double reduction(LivingEntity entity, boolean headShot) {
        return reduction(hasVest(entity), hasHelmet(entity), headShot);
    }

    public static boolean hasVest(LivingEntity entity) {
        EntityEquipment equipment = entity == null ? null : entity.getEquipment();
        return equipment != null && isToken(equipment.getChestplate(), VEST);
    }

    public static boolean hasHelmet(LivingEntity entity) {
        EntityEquipment equipment = entity == null ? null : entity.getEquipment();
        return equipment != null && isToken(equipment.getHelmet(), HELMET);
    }

    public static boolean isToken(ItemStack item, String token) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta() || token == null) return false;
        var meta = item.getItemMeta();
        if (meta == null) return false;
        String value = meta.getPersistentDataContainer().get(
                new NamespacedKey(NAMESPACE, KEY), PersistentDataType.STRING);
        return token.equals(value);
    }
}
