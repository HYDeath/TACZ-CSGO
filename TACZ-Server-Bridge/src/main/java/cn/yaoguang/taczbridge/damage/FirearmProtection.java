package cn.yaoguang.taczbridge.damage;

import org.bukkit.attribute.Attribute;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

/**
 * What armour and its enchantments take off a gun hit on a player outside of a match (20 health).
 *
 * <p>Every level on every piece counts, each one a little less than the one before, and the whole
 * never reaches 100 %. Armour-piercing guns and the Power of the shooter only undo a part of it.
 * Pure numbers, so that the tables and the tests use exactly what the server uses.
 */
public final class FirearmProtection {
    /** No setting can make anybody invulnerable. */
    static final double MOST = 0.95;
    /** Four pieces with the highest level there is. */
    private static final double HIGHEST = 4 * 255;
    /** From this part of the best reduction on one shot never kills: four pieces of Protection 100, whatever they are made of. */
    private static final double SURVIVES = 0.70;
    /** Of 20 health. The rest is for the fire of an incendiary round: 1 health, of which that armour lets a fifth through. */
    private static final double ALMOST = 19.5;

    private FirearmProtection() {}

    /**
     * What a player wears.
     *
     * @param protection sum of the Protection levels of the four pieces
     * @param projectile sum of the Projectile Protection levels
     * @param armour     armour points, 20 for full diamond or netherite
     */
    public record Worn(int protection, int projectile, double armour) {
        public static final Worn NOTHING = new Worn(0, 0, 0.0);

        public static Worn of(LivingEntity target) {
            EntityEquipment equipment = target == null ? null : target.getEquipment();
            if (equipment == null) return NOTHING;
            int protection = 0;
            int projectile = 0;
            // Not List.of: an empty slot may be null.
            for (ItemStack piece : new ItemStack[]{equipment.getHelmet(), equipment.getChestplate(),
                    equipment.getLeggings(), equipment.getBoots()}) {
                if (piece == null || piece.getType().isAir()) continue;
                for (Map.Entry<Enchantment, Integer> entry : piece.getEnchantments().entrySet()) {
                    int level = Math.max(0, entry.getValue());
                    switch (entry.getKey().getKey().toString()) {
                        case "minecraft:protection" -> protection += level;
                        case "minecraft:projectile_protection" -> projectile += level;
                        default -> { }
                    }
                }
            }
            var points = target.getAttribute(Attribute.ARMOR);
            return new Worn(protection, projectile, points == null ? 0.0 : points.getValue());
        }
    }

    /**
     * @param hardestHit       no single trigger pull counts for more than this, before the reduction
     * @param maxLoss          the most health one trigger pull takes, after the reduction
     * @param armourReduction  taken off by 20 armour points
     * @param projectileWeight levels of Protection one level of Projectile Protection is worth against bullets
     * @param powerPierce      share of the reduction endless Power would undo
     * @param powerHalf        Power level that undoes half of that
     * @param maxPierce        never more than this share, whatever gun and Power
     */
    public record Settings(double hardestHit, double maxLoss, double armourReduction, double projectileWeight,
                           double powerPierce, double powerHalf, double maxPierce) {
        public static final Settings DEFAULT = new Settings(40.0, 20.0, 0.10, 2.0, 0.15, 20.0, 0.50);

        public Settings {
            hardestHit = Math.max(0.0, hardestHit);
            maxLoss = Math.max(0.0, maxLoss);
            armourReduction = share(armourReduction);
            projectileWeight = Math.max(0.0, projectileWeight);
            powerPierce = share(powerPierce);
            powerHalf = Math.max(1.0e-6, powerHalf);
            maxPierce = share(maxPierce);
        }
    }

    /** Levels to reduction, see {@link GunDamageResolver#firearmArmorReduction}. */
    @FunctionalInterface
    public interface Curve { double at(double levels); }

