package cn.yaoguang.csgoarena.service;

/**
 * When every T is dead, the bomb is planted, and CT are still alive, T
 * spectators watch from world +X/+Y of the C4 instead of a death anchor.
 */
public final class BombCamPolicy {
    public static final double OFFSET_X = 2.0;
    public static final double OFFSET_Y = 2.0;
    public static final double OFFSET_Z = 0.0;

    private BombCamPolicy() {
    }

    public static boolean active(boolean defusal, boolean planted, long tAlive, long ctAlive) {
        return defusal && planted && tAlive == 0 && ctAlive > 0;
    }

    public static double cameraX(double bombX) { return bombX + OFFSET_X; }
    public static double cameraY(double bombY) { return bombY + OFFSET_Y; }
    public static double cameraZ(double bombZ) { return bombZ + OFFSET_Z; }
}
