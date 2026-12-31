package cn.yaoguang.csgoarena.shop;

/**
 * CS2-style weapon toss. Q-drop follows look direction with an upward arc;
 * death / buy-replace use a shorter scatter so the gun does not fly across the site.
 *
 * <p>This is item-entity velocity, not Source physics props. Values are Minecraft
 * blocks/tick after a look-vector normalize.
 */
public final class DropTossPolicy {
    public static final int PICKUP_DELAY_TICKS = 16;
    static final double PLAYER_FORWARD = 0.62;
    static final double PLAYER_UP = 0.28;
    static final double GROUND_FORWARD = 0.22;
    static final double GROUND_UP = 0.16;
    /** Blocks per tick; a run is about 0.32, the start of a jump 0.42. */
    static final double MOST_CARRIED = 0.8;

    private DropTossPolicy() {
    }

    /** Look-direction throw (player pressed Q / drop). */
    public static double[] playerToss(double dirX, double dirY, double dirZ) {
        double[] n = normalize(dirX, dirY, dirZ);
        return new double[]{
                n[0] * PLAYER_FORWARD,
                n[1] * PLAYER_FORWARD + PLAYER_UP,
                n[2] * PLAYER_FORWARD
        };
    }

    /** Short hop used for death drops and shop replace. {@code index} fans items apart. */
    public static double[] groundToss(double dirX, double dirY, double dirZ, int index) {
        double[] n = normalize(dirX, dirY, dirZ);
        double yaw = index * 0.45;
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        double fx = n[0] * cos - n[2] * sin;
        double fz = n[0] * sin + n[2] * cos;
        return new double[]{
                fx * GROUND_FORWARD,
                GROUND_UP,
                fz * GROUND_FORWARD
        };
    }

    /** The throw comes on top of the movement of whoever throws: from a run or a jump it goes further. */
    public static double[] carried(double[] toss, double moveX, double moveY, double moveZ) {
        return new double[]{toss[0] + limited(moveX), toss[1] + limited(moveY), toss[2] + limited(moveZ)};
    }

    /** A teleport or a long fall is no throw. */
    private static double limited(double move) {
        return Double.isFinite(move) ? Math.max(-MOST_CARRIED, Math.min(MOST_CARRIED, move)) : 0.0;
    }

    static double[] normalize(double x, double y, double z) {
        double len = Math.sqrt(x * x + y * y + z * z);
        if (len < 1.0e-6) return new double[]{0.0, 0.0, 1.0};
        return new double[]{x / len, y / len, z / len};
    }
}
