package cn.yaoguang.taczbridge.objective;

import java.util.Locale;

/**
 * CS2-scaled C4 damage on the 100 HP arena scale.
 *
 * <p>Survival applies {@link #toScene} (×0.2) so the same constants do not
 * one-shot the 20 HP overworld at 60 blocks.
 */
public final class C4ExplosionDamage {
    /** About 2440 CS units. Lethal (100 HP) stays out to roughly 50 blocks. */
    public static final double RADIUS = 62.0;
    /** CS2 bomb is 500 at the center. 250 cut the lethal distance from ~50 to ~37 blocks. */
    public static final double BASE_DAMAGE = 500.0;
    public static final double SURVIVAL_HEALTH_SCALE = 0.2;
    /** The blast loses less force through ordinary cover, so walls take more impact. */
    public static final double LIGHT_TRANSMISSION = 0.90;
    public static final double HEAVY_TRANSMISSION = 0.70;
    public static final double STOP_TRANSMISSION = 0.15;

    private C4ExplosionDamage() {
    }

    public static double raw(double distance) {
        return raw(distance, RADIUS);
    }

    public static double raw(double distance, double radius) {
        if (!Double.isFinite(distance) || distance >= radius) return 0.0;
        return BASE_DAMAGE * (1.0 - Math.max(0.0, distance) / radius);
    }

    /** Where the damage ends when it is to kill a player with 100 health up to {@code lethal} blocks. */
    public static double radiusForLethal(double lethal) {
        return lethal / (1.0 - 100.0 / BASE_DAMAGE);
    }

    public static double afterWalls(double rawDamage, double transmission) {
        if (rawDamage <= 0.0 || !Double.isFinite(transmission) || transmission <= 0.0) return 0.0;
        return rawDamage * Math.min(1.0, transmission);
    }

    /** Arena stays on the 100-HP blast; survival scales after walls. */
    public static double toScene(double arenaDamage, boolean arena) {
        if (!Double.isFinite(arenaDamage) || arenaDamage <= 0.0) return 0.0;
        return arena ? arenaDamage : arenaDamage * SURVIVAL_HEALTH_SCALE;
    }

    /**
     * Multiplier applied when the blast ray crosses one wall of this material.
     * Air-like blocks pass through; wood/glass/wool lose 15%; stone/iron lose 40%;
     * obsidian/bedrock/barrier leak 15% instead of cancelling the blast.
     */
    public static double blockTransmission(String materialName) {
        if (materialName == null || materialName.isBlank()) return 1.0;
        String name = materialName.toUpperCase(Locale.ROOT);
        if (isOpaqueStop(name)) return STOP_TRANSMISSION;
        if (isAirLike(name)) return 1.0;
        if (isLightCover(name)) return LIGHT_TRANSMISSION;
        return HEAVY_TRANSMISSION;
    }

    private static boolean isOpaqueStop(String name) {
        return name.contains("BEDROCK") || name.contains("OBSIDIAN") || name.contains("BARRIER");
    }

    private static boolean isAirLike(String name) {
        return name.equals("AIR") || name.equals("CAVE_AIR") || name.equals("VOID_AIR")
                || name.equals("LIGHT") || name.equals("STRUCTURE_VOID")
                || name.contains("WATER") || name.equals("LAVA") || name.equals("BUBBLE_COLUMN")
                || name.equals("FIRE") || name.equals("SOUL_FIRE")
                || name.contains("CANDLE") || name.contains("TORCH")
                || name.contains("RAIL") || name.contains("PRESSURE_PLATE")
                || name.contains("BUTTON") || name.contains("TRIPWIRE")
                || name.contains("REDSTONE_WIRE") || name.equals("REPEATER") || name.equals("COMPARATOR")
                || name.contains("MUSHROOM") || name.contains("FUNGUS")
                || name.contains("VINE") || name.contains("FERN")
                || ((name.contains("GRASS") || name.contains("SEAGRASS")) && !name.contains("BLOCK"))
                || name.contains("SAPLING") || name.contains("SEAGRASS") || name.contains("KELP")
                || name.contains("DEAD_BUSH") || name.contains("LILY") || name.contains("DRIPLEAF");
    }

    private static boolean isLightCover(String name) {
        return name.contains("GLASS") || name.contains("WOOL") || name.contains("CARPET")
                || name.contains("PLANKS") || name.contains("WOOD") || name.contains("LOG")
                || name.contains("STEM") || name.contains("HYPHAE") || name.contains("LEAVES")
                || name.contains("BAMBOO") || name.contains("SCAFFOLD") || name.contains("MOSS")
                || name.contains("MANGROVE_ROOTS") || name.contains("AZALEA")
                || name.contains("ICE") || name.contains("SNOW") || name.contains("HONEY")
                || name.contains("SLIME") || name.contains("BANNER") || name.contains("SIGN")
                || name.contains("CANDLE_CAKE") || name.contains("FLOWER")
                || ((name.contains("FENCE") || name.contains("DOOR") || name.contains("TRAPDOOR")
                || name.contains("SLAB") || name.contains("STAIRS")) && !name.contains("IRON")
                && !name.contains("COPPER") && !name.contains("STONE") && !name.contains("BRICK")
                && !name.contains("NETHER") && !name.contains("DEEPSLATE") && !name.contains("BLACKSTONE")
                && !name.contains("QUARTZ") && !name.contains("PRISMARINE") && !name.contains("SANDSTONE")
                && !name.contains("PURPUR") && !name.contains("MUD") && !name.contains("TUFF")
                && !name.contains("BASALT") && !name.contains("CONCRETE") && !name.contains("TERRACOTTA"));
    }
}
