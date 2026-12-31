package cn.yaoguang.taczbridge.movement;

import cn.yaoguang.taczbridge.cs2data.Cs2Accuracy;
import cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition;
import cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry;

import java.util.Locale;

/** CS2 running speed with the weapon in hand, in units per second and as a change of Minecraft's walking speed. */
public final class WeaponMoveSpeed {
    /** CS2 walks at 52 % of the running speed. */
    public static final double WALK_FRACTION = 0.52;

    private WeaponMoveSpeed() {}

    public static int unitsPerSecond(String gunId) {
        return unitsPerSecond(gunId, false, null);
    }

    public static int unitsPerSecond(String gunId, boolean secondary, Cs2WeaponRegistry registry) {
        if (registry != null) {
            Cs2WeaponDefinition definition = registry.resolveGun(gunId);
            if (definition != null) {
                return (int) Math.round(definition.maxSpeedCs(secondary));
            }
        }
        return fallbackUnits(gunId);
    }

    static int fallbackUnits(String gunId) {
        if (gunId == null || gunId.isBlank()) return 240;
        String id = gunId.toLowerCase(Locale.ROOT);
        int colon = id.indexOf(':');
        String namespace = colon < 0 ? "" : id.substring(0, colon);
        String path = colon < 0 ? id : id.substring(colon + 1);
        if (namespace.equals("cs2knife") || path.startsWith("m9") || path.contains("slaughter")
                || id.contains("knife") || id.contains("karambit") || id.contains("bayonet")
                || id.contains("c4") || id.contains(":bomb")) {
            return 250;
        }
        if (id.contains("flash") || id.contains("smoke") || id.contains("grenade")
                || id.contains("molotov") || id.contains("incendiary") || id.contains("incgrenade") || id.contains("decoy") || id.contains("m67")
                || id.contains("rgn")) {
            return 245;
        }
        if (id.contains("negev")) return 150;
        if (id.contains("m249")) return 195;
        if (id.contains("awp")) return 200;
        if (id.contains("sg553") || id.contains("sg551") || id.contains("sawed")) return 210;
        if (id.contains("ak47") || id.contains(":ak") || id.contains("galil")
                || id.contains("g3sg") || id.contains("scar") || id.contains("xm1014")) {
            return 215;
        }
        if (id.contains("zeus") || id.startsWith("x27:") || id.contains("mp7")
                || id.contains("nova") || id.contains("famas") || id.contains("aug")) {
            return 220;
        }
        if (id.contains("m4a") || id.contains("mag7") || id.contains("ssg")) return 225;
        if (id.contains("deagle") || id.contains("p90") || id.contains("ump")) return 230;
        if (id.contains("mp5")) return 235;
        if (id.contains("r8") || id.contains("revolver")) return 180;
        return 240;
    }

    /** Minecraft walking speed in blocks per tick, which every multiplier here applies to. */
    private static final double VANILLA_WALK_BLOCKS_PER_TICK = 4.317 / 20.0;
    private static final double VANILLA_SNEAK_FACTOR = 0.3;

    /** Running speed in blocks per tick. {@code share} is what the room sets, 1 for CS2. */
    public static double runBlocksPerTick(double unitsPerSecond, double share) {
        return Cs2Accuracy.maxSpeedBlocksPerTick(unitsPerSecond) * share;
    }

    /**
     * Full speed the accuracy outside matches is measured against. Players keep the speed of the
     * survival world there, so this stays where it was.
     */
    public static double survivalRunBlocksPerTick(double unitsPerSecond, boolean rifle) {
        return VANILLA_WALK_BLOCKS_PER_TICK * unitsPerSecond / 250.0 * (rifle ? 1.80 : 1.75);
    }

    public static double multiplier(int unitsPerSecond, double share) {
        return runBlocksPerTick(unitsPerSecond, share) / VANILLA_WALK_BLOCKS_PER_TICK - 1.0;
    }

    public static double walkMultiplier(int unitsPerSecond, double share) {
        return multiplier(unitsPerSecond, share * WALK_FRACTION);
    }

    /** Crouched players move at 34 % of the weapon's CS2 speed; Minecraft itself takes 30 % of its own. */
    public static double crouchMultiplier(int unitsPerSecond, double share) {
        return runBlocksPerTick(unitsPerSecond, share * Cs2Accuracy.DUCK_SPEED_FRACTION)
                / (VANILLA_WALK_BLOCKS_PER_TICK * VANILLA_SNEAK_FACTOR) - 1.0;
    }
}
