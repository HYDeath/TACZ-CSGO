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
    /** Armor points on a new vest, stored on the vest item as {@code yg_arena:armor_value}. */
    public static final String VALUE_KEY = "armor_value";
    public static final double FULL = 100.0;
    public static final double ARMOR_BONUS = 0.5;
    /** Same base name Arena gives the vest; the remaining points are appended to it. */
    public static final String VEST_NAME = "§7凯夫拉护甲";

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

    /** One moment in a fire takes less than a point from a vest: what is written on it, and what is really left. */
    private record Worn(int written, double left) {}

    private static final java.util.Map<java.util.UUID, Worn> WORN = new java.util.concurrent.ConcurrentHashMap<>();

    public static void forget(java.util.UUID entity) { WORN.remove(entity); }

    static double left(int written, java.util.UUID entity) {
        Worn worn = WORN.get(entity);
        return worn != null && worn.written() == written ? worn.left() : written;
    }

    /** @return the points to write on the vest, 0 when nothing is left of it */
    static int write(double value, java.util.UUID entity) {
        int points = (int) Math.ceil(Math.max(0.0, Math.min(FULL, value)));
        if (points > 0 && value < points) WORN.put(entity, new Worn(points, value));
        else WORN.remove(entity);
        return points;
    }

    /** Armor points left on the vest: 0 without a vest, 100 on a vest that was never hit. */
    public static double armorValue(LivingEntity entity) {
        EntityEquipment equipment = entity == null ? null : entity.getEquipment();
        if (equipment == null) return 0.0;
        ItemStack vest = equipment.getChestplate();
        if (!isToken(vest, VEST)) return 0.0;
        Integer stored = vest.getItemMeta().getPersistentDataContainer().get(
                new NamespacedKey(NAMESPACE, VALUE_KEY), PersistentDataType.INTEGER);
        return left(stored == null ? (int) FULL : Math.max(0, Math.min((int) FULL, stored)), entity.getUniqueId());
    }

    /**
     * Writes the armor points back onto the vest. A vest worn down to nothing is
     * removed together with the helmet, which protects nothing on its own.
     */
    public static void setArmorValue(LivingEntity entity, double value) {
        EntityEquipment equipment = entity == null ? null : entity.getEquipment();
        if (equipment == null) return;
        ItemStack vest = equipment.getChestplate();
        if (!isToken(vest, VEST)) return;
        int points = write(value, entity.getUniqueId());
        if (points <= 0) {
            equipment.setChestplate(null);
            if (isToken(equipment.getHelmet(), HELMET)) equipment.setHelmet(null);
            return;
        }
        var meta = vest.getItemMeta();
        Integer stored = meta.getPersistentDataContainer().get(
                new NamespacedKey(NAMESPACE, VALUE_KEY), PersistentDataType.INTEGER);
        if (stored != null && stored == points) return;
        meta.getPersistentDataContainer().set(
                new NamespacedKey(NAMESPACE, VALUE_KEY), PersistentDataType.INTEGER, points);
        // The client HUD reads the number at the end of the name.
        meta.setDisplayName(VEST_NAME + " §f" + points);
        vest.setItemMeta(meta);
        equipment.setChestplate(vest);
    }

    /**
     * CS2 armor: the player takes {@code damage × healthFactor}; the vest loses
     * half of what it stopped. A vest too worn to stop its share lets the rest through.
     */
    public static Absorbed absorb(double damage, double healthFactor, double armorValue) {
        if (damage <= 0.0 || armorValue <= 0.0 || healthFactor >= 1.0) {
            return new Absorbed(Math.max(0.0, damage), Math.max(0.0, armorValue));
        }
        double health = damage * Math.max(0.0, healthFactor);
        double armorDamage = (damage - health) * ARMOR_BONUS;
        double remaining = armorValue;
        if (armorDamage > remaining) {
            health = damage - remaining / ARMOR_BONUS;
            remaining = 0.0;
        } else {
            remaining -= armorDamage;
        }
        return new Absorbed(Math.max(0.0, health), Math.max(0.0, remaining));
    }

    /** Applies {@link #absorb} to a living target's vest and returns the health damage. */
    public static double absorb(LivingEntity target, double damage, double healthFactor) {
        double armor = armorValue(target);
        if (armor <= 0.0) return damage;
        Absorbed result = absorb(damage, healthFactor, armor);
        setArmorValue(target, result.remainingArmor());
        return result.healthDamage();
    }

    public record Absorbed(double healthDamage, double remainingArmor) {}

    public static boolean isToken(ItemStack item, String token) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta() || token == null) return false;
        var meta = item.getItemMeta();
        if (meta == null) return false;
        String value = meta.getPersistentDataContainer().get(
                new NamespacedKey(NAMESPACE, KEY), PersistentDataType.STRING);
        return token.equals(value);
    }
}
