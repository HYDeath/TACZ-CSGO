package cn.yaoguang.taczbridge.movement;

import cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition;
import cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry;

import java.util.Locale;

/** CS2 held-weapon mobility in hammer units, mapped onto Minecraft's 250-unit knife baseline. */
public final class WeaponMoveSpeed {
    public static final int KNIFE_UNITS = 250;
    /** Knife / C4 / grenade run boost. */
    public static final double PISTOL_BOOST = 1.75;
    public static final double KNIFE_BOOST = 1.8;
    public static final double RUN_BOOST = KNIFE_BOOST;
    public static final double PRIMARY_BOOST = 1.75;
    /** Rifles only; SMG / shotgun / sniper stay on {@link #PRIMARY_BOOST}. */
    public static final double RIFLE_BOOST = PRIMARY_BOOST + 0.05;
    /** Inverse of knife RUN_BOOST so walk returns to vanilla walk speed. */
    public static final double WALK_SCALE = 1.0 / RUN_BOOST;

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
                || id.contains("molotov") || id.contains("incgrenade") || id.contains("m67")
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

    public static double runBoostFor(String gunId, Cs2WeaponDefinition definition) {
        String category = definition != null && definition.category != null ? definition.category : "";
        return runBoostForCategory(category, gunId);
    }

    public static double runBoostFor(String gunId, Cs2WeaponRegistry registry) {
        Cs2WeaponDefinition definition = registry == null ? null : registry.resolveGun(gunId);
        return runBoostFor(gunId, definition);
    }

    static double runBoostForCategory(String category, String gunId) {
        String kind = category == null ? "" : category.toLowerCase(Locale.ROOT);
        if (kind.equals("pistol") || kind.equals("taser")) return PISTOL_BOOST;
        if (kind.equals("melee") || kind.equals("knife")) {
            return KNIFE_BOOST;
        }
        if (kind.equals("grenade") || kind.equals("c4") || kind.equals("bomb")) {
            return RUN_BOOST;
        }
        if (kind.equals("rifle")) return RIFLE_BOOST;
        if (kind.equals("smg") || kind.equals("sniper") || kind.equals("shotgun")
                || kind.equals("lmg") || kind.equals("heavy") || kind.equals("machinegun")) {
            return PRIMARY_BOOST;
        }
        return guessBoost(gunId);
    }

    static double guessBoost(String gunId) {
        if (gunId == null || gunId.isBlank()) return PISTOL_BOOST;
        String id = gunId.toLowerCase(Locale.ROOT);
        if (id.contains("knife") || id.contains("karambit") || id.contains("bayonet")
                || id.contains("melee") || id.startsWith("cs2knife:")) {
            return KNIFE_BOOST;
        }
        if (id.contains("c4") || id.contains(":bomb")
                || id.contains("flash") || id.contains("smoke") || id.contains("grenade")
                || id.contains("molotov") || id.contains("incgrenade") || id.contains("m67")
                || id.contains("rgn")) {
            return RUN_BOOST;
        }
        if (id.contains("zeus") || id.contains("taser") || id.startsWith("x27:")
                || id.contains("glock") || id.contains("usp") || id.contains("deagle")
                || id.contains("p250") || id.contains("cz75") || id.contains("pistol")
                || id.contains("tec9") || id.contains("five") || id.contains("r8")
                || id.contains("revolver")) {
            return PISTOL_BOOST;
        }
        if (looksLikeRifle(id)) return RIFLE_BOOST;
        return PRIMARY_BOOST;
    }

    static boolean looksLikeRifle(String gunId) {
        if (gunId == null || gunId.isBlank()) return false;
        String id = gunId.toLowerCase(Locale.ROOT);
        if (id.contains("g3sg") || id.contains("scar20") || id.contains("scar-20")
                || id.contains("ssg08") || id.contains("awp")) {
            return false;
        }
        return id.contains("ak47") || id.contains(":ak") || id.contains("galil")
                || id.contains("famas") || id.contains("aug") || id.contains("sg553")
                || id.contains("sg551") || id.contains("m4a") || id.contains("m4_");
    }

    public static double multiplier(int unitsPerSecond) {
        return multiplier(unitsPerSecond, RUN_BOOST);
    }

    public static double multiplier(int unitsPerSecond, double runBoost) {
        return unitsPerSecond / (double) KNIFE_UNITS * runBoost - 1.0;
    }

    public static double walkMultiplier(int unitsPerSecond) {
        return unitsPerSecond / (double) KNIFE_UNITS - 1.0;
    }

    public static double walkMultiplier(int unitsPerSecond, double runBoost) {
        return (1.0 + multiplier(unitsPerSecond, runBoost)) * (1.0 / runBoost) - 1.0;
    }

    /** Crouch uses vanilla sneak speed times the weapon ratio, without RUN_BOOST. */
    public static double crouchMultiplier(int unitsPerSecond) {
        return unitsPerSecond / (double) KNIFE_UNITS - 1.0;
    }
}
