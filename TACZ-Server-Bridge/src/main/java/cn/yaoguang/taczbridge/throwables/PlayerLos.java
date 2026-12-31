package cn.yaoguang.taczbridge.throwables;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;

/** Player-vs-player occlusion: full occluding cubes only, glass stays see-through. */
public final class PlayerLos {
    private static final double SIDE = 0.35;
    private static final double WAIST_SIDE = 0.30;
    private static final double PREDICT_TICKS = 3.0;
    /**
     * What each material is for this check: 0 not asked yet, 1 open, 2 a wall, 3 a slab, which can be both. Thousands of
     * blocks are asked for in every tick. Several region threads may write the same answer.
     */
    private static final byte[] KINDS = new byte[Material.values().length];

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
            return true; // too far to check: never hide somebody a sniper may be looking at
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
        Once look = new Once((x, z) -> Bukkit.isOwnedByCurrentRegion(world, x, z) && world.isChunkLoaded(x, z), (x, y, z) -> {
            int kind = kind(world.getType(x, y, z));
            return kind == 2 || kind == 3 && blocksPlayer(world.getBlockAt(x, y, z).getBlockData());
        });
        if (samplesClear(look, origins, eyeX, eyeY, eyeZ, feetX, feetY, feetZ)) return true;
        double px = targetVelX * PREDICT_TICKS;
        double pz = targetVelZ * PREDICT_TICKS;
        if (px != 0.0 || pz != 0.0) {
            return samplesClear(look, origins, eyeX + px, eyeY, eyeZ + pz, feetX + px, feetY, feetZ + pz);
        }
        return false;
    }

    private static boolean samplesClear(Once look, double[][] origins,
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
                try {
                    if (clear(look, look, origin[0], origin[1], origin[2], target[0], target[1], target[2])) return true;
                } catch (Throwable ignored) {
                    return true;
                }
            }
        }
        return false;
    }

    interface Chunks {
        boolean readable(int x, int z);
    }

    /** One look for one pair: up to 78 lines go through the same few hundred blocks, and each is asked for once. */
    static final class Once implements Chunks, FlashLineOfSight.VoxelBlocker {
        private static final int PLACES = 1024;
        private static final int CHUNKS = 16;

        private final Chunks chunks;
        private final FlashLineOfSight.VoxelBlocker wall;
        private final long[] places = new long[PLACES];
        /** 0 not asked yet, 1 open, 2 a wall. */
        private final byte[] answers = new byte[PLACES];
        private final long[] asked = new long[CHUNKS];
        private final boolean[] readable = new boolean[CHUNKS];
        private int count;

        Once(Chunks chunks, FlashLineOfSight.VoxelBlocker wall) {
            this.chunks = chunks;
            this.wall = wall;
        }

        @Override
        public boolean readable(int x, int z) {
            long chunk = (long) x << 32 | z & 0xFFFFFFFFL;
            for (int i = 0; i < count; i++) if (asked[i] == chunk) return readable[i];
            boolean may = chunks.readable(x, z);
            if (count < CHUNKS) {
                asked[count] = chunk;
                readable[count++] = may;
            }
            return may;
        }

        @Override
        public boolean blocks(int x, int y, int z) {
            long place = (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL;
            int at = (x * 31 + z) * 31 + y & PLACES - 1;
            if (answers[at] == 0 || places[at] != place) {
                answers[at] = (byte) (wall.blocks(x, y, z) ? 2 : 1);
                places[at] = place;
            }
            return answers[at] == 2;
        }
    }

    /**
     * @param owned whether the blocks of this chunk may be read here. On Folia the two can stand in different regions, also
     *              for a moment after a teleport: then nobody can tell, and the other one is shown. The same for a chunk that is
     *              not loaded: the whole region would wait for the disk.
     */
    static boolean clear(Chunks owned, FlashLineOfSight.VoxelBlocker wall,
                         double ax, double ay, double az, double bx, double by, double bz) {
        boolean[] foreign = {false};
        int[] last = {Integer.MIN_VALUE, Integer.MIN_VALUE};
        boolean blocked = FlashLineOfSight.crossesBlockingVoxel(ax, ay, az, bx, by, bz, (x, y, z) -> {
            int chunkX = x >> 4;
            int chunkZ = z >> 4;
            if (chunkX != last[0] || chunkZ != last[1]) {
                if (!owned.readable(chunkX, chunkZ)) return foreign[0] = true;
                last[0] = chunkX;
                last[1] = chunkZ;
            }
            return wall.blocks(x, y, z);
        });
        return foreign[0] || !blocked;
    }

    private static int kind(Material material) {
        int kind = KINDS[material.ordinal()];
        if (kind == 0) KINDS[material.ordinal()] = (byte) (kind = material.name().endsWith("_SLAB") ? 3 : hides(material) ? 2 : 1);
        return kind;
    }

    static boolean blocksPlayer(BlockData data) {
        if (data instanceof Slab slab && slab.getType() == Slab.Type.DOUBLE) return true;
        return hides(data.getMaterial());
    }

    private static boolean hides(Material material) {
        // An invisible block hides nobody.
        if (!material.isOccluding() || material == Material.BARRIER) return false;
        String name = material.name();
        return !name.contains("GLASS") && !name.contains("LEAVES");
    }
}
