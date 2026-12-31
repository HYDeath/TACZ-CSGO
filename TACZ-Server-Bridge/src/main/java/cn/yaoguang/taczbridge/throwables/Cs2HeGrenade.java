package cn.yaoguang.taczbridge.throwables;

/**
 * CS2 HE grenade damage on the 100-HP arena scale.
 *
 * <p>Damage falls off as a bell curve of the distance to the victim's body
 * centre, reaching nothing at 350 units. A grenade at a player's feet deals
 * about 98, so one HE never kills a full-health player. Kevlar leaves 60 % (m_flArmorRatio 1.2).
 */
public final class Cs2HeGrenade {
    public static final double BASE_DAMAGE = 99.0;
    public static final double ARMOR_FACTOR = 0.60;
    private static final double BLOCKS_PER_CS_UNIT = 0.0254;
    /** 350 units. */
    public static final double RADIUS_BLOCKS = 350.0 * BLOCKS_PER_CS_UNIT;
    private static final double SIGMA_BLOCKS = RADIUS_BLOCKS / 3.0;

    private Cs2HeGrenade() {}

    public static double damage(double distanceBlocks, boolean armored) {
        if (!Double.isFinite(distanceBlocks) || distanceBlocks < 0.0 || distanceBlocks > RADIUS_BLOCKS) return 0.0;
        double ratio = distanceBlocks / SIGMA_BLOCKS;
        double damage = BASE_DAMAGE * Math.exp(-ratio * ratio / 2.0);
        if (armored) damage *= ARMOR_FACTOR;
        return damage < 1.0 ? 0.0 : Math.floor(damage);
    }
}
