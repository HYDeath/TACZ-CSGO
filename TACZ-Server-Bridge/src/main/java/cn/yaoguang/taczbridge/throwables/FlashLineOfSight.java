package cn.yaoguang.taczbridge.throwables;

import cn.yaoguang.taczbridge.ballistics.Barriers;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;

/** Flashbang LOS where only complete one-block collision volumes are opaque. */
public final class FlashLineOfSight {
    private FlashLineOfSight() { }

    @FunctionalInterface
    public interface VoxelBlocker {
        boolean blocks(int x, int y, int z);
    }

    /** Whether one of the blocks between the two that these places are in stops the line. */
    public static boolean crosses(double sx, double sy, double sz, double ex, double ey, double ez, VoxelBlocker blocker) {
        return crossesBlockingVoxel(sx, sy, sz, ex, ey, ez, blocker);
    }

    public static boolean hasLineOfSight(World world, Location flash, Location eye, Barriers barriers) {
        if (world == null || flash.getWorld() != world || eye.getWorld() != world) return false;
        // Never waits for a chunk to be loaded
        VoxelBlocker blocker = (x, y, z) -> world.isChunkLoaded(x >> 4, z >> 4) && blocksFlash(world.getBlockAt(x, y, z).getBlockData(), barriers);
        double[] from = expose(flash.getX(), flash.getY(), flash.getZ(),
                eye.getX(), eye.getY(), eye.getZ(), blocker);
        return !crossesBlockingVoxel(from[0], from[1], from[2],
                eye.getX(), eye.getY(), eye.getZ(), blocker);
    }

    /**
     * Prefer a pop slightly above the grenade, but do not start the ray inside
     * a ceiling or wall the bounce just clipped into.
     */
    public static Location explosionPoint(Location center, Barriers barriers) {
        if (center == null) {
            return null;
        }
        Location raised = center.clone().add(0, 0.3, 0);
        if (center.getWorld() == null) {
            return raised;
        }
        if (!blocksFlash(raised.getBlock().getBlockData(), barriers)) {
            return raised;
        }
        if (!blocksFlash(center.getBlock().getBlockData(), barriers)) {
            return center.clone();
        }
        return raised;
    }

    /**
     * If the grenade detonated inside a solid, walk toward the eyes until air.
     * Start voxels are otherwise skipped and the next wall cell fails the flash.
     */
    static double[] expose(double sx, double sy, double sz,
                           double ex, double ey, double ez,
                           VoxelBlocker blocker) {
        if (blocker == null || !blocker.blocks(floor(sx), floor(sy), floor(sz))) {
            return new double[]{sx, sy, sz};
        }
        double dx = ex - sx;
        double dy = ey - sy;
        double dz = ez - sz;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length <= 1.0e-6) {
            return new double[]{sx, sy, sz};
        }
        dx /= length;
        dy /= length;
        dz /= length;
        for (double t = 0.12; t <= 2.0; t += 0.12) {
            double nx = sx + dx * t;
            double ny = sy + dy * t;
            double nz = sz + dz * t;
            if (!blocker.blocks(floor(nx), floor(ny), floor(nz))) {
                return new double[]{nx, ny, nz};
            }
        }
        return new double[]{sx, sy, sz};
    }

    static boolean crossesBlockingVoxel(double sx, double sy, double sz,
                                        double ex, double ey, double ez,
                                        VoxelBlocker blocker) {
        int x = floor(sx), y = floor(sy), z = floor(sz);
        int endX = floor(ex), endY = floor(ey), endZ = floor(ez);
        double dx = ex - sx, dy = ey - sy, dz = ez - sz;
        int stepX = sign(dx), stepY = sign(dy), stepZ = sign(dz);
        double tDeltaX = delta(dx), tDeltaY = delta(dy), tDeltaZ = delta(dz);
        double tMaxX = firstBoundary(sx, x, dx, stepX);
        double tMaxY = firstBoundary(sy, y, dy, stepY);
        double tMaxZ = firstBoundary(sz, z, dz, stepZ);

        for (int steps = 0; steps < 1024 && (x != endX || y != endY || z != endZ); steps++) {
            double next = Math.min(tMaxX, Math.min(tMaxY, tMaxZ));
            boolean moveX = almostEqual(tMaxX, next);
            boolean moveY = almostEqual(tMaxY, next);
            boolean moveZ = almostEqual(tMaxZ, next);
            if (moveX) { x += stepX; tMaxX += tDeltaX; }
            if (moveY) { y += stepY; tMaxY += tDeltaY; }
            if (moveZ) { z += stepZ; tMaxZ += tDeltaZ; }
            if ((x != endX || y != endY || z != endZ) && blocker.blocks(x, y, z)) return true;
        }
        return false;
    }

    static boolean blocksFlash(BlockData data, Barriers barriers) {
        if (data instanceof Slab slab && slab.getType() == Slab.Type.DOUBLE) return true;
        Material material = data.getMaterial();
        if (barriers.skips(material)) return false;
        String name = material.name();
        return material.isOccluding() || material == Material.GLASS || material == Material.TINTED_GLASS
                || (name.endsWith("_STAINED_GLASS") && !name.endsWith("_PANE"));
    }

    private static int floor(double value) { return (int) Math.floor(value); }
    private static int sign(double value) { return value > 0.0 ? 1 : value < 0.0 ? -1 : 0; }
    private static boolean almostEqual(double a, double b) { return Math.abs(a - b) <= 1.0e-12; }
    private static double delta(double value) { return value == 0.0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / value); }

    private static double firstBoundary(double start, int cell, double delta, int step) {
        if (step == 0) return Double.POSITIVE_INFINITY;
        double boundary = step > 0 ? cell + 1.0 : cell;
        return (boundary - start) / delta;
    }
}
