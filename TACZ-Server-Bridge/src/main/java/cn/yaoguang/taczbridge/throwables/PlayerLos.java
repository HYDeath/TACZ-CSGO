package cn.yaoguang.taczbridge.throwables;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;

/** Player-vs-player occlusion: full occluding cubes only, glass stays see-through. */
public final class PlayerLos {
    private static final double SIDE = 0.35;
    private static final double WAIST_SIDE = 0.30;
    private static final double PREDICT_TICKS = 3.0;

    private PlayerLos() {}

    public static boolean anyClear(World world, double vx, double vy, double vz,
                                   double eyeX, double eyeY, double eyeZ,
                                   double feetX, double feetY, double feetZ) {
        return anyClear(world, vx, vy, vz, 0.0, 0.0, eyeX, eyeY, eyeZ, feetX, feetY, feetZ, 0.0, 0.0);
    }

    public static boolean anyClear(World world, double vx, double vy, double vz,
                                   double viewerVelX, double viewerVelZ,
                                   double eyeX, double eyeY, double eyeZ,
                                   double feetX, double feetY, double feetZ,
                                   double targetVelX, double targetVelZ) {
        if (world == null) return true;
        double dx = eyeX - vx, dy = eyeY - vy, dz = eyeZ - vz;
        if (dx * dx + dy * dy + dz * dz > MatchLosPolicy.maxDistance() * MatchLosPolicy.maxDistance()) {
            return false;
        }
        double hx = eyeX - vx;
        double hz = eyeZ - vz;
        double len = Math.hypot(hx, hz);
        double sx = len < 1.0e-4 ? SIDE : -hz / len * SIDE;
        double sz = len < 1.0e-4 ? 0.0 : hx / len * SIDE;
        double[][] origins = {
                {vx, vy, vz},
                {vx + sx, vy, vz + sz},
                {vx - sx, vy, vz - sz}
        };
        if (samplesClear(world, origins, eyeX, eyeY, eyeZ, feetX, feetY, feetZ)) return true;
        double px = targetVelX * PREDICT_TICKS;
        double pz = targetVelZ * PREDICT_TICKS;
        if (px != 0.0 || pz != 0.0) {
            return samplesClear(world, origins, eyeX + px, eyeY, eyeZ + pz, feetX + px, feetY, feetZ + pz);
        }
        return false;
    }

    private static boolean samplesClear(World world, double[][] origins,
                                        double eyeX, double eyeY, double eyeZ,
                                        double feetX, double feetY, double feetZ) {
        double[][] targets = {
                {eyeX, eyeY, eyeZ},
                {feetX, feetY + 1.8, feetZ},
                {feetX, feetY + 1.0, feetZ},
                {feetX + SIDE, feetY + 1.0, feetZ},
                {feetX - SIDE, feetY + 1.0, feetZ},
                {feetX, feetY + 1.0, feetZ + SIDE},
                {feetX, feetY + 1.0, feetZ - SIDE},
                {feetX + WAIST_SIDE, feetY + 0.6, feetZ},
                {feetX - WAIST_SIDE, feetY + 0.6, feetZ},
                {feetX, feetY + 0.6, feetZ + WAIST_SIDE},
                {feetX, feetY + 0.6, feetZ - WAIST_SIDE},
                {feetX, feetY + 0.3, feetZ},
                {feetX, feetY + 0.1, feetZ}
        };
        for (double[] origin : origins) {
            for (double[] target : targets) {
                if (clear(world, origin[0], origin[1], origin[2], target[0], target[1], target[2])) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean clear(World world, double ax, double ay, double az, double bx, double by, double bz) {
        try {
            return !FlashLineOfSight.crossesBlockingVoxel(ax, ay, az, bx, by, bz,
                    (x, y, z) -> blocksPlayer(world.getBlockAt(x, y, z).getBlockData()));
        } catch (Throwable ignored) {
            return true;
        }
    }

    static boolean blocksPlayer(BlockData data) {
        if (data instanceof Slab slab && slab.getType() == Slab.Type.DOUBLE) return true;
        Material material = data.getMaterial();
        if (!material.isOccluding()) return false;
        String name = material.name();
        return !name.contains("GLASS") && !name.contains("LEAVES");
    }
}