    /**
     * Concave curve through two points of the settings: low levels help most, every further level still
     * helps, and nothing is gained beyond {@code highLevels}.
     */
    public static double curve(double levels, double lowLevels, double lowReduction,
                               double highLevels, double highReduction) {
        if (!(levels > 0.0)) return 0.0;
        double high = Math.max(0.0, Math.min(MOST, highReduction));
        double low = Math.max(0.0, Math.min(high, lowReduction));
        if (low <= 0.0 || lowLevels <= 0.0 || highLevels <= lowLevels) {
            return high * Math.min(1.0, levels / Math.max(1.0, highLevels));
        }
        double bend = Math.log(high / low) / Math.log(highLevels / lowLevels);
        return Math.min(high, low * Math.pow(levels / lowLevels, bend));
    }

    /**
     * Share of the reduction that gun and Power undo.
     *
     * @param gun the share of the gun alone
     */
    public static double pierce(double gun, int power, Settings settings) {
        double level = Math.max(0, power);
        double bow = settings.powerPierce() * level / (level + settings.powerHalf());
        return Math.min(settings.maxPierce(), 1.0 - (1.0 - share(gun)) * (1.0 - bow));
    }

    /**
     * What is taken off a bullet, 0 to {@link #MOST}.
     *
     * @param gun share of the reduction the gun undoes
     */
    public static double reduction(Worn worn, double gun, int power, Settings settings, Curve curve) {
        double levels = worn.protection() + worn.projectile() * settings.projectileWeight();
        return worn(levels, worn.armour(), settings, curve) * (1.0 - pierce(gun, power, settings));
    }

    /** What is taken off a rocket, a grenade, a blade or a fire: Projectile Protection does not help, nothing pierces. */
    public static double reductionOther(Worn worn, Settings settings, Curve curve) {
        return worn(worn.protection(), worn.armour(), settings, curve);
    }

    private static double worn(double levels, double armour, Settings settings, Curve curve) {
        double enchantments = share(curve.at(levels));
        double points = settings.armourReduction() * share(armour / 20.0);
        return Math.min(MOST, 1.0 - (1.0 - enchantments) * (1.0 - points));
    }

    /**
     * The most one trigger pull takes, attachments, piercing and Power included. Up to half of the best reduction
     * (netherite with Protection 20) it is the limit of the settings, at the highest level it is {@code full}, and it
     * falls evenly in between: high armour lasts a moment against everybody, ordinary armour is not touched by this.
     * From four pieces of Protection 100 on nobody at full health dies of one shot, whatever the gun.
     *
     * @param full 0 or less for no such limit
     */
    public static double mostLoss(Worn worn, double full, Settings settings, Curve curve) {
        double most = settings.maxLoss();
        double levels = worn.protection() + worn.projectile() * settings.projectileWeight();
        if (levels <= 0.0 || !(curve.at(HIGHEST) > 0.0)) return most;
        // The levels alone decide: iron or leather with Protection 255 lasts as long as netherite. No setting of the
        // armour points counts here, else it would give the limits of high protection to people who wear none.
        double part = asNetherite(levels, curve) / asNetherite(HIGHEST, curve);
        double one = part >= SURVIVES ? Math.min(most, ALMOST) : most;
        return full > 0.0 && full < most ? Math.min(one, most * Math.pow(full / most, share(2.0 * part - 1.0))) : one;
    }

    /** The reduction of so many levels on a set that takes off a tenth by itself. */
    private static double asNetherite(double levels, Curve curve) {
        return 1.0 - (1.0 - share(curve.at(levels))) * 0.9;
    }

    /** Health lost: first the hardest hit there is, then the reduction, then the most one hit may take. */
    public static double loss(double raw, double reduction, Settings settings) {
        double hit = Math.min(settings.hardestHit(), Math.max(0.0, raw));
        return Math.min(settings.maxLoss(), hit * (1.0 - share(reduction)));
    }

    private static double share(double value) {
        return Double.isNaN(value) ? 0.0 : Math.max(0.0, Math.min(1.0, value));
    }
}
