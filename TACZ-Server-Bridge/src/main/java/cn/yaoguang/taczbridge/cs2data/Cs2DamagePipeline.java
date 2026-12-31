package cn.yaoguang.taczbridge.cs2data;

import cn.yaoguang.taczbridge.ballistics.Cs2BulletTrace;
import cn.yaoguang.taczbridge.damage.GunDamageResolver;

/** CS2 damage / armor formulas. Health is on the 100-HP internal scale. */
public final class Cs2DamagePipeline {
    public static final double ARMOR_BONUS = 0.5;
    public static final double FULL_KEVLAR = 100.0;
    public static final double BLOCKS_PER_CS_UNIT = 0.0254;
    public static final double MINECRAFT_HEALTH_SCALE = 0.2;

    public record ArmorResult(double healthDamage, double remainingArmor) {}

    private Cs2DamagePipeline() {}

    public static double rangeDamage(Cs2WeaponDefinition definition, double distanceBlocks) {
        double csDistance = Math.max(0.0, distanceBlocks) / BLOCKS_PER_CS_UNIT;
        return definition.baseDamage * Math.pow(definition.rangeModifier, csDistance / definition.rangeIntervalCsUnits);
    }

    public static double hitboxMultiplier(Cs2WeaponDefinition definition, GunDamageResolver.HitZone zone) {
        return switch (zone) {
            case HEAD -> definition.headMultiplier;
            case CHEST -> definition.chestMultiplier;
            case STOMACH -> definition.stomachMultiplier;
            case LIMB -> definition.limbMultiplier;
        };
    }

    /** Share of a hit that still reaches an armored player's health (AK-47: 0.775). */
    public static double armorFactor(Cs2WeaponDefinition definition) {
        return definition.healthDamageFactor > 0
                ? definition.healthDamageFactor
                : definition.ratioVdata * ARMOR_BONUS;
    }

    public static boolean armorApplies(GunDamageResolver.HitZone zone, boolean vest, boolean helmet) {
        return switch (zone) {
            case HEAD -> helmet;
            case CHEST, STOMACH -> vest;
            case LIMB -> false;
        };
    }

    public static ArmorResult applyArmor(double hitDamage, GunDamageResolver.HitZone zone,
                                         boolean vest, boolean helmet, Cs2WeaponDefinition definition,
                                         double armorValue) {
        if (!armorApplies(zone, vest, helmet) || armorValue <= 0.0 || hitDamage <= 0.0) {
            return new ArmorResult(Math.max(0.0, hitDamage), Math.max(0.0, armorValue));
        }
        double healthFactor = definition.healthDamageFactor > 0
                ? definition.healthDamageFactor
                : definition.ratioVdata * ARMOR_BONUS;
        double newHealth = hitDamage * healthFactor;
        double armorDamage = (hitDamage - newHealth) * ARMOR_BONUS;
        double remaining = armorValue;
        if (armorDamage > remaining) {
            newHealth = hitDamage - remaining / ARMOR_BONUS;
            remaining = 0.0;
        } else {
            remaining -= armorDamage;
        }
        return new ArmorResult(Math.max(0.0, newHealth), Math.max(0.0, remaining));
    }

    /**
     * One trigger pull: armour is used up bullet by bullet, and every bullet
     * takes whole hit points.
     *
     * @param factor share of the damage that counts, below 1 between teammates
     */
    public static ArmorResult applyBullets(java.util.List<Cs2BulletTrace.Hit> bullets, double factor,
                                           boolean vest, boolean helmet, Cs2WeaponDefinition definition,
                                           double armorValue) {
        double health = 0.0;
        double armor = armorValue;
        for (Cs2BulletTrace.Hit bullet : bullets) {
            ArmorResult one = applyArmor(bullet.damage() * factor, bullet.zone(), vest, helmet, definition, armor);
            health += Math.floor(one.healthDamage() + 1.0e-6);
            armor = one.remainingArmor();
        }
        return new ArmorResult(health, armor);
    }

    public static double toMinecraft20Hp(double csHealthDamage) {
        return csHealthDamage * MINECRAFT_HEALTH_SCALE;
    }

    /** Arena stays on the CS 100-HP scale; survival scales after armor. */
    public static double toSceneHealth(double csHealthDamage, boolean arena) {
        return arena ? csHealthDamage : toMinecraft20Hp(csHealthDamage);
    }
}
